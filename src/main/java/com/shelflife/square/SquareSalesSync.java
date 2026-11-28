package com.shelflife.square;

import com.shelflife.catalog.Item;
import com.shelflife.catalog.ItemRepository;
import com.shelflife.inventory.Batch;
import com.shelflife.inventory.BatchRepository;
import com.shelflife.inventory.BatchStatus;
import com.shelflife.square.SquareApi.SquareLineItem;
import com.shelflife.square.SquareApi.SquareOrder;
import com.shelflife.store.Location;
import com.shelflife.store.LocationRepository;
import com.shelflife.store.Merchant;
import com.shelflife.store.MerchantRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Takes units sold in Square off the store's batches, first expiring first out. Only sales made
 * after the first run count, so earlier sales never eat into batches logged later. Each Square
 * order is applied at most once, even though every run re-reads a few minutes of overlap.
 *
 * <p>Units nobody logged a batch for are simply not tracked: not every item needs batches. Items
 * sold by weight (fractional quantities) and refunds are not applied yet.
 */
@Service
public class SquareSalesSync {

    private static final Logger log = LoggerFactory.getLogger(SquareSalesSync.class);

    /** Each run re-reads this much before the cursor, for orders that reach Square's search late. */
    static final Duration OVERLAP = Duration.ofMinutes(15);

    private static final List<BatchStatus> OPEN = List.of(BatchStatus.ACTIVE, BatchStatus.MARKED_DOWN);

    private final SquareApi square;
    private final MerchantRepository merchants;
    private final LocationRepository locations;
    private final ItemRepository items;
    private final BatchRepository batches;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public SquareSalesSync(SquareApi square, MerchantRepository merchants, LocationRepository locations,
            ItemRepository items, BatchRepository batches, JdbcTemplate jdbc, Clock clock) {
        this.square = square;
        this.merchants = merchants;
        this.locations = locations;
        this.items = items;
        this.batches = batches;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * What one run did. {@code unitsApplied} came off batches; {@code unitsUntracked} sold with no
     * open batch left; {@code linesSkipped} couldn't be matched (an item not in ShelfLife, a custom
     * amount, or a fractional quantity such as a sale by weight).
     */
    public record Result(int ordersApplied, int unitsApplied, int unitsUntracked, int linesSkipped,
            int batchesSoldOut) {

        static final Result NOTHING = new Result(0, 0, 0, 0, 0);
    }

    @Transactional
    public Result sync() {
        String squareMerchantId = square.merchant().id();
        Merchant merchant = merchants.findBySquareMerchantId(squareMerchantId).orElse(null);
        if (merchant == null) {
            log.info("Square sales sync waits for the first catalog sync");
            return Result.NOTHING;
        }
        Instant now = clock.instant();
        if (merchant.getSalesSyncedUntil() == null) {
            merchant.advanceSalesSyncedUntil(now);
            log.info("Square sales sync starts counting sales from {}", now);
            return Result.NOTHING;
        }

        UUID merchantId = merchant.getId();
        Map<String, Location> bySquareId = new HashMap<>();
        for (Location location : locations.findAllByMerchantIdOrderByNameAsc(merchantId)) {
            if (location.getSquareLocationId() != null) {
                bySquareId.put(location.getSquareLocationId(), location);
            }
        }
        if (bySquareId.isEmpty()) {
            return Result.NOTHING;
        }

        Instant from = merchant.getSalesSyncedUntil().minus(OVERLAP);
        List<SquareOrder> orders = square.completedOrders(bySquareId.keySet(), from);

        int ordersApplied = 0;
        int applied = 0;
        int untracked = 0;
        int skipped = 0;
        int soldOut = 0;
        for (SquareOrder order : orders) {
            Location location = bySquareId.get(order.locationId());
            if (location == null || !claim(merchantId, order, now)) {
                continue;
            }
            ordersApplied++;
            for (SquareLineItem line : order.lineItems()) {
                Integer units = wholeUnits(line.quantity());
                Item item = line.variationId() == null ? null
                        : items.findByMerchantIdAndSquareVariationId(merchantId, line.variationId()).orElse(null);
                if (units == null || item == null) {
                    skipped++;
                    continue;
                }
                int left = units;
                for (Batch batch : batches.findAllByMerchantIdAndItemIdAndLocationIdAndStatusInOrderByExpiresOnAscCreatedAtAsc(
                        merchantId, item.getId(), location.getId(), OPEN)) {
                    if (left == 0) {
                        break;
                    }
                    int take = Math.min(left, batch.getQuantityRemaining());
                    batch.recordSale(take);
                    left -= take;
                    applied += take;
                    if (batch.getStatus() == BatchStatus.SOLD_OUT) {
                        soldOut++;
                    }
                }
                untracked += left;
            }
        }
        // The next run re-reads from OVERLAP before now, so an order Square indexes a little late is still
        // seen, and the applied-orders table keeps it from counting twice.
        merchant.advanceSalesSyncedUntil(now);

        Result result = new Result(ordersApplied, applied, untracked, skipped, soldOut);
        if (ordersApplied > 0) {
            log.info("Square sales sync: {} orders, {} units off batches ({} batches sold out), {} units without a "
                    + "batch, {} lines skipped", ordersApplied, applied, soldOut, untracked, skipped);
        }
        return result;
    }

    /** Records the order as applied; false if an earlier run already applied it. */
    private boolean claim(UUID merchantId, SquareOrder order, Instant now) {
        int inserted = jdbc.update("""
                insert into square_order_applied (merchant_id, square_order_id, closed_at, applied_at)
                values (?, ?, ?, ?) on conflict do nothing""",
                merchantId, order.id(), java.sql.Timestamp.from(order.closedAt()), java.sql.Timestamp.from(now));
        return inserted == 1;
    }

    /** Whole positive units, or null for fractional, zero or negative quantities. */
    static Integer wholeUnits(BigDecimal quantity) {
        if (quantity == null || quantity.signum() <= 0) {
            return null;
        }
        BigDecimal stripped = quantity.stripTrailingZeros();
        if (stripped.scale() > 0) {
            return null;
        }
        try {
            return stripped.intValueExact();
        } catch (ArithmeticException e) {
            return null;
        }
    }
}
