package com.shelflife.square;

import com.shelflife.catalog.Gtin;
import com.shelflife.catalog.Item;
import com.shelflife.catalog.ItemRepository;
import com.shelflife.square.SquareApi.Measure;
import com.shelflife.square.SquareApi.SquareLocation;
import com.shelflife.square.SquareApi.SquareMerchant;
import com.shelflife.square.SquareApi.SquareVariation;
import com.shelflife.store.Location;
import com.shelflife.store.LocationRepository;
import com.shelflife.store.Merchant;
import com.shelflife.store.MerchantRepository;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Copies the store's business, locations and catalog from Square into ShelfLife. Safe to run again
 * and again: rows are matched by their Square ids, so a second run updates names, SKUs and barcodes
 * instead of adding duplicates. It never deletes anything, because batches may point at an item
 * that was later removed from Square.
 */
@Service
public class SquareCatalogSync {

    private static final Logger log = LoggerFactory.getLogger(SquareCatalogSync.class);

    /** Used when Square has no usable time zone for a location. */
    static final String FALLBACK_TIMEZONE = "America/New_York";

    private static final int NAME_MAX = 255;
    private static final int SKU_MAX = 64;

    private final SquareApi square;
    private final MerchantRepository merchants;
    private final LocationRepository locations;
    private final ItemRepository items;
    private final SquareExpirySync expiry;

    public SquareCatalogSync(SquareApi square, MerchantRepository merchants, LocationRepository locations,
            ItemRepository items, SquareExpirySync expiry) {
        this.square = square;
        this.merchants = merchants;
        this.locations = locations;
        this.items = items;
        this.expiry = expiry;
    }

    /** What one run did; {@code merchantId} is the ShelfLife store id the web app's Settings needs. */
    public record Result(UUID merchantId, int locationsAdded, int locationsUpdated, int itemsAdded,
            int itemsUpdated, int itemsSkipped) {
    }

    @Transactional
    public Result sync() {
        SquareMerchant squareMerchant = square.merchant();
        Merchant merchant = upsertMerchant(squareMerchant);
        UUID merchantId = merchant.getId();

        int locationsAdded = 0;
        int locationsUpdated = 0;
        for (SquareLocation squareLocation : square.locations()) {
            var existing = locations.findByMerchantIdAndSquareLocationId(merchantId, squareLocation.id());
            if (existing.isPresent()) {
                if (updateLocation(existing.get(), squareLocation)) {
                    locationsUpdated++;
                }
            } else if (squareLocation.active()) {
                Location location = new Location(merchantId, locationName(squareLocation), timezone(squareLocation));
                location.linkSquare(squareLocation.id());
                locations.save(location);
                locationsAdded++;
            }
        }

        int itemsAdded = 0;
        int itemsUpdated = 0;
        int itemsSkipped = 0;
        List<SquareVariation> variations = square.variations();
        for (SquareVariation variation : variations) {
            String name = itemName(variation);
            if (name == null) {
                itemsSkipped++;
                continue;
            }
            var existing = items.findByMerchantIdAndSquareVariationId(merchantId, variation.id());
            if (existing.isPresent()) {
                if (updateItem(existing.get(), name, variation)) {
                    itemsUpdated++;
                }
            } else if (variation.itemArchived()) {
                itemsSkipped++;
            } else {
                Item item = new Item(merchantId, name);
                item.linkSquare(variation.id());
                item.changeSku(sku(variation));
                item.changeGtin(gtin(variation));
                sellBy(item, variation);
                items.save(item);
                itemsAdded++;
            }
        }

        // Dates typed into the items' "Expiration date" field in Square become batches.
        expiry.sync(merchantId, variations);

        Result result = new Result(merchantId, locationsAdded, locationsUpdated, itemsAdded, itemsUpdated,
                itemsSkipped);
        log.info("Square sync done for store id {}: {} locations added, {} updated; {} items added, {} updated, "
                        + "{} skipped (of {} in Square)",
                merchantId, locationsAdded, locationsUpdated, itemsAdded, itemsUpdated, itemsSkipped,
                variations.size());
        return result;
    }

    private Merchant upsertMerchant(SquareMerchant squareMerchant) {
        String name = squareMerchant.businessName() == null ? "My store" : truncate(squareMerchant.businessName());
        return merchants.findBySquareMerchantId(squareMerchant.id())
                .map(merchant -> {
                    if (!merchant.getName().equals(name)) {
                        merchant.rename(name);
                    }
                    return merchant;
                })
                .orElseGet(() -> {
                    Merchant merchant = new Merchant(name);
                    merchant.linkSquare(squareMerchant.id());
                    return merchants.save(merchant);
                });
    }

    /** Keeps the name and time zone in step with Square; the digest address is ShelfLife's own. */
    private static boolean updateLocation(Location location, SquareLocation squareLocation) {
        boolean changed = false;
        String name = locationName(squareLocation);
        if (!location.getName().equals(name)) {
            location.rename(name);
            changed = true;
        }
        String zone = timezone(squareLocation);
        if (!location.getTimezone().equals(zone)) {
            location.changeTimezone(zone);
            changed = true;
        }
        return changed;
    }

    private static boolean updateItem(Item item, String name, SquareVariation variation) {
        String sku = sku(variation);
        String gtin = gtin(variation);
        Measure measure = variation.measure();
        boolean changed = !item.getName().equals(name) || !Objects.equals(item.getSku(), sku)
                || !Objects.equals(item.getGtin(), gtin)
                || !Objects.equals(item.getMeasureUnit(), measure == null ? null : measure.unit())
                || !Objects.equals(item.getMeasurePrecision(), measure == null ? null : measure.precision());
        if (changed) {
            item.rename(name);
            item.changeSku(sku);
            item.changeGtin(gtin);
            sellBy(item, variation);
        }
        return changed;
    }

    /** Sold by the piece, or by Square's measure (such as by the pound) when the variation has one. */
    private static void sellBy(Item item, SquareVariation variation) {
        Measure measure = variation.measure();
        if (measure == null) {
            item.sellBy(null, null);
        } else {
            item.sellBy(measure.unit(), measure.precision());
        }
    }

    /** "Kolo — Almi 1/2 KG"; Square's default variation name "Regular" is left off. */
    static String itemName(SquareVariation variation) {
        String item = blankToNull(variation.itemName());
        String option = blankToNull(variation.variationName());
        if (item == null) {
            return option == null ? null : truncate(option);
        }
        if (option == null || option.equalsIgnoreCase("Regular") || option.equalsIgnoreCase(item)) {
            return truncate(item);
        }
        return truncate(item + " — " + option);
    }

    /** A SKU too long for ShelfLife's column is dropped rather than cut, so it never half-matches. */
    static String sku(SquareVariation variation) {
        String sku = blankToNull(variation.sku());
        return sku == null || sku.length() > SKU_MAX ? null : sku;
    }

    /** Square's UPC field holds whatever was typed; only a real barcode with a valid check digit is kept. */
    static String gtin(SquareVariation variation) {
        String upc = variation.upc();
        return Gtin.isValid(upc) ? Gtin.normalize(upc) : null;
    }

    private static String locationName(SquareLocation squareLocation) {
        String name = blankToNull(squareLocation.name());
        return name == null ? "Store" : truncate(name);
    }

    static String timezone(SquareLocation squareLocation) {
        String zone = blankToNull(squareLocation.timezone());
        if (zone == null || !zone.contains("/")) {
            return FALLBACK_TIMEZONE;
        }
        try {
            return ZoneId.of(zone).getId();
        } catch (DateTimeException e) {
            return FALLBACK_TIMEZONE;
        }
    }

    private static String truncate(String text) {
        return text.length() <= NAME_MAX ? text : text.substring(0, NAME_MAX);
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }
}
