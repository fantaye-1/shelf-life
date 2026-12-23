package com.shelflife.square;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.shelflife.TestcontainersConfiguration;
import com.shelflife.catalog.Item;
import com.shelflife.catalog.ItemRepository;
import com.shelflife.inventory.Batch;
import com.shelflife.inventory.BatchAction;
import com.shelflife.inventory.BatchEvent;
import com.shelflife.inventory.BatchEventRepository;
import com.shelflife.inventory.BatchEventSource;
import com.shelflife.inventory.BatchRepository;
import com.shelflife.square.SquareApi.SquareLocation;
import com.shelflife.square.SquareApi.SquareVariation;
import com.shelflife.store.Location;
import com.shelflife.store.LocationRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** The "Expiration date" typed on an item in Square becomes a batch on the next catalog sync. */
@SpringBootTest
@Import({TestcontainersConfiguration.class, FakeSquare.Config.class})
class SquareExpirySyncTest {

    @Autowired
    private FakeSquare square;

    @Autowired
    private SquareCatalogSync sync;

    @Autowired
    private ItemRepository items;

    @Autowired
    private LocationRepository locations;

    @Autowired
    private BatchRepository batches;

    @Autowired
    private BatchEventRepository events;

    @BeforeEach
    void setUp() {
        square.reset("ML-" + UUID.randomUUID());
        square.locations.add(new SquareLocation("L-1", "Zmarket23", "America/New_York", true));
    }

    @Test
    void aNewDateTurnsTheStockOnHandIntoABatch() {
        square.variations.add(milk("12/10/2026"));
        square.stock("L-1", "V-milk", 12);

        UUID merchantId = sync.sync().merchantId();

        assertThat(batchesOf(merchantId))
                .extracting(Batch::getExpiresOn, Batch::getQuantityReceived, Batch::getQuantityRemaining)
                .containsExactly(tuple(LocalDate.of(2026, 12, 10), 12, 12));
        assertThat(milkItem(merchantId).getSquareExpiresOn()).isEqualTo(LocalDate.of(2026, 12, 10));
    }

    @Test
    void stockSoldByWeightBecomesABatchInWeight() {
        square.variations.add(beef("12/10/2026"));
        square.stock("L-1", "V-beef", "12.759");

        UUID merchantId = sync.sync().merchantId();

        // 12.75 lb in steps of 0.01 lb; the stray thousandth is rounded down. Cost stays per lb.
        assertThat(beefBatches(merchantId))
                .extracting(Batch::getExpiresOn, Batch::getQuantityRemaining, Batch::getQuantityScale,
                        Batch::getUnitCostCents)
                .containsExactly(tuple(LocalDate.of(2026, 12, 10), 1275, 2, 499));
        assertThat(events.findAllByMerchantIdAndBatchIdOrderBySeqAsc(merchantId,
                beefBatches(merchantId).get(0).getId()))
                .extracting(BatchEvent::getAction, BatchEvent::getQuantity, BatchEvent::getSource)
                .containsExactly(tuple(BatchAction.LOGGED, 1275, BatchEventSource.SQUARE));
    }

    @Test
    void aNewDateOnAWeighedItemOnlyDatesTheWeightNotInABatchYet() {
        square.variations.add(beef("12/10/2026"));
        square.stock("L-1", "V-beef", "4.5");
        UUID merchantId = sync.sync().merchantId();

        square.variations.set(0, beef("12/20/2026"));
        square.stock("L-1", "V-beef", "14.75");
        sync.sync();

        assertThat(beefBatches(merchantId))
                .extracting(Batch::getExpiresOn, Batch::getQuantityRemaining)
                .containsExactly(
                        tuple(LocalDate.of(2026, 12, 10), 450),
                        tuple(LocalDate.of(2026, 12, 20), 1025));
    }

    @Test
    void anOldBatchOfPiecesIsNotSubtractedFromWeight() {
        square.variations.add(beef(null));
        UUID merchantId = sync.sync().merchantId();
        Item beef = items.findByMerchantIdAndSquareVariationId(merchantId, "V-beef").orElseThrow();
        Location location = locations.findAllByMerchantIdOrderByNameAsc(merchantId).get(0);
        batches.save(new Batch(merchantId, beef.getId(), location.getId(), LocalDate.of(2026, 12, 5), 200, null));

        square.variations.set(0, beef("12/20/2026"));
        square.stock("L-1", "V-beef", "1.5");
        sync.sync();

        assertThat(beefBatches(merchantId))
                .extracting(Batch::getQuantityRemaining, Batch::getQuantityScale)
                .containsExactly(tuple(200, 0), tuple(150, 2));
    }

    @Test
    void aBatchFromASquareDateIsLoggedInItsHistoryAsComingFromSquare() {
        square.variations.add(milk("12/10/2026"));
        square.stock("L-1", "V-milk", 7);

        UUID merchantId = sync.sync().merchantId();
        sync.sync();

        UUID batchId = batchesOf(merchantId).get(0).getId();
        assertThat(events.findAllByMerchantIdAndBatchIdOrderBySeqAsc(merchantId, batchId))
                .extracting(BatchEvent::getAction, BatchEvent::getQuantity, BatchEvent::getSource)
                .containsExactly(tuple(BatchAction.LOGGED, 7, BatchEventSource.SQUARE));
    }

    @Test
    void theBatchTakesTheUnitCostFromSquare() {
        square.variations.add(new SquareVariation("V-milk", "Whole Milk", "Regular", null, null, false,
                "12/10/2026", 199));
        square.stock("L-1", "V-milk", 4);

        UUID merchantId = sync.sync().merchantId();

        assertThat(batchesOf(merchantId)).extracting(Batch::getUnitCostCents).containsExactly(199);
    }

    @Test
    void theSameDateIsOnlyActedOnOnce() {
        square.variations.add(milk("12/10/2026"));
        square.stock("L-1", "V-milk", 12);
        UUID merchantId = sync.sync().merchantId();

        square.stock("L-1", "V-milk", 20);
        sync.sync();

        assertThat(batchesOf(merchantId)).hasSize(1);
    }

    @Test
    void aNewDeliveryWithANewDateOnlyDatesTheNewUnits() {
        square.variations.add(milk("12/10/2026"));
        square.stock("L-1", "V-milk", 12);
        UUID merchantId = sync.sync().merchantId();

        // 4 of the first batch are still on the shelf; 12 more arrive with a later date.
        Batch first = batchesOf(merchantId).get(0);
        first.recordSale(8);
        batches.save(first);
        square.variations.set(0, milk("12/20/2026"));
        square.stock("L-1", "V-milk", 16);
        sync.sync();

        assertThat(batchesOf(merchantId))
                .extracting(Batch::getExpiresOn, Batch::getQuantityRemaining)
                .containsExactly(
                        tuple(LocalDate.of(2026, 12, 10), 4),
                        tuple(LocalDate.of(2026, 12, 20), 12));
    }

    @Test
    void stockAlreadyInBatchesIsNotCountedTwice() {
        square.variations.add(milk(null));
        square.stock("L-1", "V-milk", 6);
        UUID merchantId = sync.sync().merchantId();
        Location location = locations.findAllByMerchantIdOrderByNameAsc(merchantId).get(0);
        batches.save(new Batch(merchantId, milkItem(merchantId).getId(), location.getId(),
                LocalDate.of(2026, 12, 5), 6, null));

        square.variations.set(0, milk("12/05/2026"));
        sync.sync();

        assertThat(batchesOf(merchantId)).hasSize(1);
        assertThat(milkItem(merchantId).getSquareExpiresOn()).isEqualTo(LocalDate.of(2026, 12, 5));
    }

    @Test
    void anUnreadableDateIsIgnored() {
        square.variations.add(milk("next week"));
        square.stock("L-1", "V-milk", 12);

        UUID merchantId = sync.sync().merchantId();

        assertThat(batchesOf(merchantId)).isEmpty();
        assertThat(milkItem(merchantId).getSquareExpiresOn()).isNull();
    }

    private static SquareVariation milk(String expiresOn) {
        return new SquareVariation("V-milk", "Whole Milk", "Regular", null, null, false, expiresOn);
    }

    private static SquareVariation beef(String expiresOn) {
        return new SquareVariation("V-beef", "Beef", "Regular", null, null, false, expiresOn, 499,
                new SquareApi.Measure("lb", 2));
    }

    private List<Batch> beefBatches(UUID merchantId) {
        Item beef = items.findByMerchantIdAndSquareVariationId(merchantId, "V-beef").orElseThrow();
        return batches.findAllByMerchantIdAndItemIdOrderByExpiresOnAsc(merchantId, beef.getId());
    }

    private Item milkItem(UUID merchantId) {
        return items.findByMerchantIdAndSquareVariationId(merchantId, "V-milk").orElseThrow();
    }

    private List<Batch> batchesOf(UUID merchantId) {
        return batches.findAllByMerchantIdAndItemIdOrderByExpiresOnAsc(merchantId, milkItem(merchantId).getId());
    }
}
