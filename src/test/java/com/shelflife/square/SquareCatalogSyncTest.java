package com.shelflife.square;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.shelflife.TestcontainersConfiguration;
import com.shelflife.catalog.Item;
import com.shelflife.catalog.ItemRepository;
import com.shelflife.square.SquareApi.SquareLocation;
import com.shelflife.square.SquareApi.SquareMerchant;
import com.shelflife.square.SquareApi.SquareVariation;
import com.shelflife.store.Location;
import com.shelflife.store.LocationRepository;
import com.shelflife.store.Merchant;
import com.shelflife.store.MerchantRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Runs the sync against a fake Square and the real database. The database is shared by the tests
 * in this class, so each test uses its own Square merchant id.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, FakeSquare.Config.class})
class SquareCatalogSyncTest {

    @Autowired
    private FakeSquare square;

    @Autowired
    private SquareCatalogSync sync;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private LocationRepository locations;

    @Autowired
    private ItemRepository items;

    private String squareMerchantId;

    @BeforeEach
    void setUp() {
        squareMerchantId = "ML-" + UUID.randomUUID();
        square.reset(squareMerchantId);
    }

    @Test
    void firstSyncCreatesTheStoreItsActiveLocationsAndItsItems() {
        square.locations.add(new SquareLocation("L-catalpa", "Zmarket23 Catalpa", "America/New_York", true));
        square.locations.add(new SquareLocation("L-closed", "Closed kiosk", "America/New_York", false));
        square.variations.add(new SquareVariation("V-kolo", "Kolo", "Almi 1/2 KG", "K-05", "036000291452", false));
        square.variations.add(new SquareVariation("V-milk", "Whole Milk", "Regular", null, "12345", false));
        square.variations.add(new SquareVariation("V-old", "Old tea", "Regular", null, null, true));

        SquareCatalogSync.Result result = sync.sync();

        Merchant merchant = merchants.findBySquareMerchantId(squareMerchantId).orElseThrow();
        assertThat(result.merchantId()).isEqualTo(merchant.getId());
        assertThat(merchant.getName()).isEqualTo("Zmarket23");
        assertThat(result.locationsAdded()).isEqualTo(1);
        assertThat(result.itemsAdded()).isEqualTo(2);
        assertThat(result.itemsSkipped()).isEqualTo(1);

        assertThat(locations.findAllByMerchantIdOrderByNameAsc(merchant.getId()))
                .extracting(Location::getName, Location::getSquareLocationId, Location::getTimezone)
                .containsExactly(tuple("Zmarket23 Catalpa", "L-catalpa", "America/New_York"));

        // A UPC that isn't a real barcode is left out instead of failing the sync.
        assertThat(items.findAllByMerchantIdOrderByNameAsc(merchant.getId()))
                .extracting(Item::getName, Item::getSquareVariationId, Item::getSku, Item::getGtin)
                .containsExactly(
                        tuple("Kolo — Almi 1/2 KG", "V-kolo", "K-05", "036000291452"),
                        tuple("Whole Milk", "V-milk", null, null));
    }

    @Test
    void runningAgainUpdatesInPlaceWithoutDuplicates() {
        square.locations.add(new SquareLocation("L-1", "Store", "America/New_York", true));
        square.variations.add(new SquareVariation("V-1", "Berbere", "1 KG", "B-1", null, false));
        UUID merchantId = sync.sync().merchantId();

        square.merchant = new SquareMerchant(squareMerchantId, "Zmarket23 LLC");
        square.locations.set(0, new SquareLocation("L-1", "Zmarket23", "America/Chicago", true));
        square.variations.set(0, new SquareVariation("V-1", "Berbere Melat", "1 KG", "B-1", "4006381333931", false));
        SquareCatalogSync.Result second = sync.sync();

        assertThat(second.merchantId()).isEqualTo(merchantId);
        assertThat(second.locationsAdded()).isZero();
        assertThat(second.locationsUpdated()).isEqualTo(1);
        assertThat(second.itemsAdded()).isZero();
        assertThat(second.itemsUpdated()).isEqualTo(1);
        assertThat(merchants.findBySquareMerchantId(squareMerchantId).orElseThrow().getName())
                .isEqualTo("Zmarket23 LLC");
        assertThat(locations.findAllByMerchantIdOrderByNameAsc(merchantId))
                .extracting(Location::getName, Location::getTimezone)
                .containsExactly(tuple("Zmarket23", "America/Chicago"));
        assertThat(items.findAllByMerchantIdOrderByNameAsc(merchantId))
                .extracting(Item::getName, Item::getGtin)
                .containsExactly(tuple("Berbere Melat — 1 KG", "4006381333931"));

        SquareCatalogSync.Result third = sync.sync();
        assertThat(third.locationsUpdated()).isZero();
        assertThat(third.itemsUpdated()).isZero();
    }

    @Test
    void anItemSoldByWeightInSquareIsMarkedWithItsUnitAndFollowsChanges() {
        square.variations.add(new SquareVariation("V-beef", "Beef", "Regular", null, null, false, null, null,
                new SquareApi.Measure("lb", 2)));
        square.variations.add(new SquareVariation("V-milk", "Whole Milk", "Regular", null, null, false));
        UUID merchantId = sync.sync().merchantId();

        assertThat(items.findAllByMerchantIdOrderByNameAsc(merchantId))
                .extracting(Item::getName, Item::getMeasureUnit, Item::getMeasurePrecision, Item::isSoldByMeasure)
                .containsExactly(
                        tuple("Beef", "lb", 2, true),
                        tuple("Whole Milk", null, null, false));

        // The store switches beef to kilos, then to packs sold by the piece.
        square.variations.set(0, new SquareVariation("V-beef", "Beef", "Regular", null, null, false, null, null,
                new SquareApi.Measure("kg", 3)));
        assertThat(sync.sync().itemsUpdated()).isEqualTo(1);
        assertThat(items.findByMerchantIdAndSquareVariationId(merchantId, "V-beef").orElseThrow())
                .extracting(Item::getMeasureUnit, Item::getMeasurePrecision)
                .containsExactly("kg", 3);

        square.variations.set(0, new SquareVariation("V-beef", "Beef", "Regular", null, null, false));
        assertThat(sync.sync().itemsUpdated()).isEqualTo(1);
        assertThat(items.findByMerchantIdAndSquareVariationId(merchantId, "V-beef").orElseThrow().isSoldByMeasure())
                .isFalse();
        assertThat(sync.sync().itemsUpdated()).isZero();
    }

    @Test
    void anItemArchivedLaterInSquareIsKeptForItsBatches() {
        square.variations.add(new SquareVariation("V-1", "Seasonal cookies", "Regular", null, null, false));
        UUID merchantId = sync.sync().merchantId();

        square.variations.set(0, new SquareVariation("V-1", "Seasonal cookies", "Regular", null, null, true));
        sync.sync();

        assertThat(items.findAllByMerchantIdOrderByNameAsc(merchantId))
                .extracting(Item::getName)
                .containsExactly("Seasonal cookies");
    }

    @Test
    void namesSkusAndTimeZonesAreCleanedUp() {
        assertThat(SquareCatalogSync.itemName(new SquareVariation("v", "Teff", "regular", null, null, false)))
                .isEqualTo("Teff");
        assertThat(SquareCatalogSync.itemName(new SquareVariation("v", " ", "1 KG", null, null, false)))
                .isEqualTo("1 KG");
        assertThat(SquareCatalogSync.itemName(new SquareVariation("v", null, null, null, null, false))).isNull();
        assertThat(SquareCatalogSync.sku(new SquareVariation("v", "x", null, "S".repeat(65), null, false)))
                .isNull();
        assertThat(SquareCatalogSync.timezone(new SquareLocation("l", "x", "UTC", true)))
                .isEqualTo(SquareCatalogSync.FALLBACK_TIMEZONE);
        assertThat(SquareCatalogSync.timezone(new SquareLocation("l", "x", "Mars/Olympus", true)))
                .isEqualTo(SquareCatalogSync.FALLBACK_TIMEZONE);
    }
}
