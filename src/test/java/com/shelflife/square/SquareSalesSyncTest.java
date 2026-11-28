package com.shelflife.square;

import static org.assertj.core.api.Assertions.assertThat;

import com.shelflife.TestcontainersConfiguration;
import com.shelflife.catalog.ItemRepository;
import com.shelflife.inventory.Batch;
import com.shelflife.inventory.BatchRepository;
import com.shelflife.inventory.BatchStatus;
import com.shelflife.square.SquareApi.SquareLineItem;
import com.shelflife.square.SquareApi.SquareLocation;
import com.shelflife.square.SquareApi.SquareOrder;
import com.shelflife.square.SquareApi.SquareVariation;
import com.shelflife.store.LocationRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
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

    private int remaining(UUID batch) {
        return batches.findByMerchantIdAndId(merchantId, batch).orElseThrow().getQuantityRemaining();
    }

    private BatchStatus status(UUID batch) {
        return batches.findByMerchantIdAndId(merchantId, batch).orElseThrow().getStatus();
    }
}
