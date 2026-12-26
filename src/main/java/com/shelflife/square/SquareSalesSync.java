package com.shelflife.square;

import com.shelflife.catalog.Item;
import com.shelflife.catalog.ItemRepository;
import com.shelflife.inventory.Batch;
import com.shelflife.inventory.BatchAction;
import com.shelflife.inventory.BatchEvent;
import com.shelflife.inventory.BatchEventRepository;
import com.shelflife.inventory.BatchRepository;
import com.shelflife.inventory.BatchStatus;
import com.shelflife.inventory.Quantity;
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
 * <p>Units nobody logged a batch for are simply not tracked: not every item needs batches.
 *
 * <p>An item sold by weight or another measure (by the pound, say) takes weight off its batches:
 * 1.25 lb sold is 125 steps of 0.01 lb. A sale only touches batches kept in the same steps as the
 * item is sold in now. Pieces and pounds are never mixed, so a batch logged in pieces before Square
 * sold the item by weight (or the other way round) is left for the staff to close.
 *
 * <p>Each sale line remembers which batches it took units from. When a customer returns that line,
 * the units go back on those same batches (soonest expiry first, so returned units get checked
 * early), never more than the sale took from each. A sold-out batch reopens; a batch thrown away
 * since takes nothing back. Returns of sales ShelfLife never applied (made before counting started,
 * or of items without batches) change nothing.
 *
 * <p>Only stores whose plan includes it ({@code Entitlements.squareSalesSync}: Store Plus, a running
 * trial, complimentary) are synced. For any other store each run restarts counting at now, so sales
 * made while it was off never count later, even though the next run looks back a few minutes.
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
     * amount, or more decimals than the item is sold with). {@code unitsReturned} went back on
     * batches; {@code returnsUntracked} came back but had no batch to go back to.
     *
     * <p>Units are pieces only, since pounds can't be added to pieces. Items sold by weight are in
     * {@code weighed}.
     */
    public record Result(int ordersApplied, int unitsApplied, int unitsUntracked, int linesSkipped,
            int batchesSoldOut, int unitsReturned, int returnsUntracked, Weighed weighed) {

        static final Result NOTHING = new Result(0, 0, 0, 0, 0, 0, 0, new Weighed(0, 0, 0, 0));
    }

    /**
     * Lines of items sold by weight or another measure: sales and returns that moved weight on a
     * batch, and those with some weight that had no batch. A line partly covered is in both.
     */
    public record Weighed(int salesApplied, int salesUntracked, int returnsApplied, int returnsUntracked) {
    }

    /** Running totals for one run. */
    private static final class Tally {
        int orders;
        int applied;
        int untracked;
        int skipped;
        int soldOut;
        int returned;
        int returnsUntracked;
        int weighedSales;
        int weighedSalesUntracked;
        int weighedReturns;
        int weighedReturnsUntracked;

        Result result() {
            return new Result(orders, applied, untracked, skipped, soldOut, returned, returnsUntracked,
                    new Weighed(weighedSales, weighedSalesUntracked, weighedReturns, weighedReturnsUntracked));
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
        if (!merchant.entitlements(now, 1).squareSalesSync()) {
            // Not on the plan (Store, or closed): staff keep batches up to date by hand. Counting restarts
            // at every such run, so sales made meanwhile never land on batches if the store moves to Store Plus.
            merchant.startCountingSalesFrom(now);
            log.debug("Square sales sync skipped: {} plan has no sales sync", merchant.getPlan());
            return Result.NOTHING;
        }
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

        Instant countedFrom = merchant.getSalesCountedFrom();
        Tally tally = new Tally();
        for (SquareOrder order : orders) {
            Location location = bySquareId.get(order.locationId());
            boolean beforeCounting = countedFrom != null && order.closedAt().isBefore(countedFrom);
            if (location == null || beforeCounting || !claim(merchantId, order, now)) {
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
                    + "batch, {} lines skipped, {} returned units back on batches, {} returned units without a batch; "
                    + "sold by weight: {} sales off batches, {} sales without enough in batches, {} returns back on "
                    + "batches, {} returns without a batch",
                    result.ordersApplied(), result.unitsApplied(), result.batchesSoldOut(), result.unitsUntracked(),
                    result.linesSkipped(), result.unitsReturned(), result.returnsUntracked(),
                    result.weighed().salesApplied(), result.weighed().salesUntracked(),
                    result.weighed().returnsApplied(), result.weighed().returnsUntracked());
        }
        return result;
    }

    private void applySale(UUID merchantId, Location location, SquareOrder order, SquareLineItem line,
            Tally tally) {
        Item item = item(merchantId, line.variationId());
        Integer sold = item == null ? null : steps(line.quantity(), item.quantityScale());
        if (sold == null) {
            tally.skipped++;
            return;
        }
        int left = sold;
        for (Batch batch : batches.findAllByMerchantIdAndItemIdAndLocationIdAndStatusInOrderByExpiresOnAscCreatedAtAsc(
                merchantId, item.getId(), location.getId(), OPEN)) {
            if (left == 0) {
                break;
            }
            if (batch.getQuantityScale() != item.quantityScale()) {
                continue;
            }
            int take = Math.min(left, batch.getQuantityRemaining());
            batch.recordSale(take);
            events.save(BatchEvent.fromSquare(batch, BatchAction.SOLD, take, order.closedAt()));
            left -= take;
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
        if (item.isSoldByMeasure()) {
            tally.weighedSales += left < sold ? 1 : 0;
            tally.weighedSalesUntracked += left > 0 ? 1 : 0;
        } else {
            tally.applied += sold - left;
            tally.untracked += left;
        }
    }

    /** One batch a sale line took from, and how much (in the batch's steps) can still come back. */
    private record Allocation(UUID batchId, int returnable, int scale) {
    }

    private void applyReturn(UUID merchantId, SquareOrder order, SquareReturnLine line, Tally tally) {
        Item item = item(merchantId, line.variationId());
        List<Allocation> allocations = allocations(merchantId, line);
        // A sale line only takes from batches of one scale. Read the return in that scale, even if the
        // item has changed in Square since.
        int scale = !allocations.isEmpty() ? allocations.get(0).scale() : item == null ? 0 : item.quantityScale();
        Integer cameBack = steps(line.quantity(), scale);
        if (cameBack == null) {
            tally.skipped++;
            return;
        }
        int left = cameBack;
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
        }
        if (scale > 0 || (item != null && item.isSoldByMeasure())) {
            tally.weighedReturns += left < cameBack ? 1 : 0;
            tally.weighedReturnsUntracked += left > 0 ? 1 : 0;
        } else {
            tally.returned += cameBack - left;
            tally.returnsUntracked += left;
        }
    }

    /** The batches the returned line's sale took from, soonest expiry first; empty if unknown. */
    private List<Allocation> allocations(UUID merchantId, SquareReturnLine line) {
        if (line.sourceOrderId() == null || line.sourceLineUid() == null) {
            return List.of();
        }
        return jdbc.query("""
                select a.batch_id, a.quantity - a.quantity_returned as returnable, b.quantity_scale
                from square_sale_allocation a
                join batch b on b.merchant_id = a.merchant_id and b.id = a.batch_id
                where a.merchant_id = ? and a.square_order_id = ? and a.square_line_uid = ?
                  and a.quantity > a.quantity_returned
                order by b.expires_on asc, b.created_at asc""",
                (rs, row) -> new Allocation(rs.getObject("batch_id", UUID.class), rs.getInt("returnable"),
                        rs.getInt("quantity_scale")),
                merchantId, line.sourceOrderId(), line.sourceLineUid());
    }

    /** Records the order as applied; false if an earlier run already applied it. */
    private boolean claim(UUID merchantId, SquareOrder order, Instant now) {
        int inserted = jdbc.update("""
                insert into square_order_applied (merchant_id, square_order_id, closed_at, applied_at)
                values (?, ?, ?, ?) on conflict do nothing""",
                merchantId, order.id(), java.sql.Timestamp.from(order.closedAt()), java.sql.Timestamp.from(now));
        return inserted == 1;
    }

    private Item item(UUID merchantId, String variationId) {
        return variationId == null ? null
                : items.findByMerchantIdAndSquareVariationId(merchantId, variationId).orElse(null);
    }

    /**
     * A Square quantity in steps of {@code scale} decimals (whole pieces for 0; 1.25 lb is 125 for 2),
     * or null when it is missing, not positive, too large, or has more decimals than that.
     */
    static Integer steps(BigDecimal quantity, int scale) {
        if (quantity == null) {
            return null;
        }
        try {
            return Quantity.toSteps(quantity, scale, null);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
