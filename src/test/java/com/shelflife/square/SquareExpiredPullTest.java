package com.shelflife.square;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.shelflife.TestcontainersConfiguration;
import com.shelflife.catalog.Item;
import com.shelflife.catalog.ItemRepository;
import com.shelflife.inventory.Batch;
import com.shelflife.inventory.BatchRepository;
import com.shelflife.inventory.BatchStatus;
import com.shelflife.inventory.ExpiredStockPuller;
import com.shelflife.square.SquareApi.Measure;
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

/** The morning pull takes expired weight out of Square's stock, so the next date can't count it as fresh. */
@SpringBootTest(properties = "shelflife.square.access-token=test-token")
@Import({TestcontainersConfiguration.class, FakeSquare.Config.class})
class SquareExpiredPullTest {

    @Autowired
    private FakeSquare square;

    @Autowired
    private SquareCatalogSync sync;

    @Autowired
    private ExpiredStockPuller puller;

    @Autowired
    private ItemRepository items;

    @Autowired
    private LocationRepository locations;

    @Autowired
    private BatchRepository batches;

    @BeforeEach
    void setUp() {
        square.reset("ML-" + UUID.randomUUID());
        square.locations.add(new SquareLocation("L-1", "Zmarket23", "America/New_York", true));
    }

    @Test
    void pulledWeightLeavesSquareAndIsNotCountedAsFreshByTheNextDate() {
        square.variations.add(beef("12/10/2026"));
        square.stock("L-1", "V-beef", "4.5");
        UUID merchantId = sync.sync().merchantId();
        Location store = store(merchantId);
        UUID old = beefBatches(merchantId).get(0).getId();

        assertThat(puller.pull(store, puller.expired(store, LocalDate.of(2026, 12, 11)))).isEqualTo(1);

        assertThat(square.wasted).containsExactly("V-beef@L-1 x4.50 shelflife-expired-" + old);
        assertThat(square.stock.get("L-1").get("V-beef")).isEqualByComparingTo("0");

        // 10.25 lb arrive with a new date: only that weight becomes the new batch.
        square.stock("L-1", "V-beef", "10.25");
        square.variations.set(0, beef("12/20/2026"));
        sync.sync();

        assertThat(beefBatches(merchantId))
                .extracting(Batch::getExpiresOn, Batch::getStatus, Batch::getQuantityRemaining)
                .containsExactly(
                        tuple(LocalDate.of(2026, 12, 10), BatchStatus.WASTED, 0),
                        tuple(LocalDate.of(2026, 12, 20), BatchStatus.ACTIVE, 1025));
    }

    @Test
    void aBatchOfPiecesNeverTakesWeightOutOfSquare() {
        square.variations.add(beef(null));
        square.stock("L-1", "V-beef", "30");
        UUID merchantId = sync.sync().merchantId();
        Location store = store(merchantId);
        batches.save(new Batch(merchantId, beefItem(merchantId).getId(), store.getId(),
                LocalDate.of(2026, 12, 10), 12, null));

        assertThat(puller.pull(store, puller.expired(store, LocalDate.of(2026, 12, 11)))).isEqualTo(1);

        assertThat(square.wasted).isEmpty();
        assertThat(beefBatches(merchantId)).extracting(Batch::getStatus).containsExactly(BatchStatus.WASTED);
    }

    private static SquareVariation beef(String expiresOn) {
        return new SquareVariation("V-beef", "Beef", "Regular", null, null, false, expiresOn, 499,
                new Measure("lb", 2));
    }

    private Location store(UUID merchantId) {
        return locations.findAllByMerchantIdOrderByNameAsc(merchantId).get(0);
    }

    private Item beefItem(UUID merchantId) {
        return items.findByMerchantIdAndSquareVariationId(merchantId, "V-beef").orElseThrow();
    }

    private List<Batch> beefBatches(UUID merchantId) {
        return batches.findAllByMerchantIdAndItemIdOrderByExpiresOnAsc(merchantId, beefItem(merchantId).getId());
    }
}
