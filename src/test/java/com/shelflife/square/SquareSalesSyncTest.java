package com.shelflife.square;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.shelflife.TestcontainersConfiguration;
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
    void salesOfItemsSoldByWeightAreCountedApartAndNeverTakePiecesOffBatches() {
        square.variations.add(new SquareVariation("V-beef", "Beef", "Regular", null, null, false, null, null,
                new SquareApi.Measure("lb", 2)));
        catalog.sync();
        UUID beef = items.findByMerchantIdAndSquareVariationId(merchantId, "V-beef").orElseThrow().getId();
        sales.sync();
        UUID batch = batch(beef, store, 3, 5);
        // "2" is two pounds, not two pieces.
        sell("O-beef", "L-catalpa", Instant.now(), line("V-beef", "2"), line("V-beef", "1.25"), line("V-milk", "1"));

        SquareSalesSync.Result result = sales.sync();

        assertThat(result.linesByMeasure()).isEqualTo(2);
        assertThat(result.linesSkipped()).isZero();
        assertThat(result.unitsApplied()).isZero();
        assertThat(result.unitsUntracked()).isEqualTo(1);
        assertThat(remaining(batch)).isEqualTo(5);
        assertThat(history(batch)).isEmpty();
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
    void onlyWholePositiveQuantitiesCount() {
        assertThat(SquareSalesSync.wholeUnits(new BigDecimal("2.000"))).isEqualTo(2);
        assertThat(SquareSalesSync.wholeUnits(new BigDecimal("0.5"))).isNull();
        assertThat(SquareSalesSync.wholeUnits(BigDecimal.ZERO)).isNull();
        assertThat(SquareSalesSync.wholeUnits(new BigDecimal("-1"))).isNull();
        assertThat(SquareSalesSync.wholeUnits(null)).isNull();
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
