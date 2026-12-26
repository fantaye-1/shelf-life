package com.shelflife.square;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.shelflife.TestcontainersConfiguration;
import com.shelflife.billing.Plan;
import com.shelflife.billing.SubscriptionStatus;
import com.shelflife.catalog.ItemRepository;
import com.shelflife.inventory.Batch;
import com.shelflife.inventory.BatchAction;
import com.shelflife.inventory.BatchEvent;
import com.shelflife.inventory.BatchEventRepository;
import com.shelflife.inventory.BatchEventSource;
import com.shelflife.inventory.BatchRepository;
import com.shelflife.inventory.BatchStatus;
import com.shelflife.square.SquareApi.SquareLineItem;
import com.shelflife.square.SquareApi.SquareLocation;
import com.shelflife.square.SquareApi.SquareOrder;
import com.shelflife.square.SquareApi.SquareReturnLine;
import com.shelflife.square.SquareApi.SquareVariation;
import com.shelflife.store.LocationRepository;
import com.shelflife.store.Merchant;
import com.shelflife.store.MerchantRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Square sales against a fake Square and the real database. Each test uses its own Square merchant,
 * so tests sharing the database don't see each other's batches.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, FakeSquare.Config.class})
class SquareSalesSyncTest {

    @Autowired
    private FakeSquare square;

    @Autowired
    private SquareCatalogSync catalog;

    @Autowired
    private SquareSalesSync sales;

    @Autowired
    private LocationRepository locations;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private ItemRepository items;

    @Autowired
    private BatchRepository batches;

    @Autowired
    private BatchEventRepository events;

    private UUID merchantId;
    private UUID store;
    private UUID otherStore;
    private UUID kolo;
    private UUID milk;

    @BeforeEach
    void setUp() {
        square.reset("ML-" + UUID.randomUUID());
        square.locations.add(new SquareLocation("L-catalpa", "Catalpa", "America/New_York", true));
        square.locations.add(new SquareLocation("L-dixie", "Dixie", "America/New_York", true));
        square.variations.add(new SquareVariation("V-kolo", "Kolo", "1/2 KG", null, null, false));
        square.variations.add(new SquareVariation("V-milk", "Whole Milk", "Regular", null, null, false));
        merchantId = catalog.sync().merchantId();
        store = locations.findByMerchantIdAndSquareLocationId(merchantId, "L-catalpa").orElseThrow().getId();
        otherStore = locations.findByMerchantIdAndSquareLocationId(merchantId, "L-dixie").orElseThrow().getId();
        kolo = items.findByMerchantIdAndSquareVariationId(merchantId, "V-kolo").orElseThrow().getId();
        milk = items.findByMerchantIdAndSquareVariationId(merchantId, "V-milk").orElseThrow().getId();
    }

    @Test
    void theFirstRunOnlyStartsCountingSoEarlierSalesNeverTouchBatches() {
        UUID batch = batch(kolo, store, 10, 5);
        sell("O-old", "L-catalpa", Instant.now().minus(Duration.ofHours(2)), line("V-kolo", "2"));

        assertThat(sales.sync()).isEqualTo(SquareSalesSync.Result.NOTHING);
        assertThat(sales.sync().ordersApplied()).isZero();

        assertThat(remaining(batch)).isEqualTo(5);
    }

    @Test
    void salesTakeFromTheSoonestExpiringBatchFirstAtTheirOwnStoreOnly() {
        sales.sync();
        UUID later = batch(kolo, store, 10, 5);
        UUID sooner = batch(kolo, store, 3, 3);
        UUID elsewhere = batch(kolo, otherStore, 1, 4);
        sell("O-1", "L-catalpa", Instant.now(), line("V-kolo", "4"));

        SquareSalesSync.Result result = sales.sync();

        assertThat(result.ordersApplied()).isEqualTo(1);
        assertThat(result.unitsApplied()).isEqualTo(4);
        assertThat(result.batchesSoldOut()).isEqualTo(1);
        assertThat(remaining(sooner)).isZero();
        assertThat(status(sooner)).isEqualTo(BatchStatus.SOLD_OUT);
        assertThat(remaining(later)).isEqualTo(4);
        assertThat(remaining(elsewhere)).isEqualTo(4);
    }

    @Test
    void anOrderReadAgainIsNeverCountedTwice() {
        sales.sync();
        UUID batch = batch(milk, store, 5, 6);
        sell("O-2", "L-catalpa", Instant.now(), line("V-milk", "2"));

        sales.sync();
        SquareSalesSync.Result again = sales.sync();

        assertThat(again.ordersApplied()).isZero();
        assertThat(remaining(batch)).isEqualTo(4);
    }

    @Test
    void aStoreOnThePlanWithoutSalesSyncKeepsItsBatchesAsLogged() {
        sales.sync();
        subscription(Plan.STORE, SubscriptionStatus.ACTIVE);
        UUID batch = batch(milk, store, 5, 6);
        sell("O-store", "L-catalpa", Instant.now(), line("V-milk", "2"));

        assertThat(sales.sync()).isEqualTo(SquareSalesSync.Result.NOTHING);

        assertThat(remaining(batch)).isEqualTo(6);
        assertThat(history(batch)).isEmpty();
    }

    @Test
    void salesMadeWhileOffNeverCountAfterMovingToStorePlus() {
        sales.sync();
        subscription(Plan.STORE, SubscriptionStatus.ACTIVE);
        UUID batch = batch(milk, store, 5, 6);
        // Within the 15-minute look-back of the next run, so only the counting start keeps it out.
        sell("O-before", "L-catalpa", Instant.now().minus(Duration.ofMinutes(1)), line("V-milk", "2"));
        sales.sync();

        subscription(Plan.STORE_PLUS, SubscriptionStatus.ACTIVE);
        sell("O-after", "L-catalpa", Instant.now().plusSeconds(1), line("V-milk", "1"));
        SquareSalesSync.Result result = sales.sync();

        assertThat(result.ordersApplied()).isEqualTo(1);
        assertThat(remaining(batch)).isEqualTo(5);
    }

    @Test
    void salesJustBeforeTheFirstRunDoNotCountEither() {
        UUID batch = batch(milk, store, 5, 6);
        sell("O-early", "L-catalpa", Instant.now().minus(Duration.ofMinutes(1)), line("V-milk", "2"));

        sales.sync();
        SquareSalesSync.Result result = sales.sync();

        assertThat(result.ordersApplied()).isZero();
        assertThat(remaining(batch)).isEqualTo(6);
    }

    @Test
    void aClosedStoreIsNotSynced() {
        sales.sync();
        subscription(Plan.STORE_PLUS, SubscriptionStatus.CANCELED);
        UUID batch = batch(milk, store, 5, 6);
        sell("O-closed", "L-catalpa", Instant.now(), line("V-milk", "2"));

        assertThat(sales.sync()).isEqualTo(SquareSalesSync.Result.NOTHING);
        assertThat(remaining(batch)).isEqualTo(6);
    }

    @Test
    void unmatchedLinesAndSalesBeyondTheBatchesAreCountedNotFailed() {
        sales.sync();
        UUID batch = batch(milk, store, 5, 2);
        sell("O-3", "L-catalpa", Instant.now(),
                line("V-unknown", "1"),
                line(null, "1"),
                line("V-kolo", "0.5"),
                line("V-milk", "3"));

        SquareSalesSync.Result result = sales.sync();

        assertThat(result.linesSkipped()).isEqualTo(3);
        assertThat(result.unitsApplied()).isEqualTo(2);
        assertThat(result.unitsUntracked()).isEqualTo(1);
        assertThat(status(batch)).isEqualTo(BatchStatus.SOLD_OUT);
    }

    @Test
    void salesByWeightTakeWeightOffTheSoonestExpiringBatchFirst() {
        UUID beef = beefByThePound(2);
        sales.sync();
        UUID later = weighedBatch(beef, 10, 500, 2);
        UUID sooner = weighedBatch(beef, 3, 150, 2);
        // "2" is two pounds, not two steps of 0.01 lb.
        sell("O-beef", "L-catalpa", Instant.now(), line("V-beef", "2"), line("V-beef", "1.25"), line("V-milk", "1"));

        SquareSalesSync.Result result = sales.sync();

        assertThat(remaining(sooner)).isZero();
        assertThat(status(sooner)).isEqualTo(BatchStatus.SOLD_OUT);
        assertThat(remaining(later)).isEqualTo(325);
        assertThat(history(later)).extracting(BatchEvent::getAction, BatchEvent::getQuantity)
                .containsExactly(tuple(BatchAction.SOLD, 50), tuple(BatchAction.SOLD, 125));
        assertThat(result.weighed()).isEqualTo(new SquareSalesSync.Weighed(2, 0, 0, 0));
        assertThat(result.batchesSoldOut()).isEqualTo(1);
        assertThat(result.unitsApplied()).isZero();
        assertThat(result.unitsUntracked()).isEqualTo(1);
        assertThat(result.linesSkipped()).isZero();
    }

    @Test
    void weightSoldBeyondTheBatchesIsCountedNotFailed() {
        UUID beef = beefByThePound(2);
        sales.sync();
        UUID batch = weighedBatch(beef, 3, 100, 2);
        sell("O-beef", "L-catalpa", Instant.now(),
                line("V-beef", "1.5"),
                line("V-beef", "0.75"),
                line("V-beef", "0.125"));

        SquareSalesSync.Result result = sales.sync();

        assertThat(status(batch)).isEqualTo(BatchStatus.SOLD_OUT);
        assertThat(result.weighed()).isEqualTo(new SquareSalesSync.Weighed(1, 2, 0, 0));
        // More decimals than Square allows for the item can't be read, so that line is skipped.
        assertThat(result.linesSkipped()).isEqualTo(1);
        assertThat(result.unitsUntracked()).isZero();
    }

    @Test
    void piecesAndWeightAreNeverMixed() {
        UUID beef = beefByThePound(2);
        sales.sync();
        UUID beefInPieces = batch(beef, store, 3, 5);
        UUID milkInWeight = weighedBatch(milk, 3, 500, 2);
        sell("O-mixed", "L-catalpa", Instant.now(), line("V-beef", "2"), line("V-milk", "1"));

        SquareSalesSync.Result result = sales.sync();

        assertThat(remaining(beefInPieces)).isEqualTo(5);
        assertThat(remaining(milkInWeight)).isEqualTo(500);
        assertThat(history(beefInPieces)).isEmpty();
        assertThat(history(milkInWeight)).isEmpty();
        assertThat(result.weighed()).isEqualTo(new SquareSalesSync.Weighed(0, 1, 0, 0));
        assertThat(result.unitsUntracked()).isEqualTo(1);
    }

    @Test
    void returnedWeightGoesBackOnTheBatchItCameFromAndNeverMoreThanTheSaleTook() {
        UUID beef = beefByThePound(2);
        sales.sync();
        UUID batch = weighedBatch(beef, 3, 150, 2);
        sell("O-sale", "L-catalpa", Instant.now(), line("u1", "V-beef", "1.5"));
        sales.sync();
        assertThat(status(batch)).isEqualTo(BatchStatus.SOLD_OUT);

        giveBack("O-ret1", "L-catalpa", Instant.now(), returned("O-sale", "u1", "V-beef", "0.75"));
        SquareSalesSync.Result first = sales.sync();

        assertThat(remaining(batch)).isEqualTo(75);
        assertThat(status(batch)).isEqualTo(BatchStatus.ACTIVE);
        assertThat(first.weighed()).isEqualTo(new SquareSalesSync.Weighed(0, 0, 1, 0));
        assertThat(first.unitsReturned()).isZero();

        giveBack("O-ret2", "L-catalpa", Instant.now(),
                returned("O-sale", "u1", "V-beef", "1"),
                returned("O-before-counting", "u9", "V-beef", "0.5"));
        SquareSalesSync.Result second = sales.sync();

        assertThat(remaining(batch)).isEqualTo(150);
        assertThat(second.weighed()).isEqualTo(new SquareSalesSync.Weighed(0, 0, 1, 2));
        assertThat(second.returnsUntracked()).isZero();
        assertThat(second.linesSkipped()).isZero();
    }

    @Test
    void aReturnIsReadInTheBatchsStepsEvenIfTheItemIsNowSoldByThePiece() {
        UUID beef = beefByThePound(2);
        sales.sync();
        UUID batch = weighedBatch(beef, 3, 500, 2);
        sell("O-sale", "L-catalpa", Instant.now(), line("u1", "V-beef", "1.25"));
        sales.sync();
        square.variations.removeIf(variation -> variation.id().equals("V-beef"));
        square.variations.add(new SquareVariation("V-beef", "Beef", "Regular", null, null, false));
        catalog.sync();

        giveBack("O-ret", "L-catalpa", Instant.now(), returned("O-sale", "u1", "V-beef", "1.25"));
        sales.sync();

        assertThat(remaining(batch)).isEqualTo(500);
    }

    @Test
    void aReturnPutsUnitsBackOnTheBatchesTheSaleTookFromSoonestExpiryFirst() {
        sales.sync();
        UUID sooner = batch(kolo, store, 3, 3);
        UUID later = batch(kolo, store, 10, 5);
        sell("O-sale", "L-catalpa", Instant.now(), line("u1", "V-kolo", "4"));
        sales.sync();
        assertThat(status(sooner)).isEqualTo(BatchStatus.SOLD_OUT);

        giveBack("O-ret", "L-catalpa", Instant.now(), returned("O-sale", "u1", "V-kolo", "2"));
        SquareSalesSync.Result result = sales.sync();

        assertThat(result.unitsReturned()).isEqualTo(2);
        assertThat(result.returnsUntracked()).isZero();
        assertThat(remaining(sooner)).isEqualTo(2);
        assertThat(status(sooner)).isEqualTo(BatchStatus.ACTIVE);
        assertThat(remaining(later)).isEqualTo(4);
    }

    @Test
    void aSaleLineNeverGetsBackMoreThanItTook() {
        sales.sync();
        UUID batch = batch(milk, store, 5, 5);
        sell("O-sale", "L-catalpa", Instant.now(), line("u1", "V-milk", "1"));
        sales.sync();

        giveBack("O-ret1", "L-catalpa", Instant.now(), returned("O-sale", "u1", "V-milk", "3"));
        SquareSalesSync.Result first = sales.sync();
        giveBack("O-ret2", "L-catalpa", Instant.now(), returned("O-sale", "u1", "V-milk", "1"));
        SquareSalesSync.Result second = sales.sync();

        assertThat(first.unitsReturned()).isEqualTo(1);
        assertThat(first.returnsUntracked()).isEqualTo(2);
        assertThat(second.unitsReturned()).isZero();
        assertThat(second.returnsUntracked()).isEqualTo(1);
        assertThat(remaining(batch)).isEqualTo(5);
    }

    @Test
    void aSaleAndItsReturnInTheSameRunCancelOut() {
        sales.sync();
        UUID batch = batch(milk, store, 5, 2);
        Instant now = Instant.now();
        sell("O-sale", "L-catalpa", now.minusSeconds(60), line("u1", "V-milk", "2"));
        giveBack("O-ret", "L-catalpa", now, returned("O-sale", "u1", "V-milk", "2"));

        SquareSalesSync.Result result = sales.sync();

        assertThat(result.unitsApplied()).isEqualTo(2);
        assertThat(result.unitsReturned()).isEqualTo(2);
        assertThat(remaining(batch)).isEqualTo(2);
        assertThat(status(batch)).isEqualTo(BatchStatus.ACTIVE);
    }

    @Test
    void returnsOfUnknownSalesOrOfWastedBatchesChangeNothing() {
        sales.sync();
        UUID batch = batch(kolo, store, 5, 3);
        sell("O-sale", "L-catalpa", Instant.now(), line("u1", "V-kolo", "2"));
        sales.sync();
        Batch wasted = batches.findByMerchantIdAndId(merchantId, batch).orElseThrow();
        wasted.recordWaste(1, Instant.now());
        batches.save(wasted);

        giveBack("O-ret", "L-catalpa", Instant.now(),
                returned("O-sale", "u1", "V-kolo", "1"),
                returned("O-before-counting", "u9", "V-kolo", "1"),
                returned(null, null, null, "1"),
                returned("O-sale", "u1", "V-kolo", "0.5"));
        SquareSalesSync.Result result = sales.sync();

        assertThat(result.unitsReturned()).isZero();
        assertThat(result.returnsUntracked()).isEqualTo(3);
        assertThat(result.linesSkipped()).isEqualTo(1);
        assertThat(remaining(batch)).isZero();
        assertThat(status(batch)).isEqualTo(BatchStatus.WASTED);
    }

    @Test
    void salesAndReturnsAreKeptInEachBatchsHistoryOnce() {
        sales.sync();
        UUID sooner = batch(kolo, store, 3, 3);
        UUID later = batch(kolo, store, 10, 5);
        Instant soldAt = Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.MILLIS);
        sell("O-sale", "L-catalpa", soldAt, line("u1", "V-kolo", "4"));
        sales.sync();
        Instant returnedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        giveBack("O-ret", "L-catalpa", returnedAt, returned("O-sale", "u1", "V-kolo", "1"));
        sales.sync();
        // Both orders are read again within the overlap, and must not be written twice.
        sales.sync();

        assertThat(history(sooner))
                .extracting(BatchEvent::getAction, BatchEvent::getQuantity, BatchEvent::getSource,
                        BatchEvent::getRecordedAt)
                .containsExactly(
                        tuple(BatchAction.SOLD, 3, BatchEventSource.SQUARE, soldAt),
                        tuple(BatchAction.RETURNED, 1, BatchEventSource.SQUARE, returnedAt));
        assertThat(history(later))
                .extracting(BatchEvent::getAction, BatchEvent::getQuantity, BatchEvent::getSource)
                .containsExactly(tuple(BatchAction.SOLD, 1, BatchEventSource.SQUARE));
    }

    @Test
    void salesWithoutABatchLeaveNoHistory() {
        sales.sync();
        UUID other = batch(milk, store, 5, 2);
        sell("O-none", "L-catalpa", Instant.now(), line("V-kolo", "2"), line("V-milk", "0.5"));

        sales.sync();

        assertThat(history(other)).isEmpty();
    }

    @Test
    void quantitiesAreReadInTheItemsStepsAndOthersAreRefused() {
        assertThat(SquareSalesSync.steps(new BigDecimal("2.000"), 0)).isEqualTo(2);
        assertThat(SquareSalesSync.steps(new BigDecimal("0.5"), 0)).isNull();
        assertThat(SquareSalesSync.steps(new BigDecimal("2"), 2)).isEqualTo(200);
        assertThat(SquareSalesSync.steps(new BigDecimal("1.25000"), 2)).isEqualTo(125);
        assertThat(SquareSalesSync.steps(new BigDecimal("1.255"), 2)).isNull();
        assertThat(SquareSalesSync.steps(BigDecimal.ZERO, 0)).isNull();
        assertThat(SquareSalesSync.steps(new BigDecimal("-1"), 2)).isNull();
        assertThat(SquareSalesSync.steps(new BigDecimal("99999999999"), 2)).isNull();
        assertThat(SquareSalesSync.steps(null, 0)).isNull();
    }

    /** Adds beef, sold in Square by the pound with that many decimals, and returns its item id. */
    private UUID beefByThePound(int precision) {
        square.variations.add(new SquareVariation("V-beef", "Beef", "Regular", null, null, false, null, null,
                new SquareApi.Measure("lb", precision)));
        catalog.sync();
        return items.findByMerchantIdAndSquareVariationId(merchantId, "V-beef").orElseThrow().getId();
    }

    /** A batch kept in weight: 125 steps with scale 2 is 1.25 lb. */
    private UUID weighedBatch(UUID item, int daysToExpiry, int steps, int scale) {
        return batches.save(new Batch(merchantId, item, store, LocalDate.now().plusDays(daysToExpiry), steps, null,
                scale)).getId();
    }

    private UUID batch(UUID item, UUID location, int daysToExpiry, int quantity) {
        return batches.save(new Batch(merchantId, item, location, LocalDate.now().plusDays(daysToExpiry), quantity,
                null)).getId();
    }

    private void sell(String orderId, String squareLocationId, Instant closedAt, SquareLineItem... lines) {
        square.orders.add(new SquareOrder(orderId + "-" + merchantId, squareLocationId, closedAt, List.of(lines)));
    }

    private static SquareLineItem line(String variationId, String quantity) {
        return new SquareLineItem(variationId, new BigDecimal(quantity));
    }

    private static SquareLineItem line(String uid, String variationId, String quantity) {
        return new SquareLineItem(uid, variationId, new BigDecimal(quantity));
    }

    /** A return order, as Square makes one for a refund or exchange. */
    private void giveBack(String orderId, String squareLocationId, Instant closedAt, SquareReturnLine... lines) {
        square.orders.add(new SquareOrder(orderId + "-" + merchantId, squareLocationId, closedAt, List.of(),
                List.of(lines)));
    }

    /** A returned line of an order made with {@link #sell}. */
    private SquareReturnLine returned(String saleOrderId, String lineUid, String variationId, String quantity) {
        return new SquareReturnLine(saleOrderId == null ? null : saleOrderId + "-" + merchantId, lineUid,
                variationId, new BigDecimal(quantity));
    }

    private void subscription(Plan plan, SubscriptionStatus status) {
        Merchant merchant = merchants.findById(merchantId).orElseThrow();
        merchant.updateSubscription(plan, status);
        merchants.save(merchant);
    }

    private List<BatchEvent> history(UUID batch) {
        return events.findAllByMerchantIdAndBatchIdOrderBySeqAsc(merchantId, batch);
    }

    private int remaining(UUID batch) {
        return batches.findByMerchantIdAndId(merchantId, batch).orElseThrow().getQuantityRemaining();
    }

    private BatchStatus status(UUID batch) {
        return batches.findByMerchantIdAndId(merchantId, batch).orElseThrow().getStatus();
    }
}
