package com.shelflife.square;

import com.shelflife.catalog.Item;
import com.shelflife.catalog.ItemRepository;
import com.shelflife.inventory.Batch;
import com.shelflife.inventory.BatchAction;
import com.shelflife.inventory.BatchEvent;
import com.shelflife.inventory.BatchEventRepository;
import com.shelflife.inventory.BatchRepository;
import com.shelflife.inventory.BatchStatus;
import com.shelflife.square.SquareApi.SquareVariation;
import com.shelflife.store.Location;
import com.shelflife.store.LocationRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns the "Expiration date" the owner types on an item in the Square Dashboard into a batch, so
 * stock can be dated without opening ShelfLife. When an item's date is new or changed, the units
 * Square has in stock at each location that aren't in a batch yet become one batch with that date.
 * If every unit is already in a batch (the owner logged it in ShelfLife too), nothing is added.
 *
 * <p>Each date is acted on once: the item remembers the last date it saw. Clearing the field in
 * Square changes nothing. Units sold by weight (fractions) are rounded down. The batch takes the
 * item's unit cost from Square, so the dollars at risk are known. Each batch added this way is
 * written to its history as {@code LOGGED} with source {@code SQUARE}.
 */
@Service
public class SquareExpirySync {

    private static final Logger log = LoggerFactory.getLogger(SquareExpirySync.class);

    private static final List<BatchStatus> OPEN = List.of(BatchStatus.ACTIVE, BatchStatus.MARKED_DOWN);

    private final SquareApi square;
    private final ItemRepository items;
    private final LocationRepository locations;
    private final BatchRepository batches;
    private final BatchEventRepository events;
    private final Clock clock;

    public SquareExpirySync(SquareApi square, ItemRepository items, LocationRepository locations,
            BatchRepository batches, BatchEventRepository events, Clock clock) {
        this.square = square;
        this.items = items;
        this.locations = locations;
        this.batches = batches;
        this.events = events;
        this.clock = clock;
    }

    /** What one run did. */
    public record Result(int datesRead, int batchesAdded, int unitsAdded) {
    }

    /**
     * Reads the expiration dates from these Square variations (as just returned by Square) for the
     * given store, adding batches where a date is new.
     */
    @Transactional
    public Result sync(UUID merchantId, List<SquareVariation> variations) {
        Map<String, Item> changed = new LinkedHashMap<>();
        Map<String, LocalDate> dates = new LinkedHashMap<>();
        Map<String, Integer> costs = new LinkedHashMap<>();
        for (SquareVariation variation : variations) {
            LocalDate date = ExpiryDates.parse(variation.expiresOn());
            if (date == null) {
                if (variation.expiresOn() != null) {
                    log.warn("Square item {} has an expiration date ShelfLife can't read: '{}' (use 12/31/2026)",
                            variation.id(), variation.expiresOn());
                }
                continue;
            }
            items.findByMerchantIdAndSquareVariationId(merchantId, variation.id())
                    // Stock sold by weight is in pounds or kilos, not pieces, so it can't become a batch yet.
                    .filter(item -> !item.isSoldByMeasure())
                    .filter(item -> !date.equals(item.getSquareExpiresOn()))
                    .ifPresent(item -> {
                        changed.put(variation.id(), item);
                        dates.put(variation.id(), date);
                        costs.put(variation.id(), variation.unitCostCents());
                    });
        }
        if (changed.isEmpty()) {
            return new Result(0, 0, 0);
        }

        int batchesAdded = 0;
        int unitsAdded = 0;
        for (Location location : locations.findAllByMerchantIdOrderByNameAsc(merchantId)) {
            if (location.getSquareLocationId() == null) {
                continue;
            }
            Map<String, BigDecimal> stock = square.inStock(new ArrayList<>(changed.keySet()),
                    location.getSquareLocationId());
            for (var entry : changed.entrySet()) {
                Item item = entry.getValue();
                int onHand = whole(stock.get(entry.getKey()));
                int inBatches = batches
                        .findAllByMerchantIdAndItemIdAndLocationIdAndStatusInOrderByExpiresOnAscCreatedAtAsc(
                                merchantId, item.getId(), location.getId(), OPEN)
                        .stream().mapToInt(Batch::getQuantityRemaining).sum();
                int untracked = onHand - inBatches;
                if (untracked > 0) {
                    Batch batch = batches.save(new Batch(merchantId, item.getId(), location.getId(),
                            dates.get(entry.getKey()), untracked, costs.get(entry.getKey())));
                    events.save(BatchEvent.fromSquare(batch, BatchAction.LOGGED, untracked, clock.instant()));
                    batchesAdded++;
                    unitsAdded += untracked;
                }
            }
        }
        changed.forEach((variationId, item) -> item.rememberSquareExpiry(dates.get(variationId)));

        log.info("Square expiration dates for store id {}: {} new dates, {} batches added ({} units)",
                merchantId, changed.size(), batchesAdded, unitsAdded);
        return new Result(changed.size(), batchesAdded, unitsAdded);
    }

    private static int whole(BigDecimal quantity) {
        if (quantity == null || quantity.signum() <= 0) {
            return 0;
        }
        return quantity.setScale(0, RoundingMode.DOWN).intValueExact();
    }
}
