package com.shelflife.square;

import com.shelflife.catalog.Item;
import com.shelflife.catalog.ItemRepository;
import com.shelflife.inventory.Batch;
import com.shelflife.inventory.BatchAction;
import com.shelflife.inventory.BatchEvent;
import com.shelflife.inventory.BatchEventRepository;
import com.shelflife.inventory.BatchRepository;
import com.shelflife.inventory.BatchStatus;
import com.shelflife.square.SquareApi.SquareLineItem;
import com.shelflife.square.SquareApi.SquareOrder;
import com.shelflife.square.SquareApi.SquareReturnLine;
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
 * sold by weight or another measure (by the pound, say) are not applied yet: batches count
 * pieces, and two pounds of beef sold is not two pieces off a batch. Their lines are counted apart.
 *
 * <p>Each sale line remembers which batches it took units from. When a customer returns that line,
 * the units go back on those same batches (soonest expiry first, so returned units get checked
 * early), never more than the sale took from each. A sold-out batch reopens; a batch thrown away
 * since takes nothing back. Returns of sales ShelfLife never applied (made before counting started,
 * or of items without batches) change nothing.
 *
 * <p>Every sale and return applied to a batch is written to the batch's history (source
 * {@code SQUARE}, time = when the Square order closed) in the same transaction.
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
    private final BatchEventRepository events;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public SquareSalesSync(SquareApi square, MerchantRepository merchants, LocationRepository locations,
            ItemRepository items, BatchRepository batches, BatchEventRepository events, JdbcTemplate jdbc,
            Clock clock) {
        this.square = square;
        this.merchants = merchants;
        this.locations = locations;
        this.items = items;
        this.batches = batches;
        this.events = events;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * What one run did. {@code unitsApplied} came off batches; {@code unitsUntracked} sold with no
     * open batch left; {@code linesSkipped} couldn't be matched (an item not in ShelfLife, a custom
     * amount, or a fractional quantity). {@code linesByMeasure} were items Square sells by weight or
     * another measure, which batches can't follow yet. {@code unitsReturned} went back on batches;
     * {@code returnsUntracked} came back but had no batch to go back to.
     */
    public record Result(int ordersApplied, int unitsApplied, int unitsUntracked, int linesSkipped,
            int linesByMeasure, int batchesSoldOut, int unitsReturned, int returnsUntracked) {

        static final Result NOTHING = new Result(0, 0, 0, 0, 0, 0, 0, 0);
    }

    /** Running totals for one run. */
    private static final class Tally {
        int orders;
        int applied;
        int untracked;
        int skipped;
        int byMeasure;
        int soldOut;
        int returned;
        int returnsUntracked;

        Result result() {
            return new Result(orders, applied, untracked, skipped, byMeasure, soldOut, returned, returnsUntracked);
        }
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

        Tally tally = new Tally();
        for (SquareOrder order : orders) {
            Location location = bySquareId.get(order.locationId());
            if (location == null || !claim(merchantId, order, now)) {
                continue;
            }
            tally.orders++;
            for (SquareLineItem line : order.lineItems()) {
                applySale(merchantId, location, order, line, tally);
            }
            for (SquareReturnLine line : order.returns()) {
                applyReturn(merchantId, order, line, tally);
            }
        }
        // The next run re-reads from OVERLAP before now, so an order Square indexes a little late is still
        // seen, and the applied-orders table keeps it from counting twice.
        merchant.advanceSalesSyncedUntil(now);

        Result result = tally.result();
        if (result.ordersApplied() > 0) {
            log.info("Square sales sync: {} orders, {} units off batches ({} batches sold out), {} units without a "
                    + "batch, {} lines skipped, {} lines sold by weight (not tracked yet), {} returned units back on "
                    + "batches, {} returned units without a batch",
                    result.ordersApplied(), result.unitsApplied(), result.batchesSoldOut(), result.unitsUntracked(),
                    result.linesSkipped(), result.linesByMeasure(), result.unitsReturned(), result.returnsUntracked());
        }
        return result;
    }

    private void applySale(UUID merchantId, Location location, SquareOrder order, SquareLineItem line,
            Tally tally) {
        Item item = line.variationId() == null ? null
                : items.findByMerchantIdAndSquareVariationId(merchantId, line.variationId()).orElse(null);
        if (item != null && item.isSoldByMeasure()) {
            // "2" here means two pounds (or kilos), even when it is a whole number.
            tally.byMeasure++;
            return;
        }
        Integer units = wholeUnits(line.quantity());
        if (units == null || item == null) {
            tally.skipped++;
            return;
        }
        int left = units;
        for (Batch batch : batches.findAllByMerchantIdAndItemIdAndLocationIdAndStatusInOrderByExpiresOnAscCreatedAtAsc(
                merchantId, item.getId(), location.getId(), OPEN)) {
            if (left == 0) {
                break;
            }
            int take = Math.min(left, batch.getQuantityRemaining());
            batch.recordSale(take);
            events.save(BatchEvent.fromSquare(batch, BatchAction.SOLD, take, order.closedAt()));
            left -= take;
            tally.applied += take;
            if (batch.getStatus() == BatchStatus.SOLD_OUT) {
                tally.soldOut++;
            }
            if (line.uid() != null) {
                // Remember where these units came from, so a return can put them back.
                jdbc.update("""
                        insert into square_sale_allocation
                            (merchant_id, square_order_id, square_line_uid, batch_id, quantity)
                        values (?, ?, ?, ?, ?)
                        on conflict (merchant_id, square_order_id, square_line_uid, batch_id)
                        do update set quantity = square_sale_allocation.quantity + excluded.quantity""",
                        merchantId, order.id(), line.uid(), batch.getId(), take);
            }
        }
        tally.untracked += left;
    }

    /** One batch a sale line took units from, and how many of them can still come back. */
    private record Allocation(UUID batchId, int returnable) {
    }

    private void applyReturn(UUID merchantId, SquareOrder order, SquareReturnLine line, Tally tally) {
        Integer units = wholeUnits(line.quantity());
        if (units == null) {
            tally.skipped++;
            return;
        }
        if (line.sourceOrderId() == null || line.sourceLineUid() == null) {
            tally.returnsUntracked += units;
            return;
        }
        List<Allocation> allocations = jdbc.query("""
                select a.batch_id, a.quantity - a.quantity_returned as returnable
                from square_sale_allocation a
                join batch b on b.merchant_id = a.merchant_id and b.id = a.batch_id
                where a.merchant_id = ? and a.square_order_id = ? and a.square_line_uid = ?
                  and a.quantity > a.quantity_returned
                order by b.expires_on asc, b.created_at asc""",
                (rs, row) -> new Allocation(rs.getObject("batch_id", UUID.class), rs.getInt("returnable")),
                merchantId, line.sourceOrderId(), line.sourceLineUid());
        int left = units;
        for (Allocation allocation : allocations) {
            if (left == 0) {
                break;
            }
            Batch batch = batches.findByMerchantIdAndId(merchantId, allocation.batchId()).orElse(null);
            if (batch == null || batch.getStatus() == BatchStatus.WASTED) {
                continue;
            }
            int give = Math.min(left, Math.min(allocation.returnable(),
                    batch.getQuantityReceived() - batch.getQuantityRemaining()));
            if (give <= 0) {
                continue;
            }
            batch.recordReturn(give);
            events.save(BatchEvent.fromSquare(batch, BatchAction.RETURNED, give, order.closedAt()));
            jdbc.update("""
                    update square_sale_allocation set quantity_returned = quantity_returned + ?
                    where merchant_id = ? and square_order_id = ? and square_line_uid = ? and batch_id = ?""",
                    give, merchantId, line.sourceOrderId(), line.sourceLineUid(), allocation.batchId());
            left -= give;
            tally.returned += give;
        }
        tally.returnsUntracked += left;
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
