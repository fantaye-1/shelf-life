package com.shelflife.inventory;

import com.shelflife.catalog.Item;
import com.shelflife.catalog.ItemRepository;
import com.shelflife.store.Location;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Pulls expired stock: every open batch whose date has passed is written off as waste in ShelfLife
 * and, when the item is linked to Square, taken out of Square's stock as waste too. The morning
 * email tells the store which units to take off the shelf. Nothing is pulled on its expiry day; it
 * is pulled the morning after.
 */
@Service
public class ExpiredStockPuller {

    private static final Logger log = LoggerFactory.getLogger(ExpiredStockPuller.class);

    private static final List<BatchStatus> OPEN = List.of(BatchStatus.ACTIVE, BatchStatus.MARKED_DOWN);

    private final BatchRepository batches;
    private final WasteEntryRepository waste;
    private final BatchEventRepository events;
    private final ItemRepository items;
    private final ObjectProvider<StockRemover> remover;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public ExpiredStockPuller(BatchRepository batches, WasteEntryRepository waste, BatchEventRepository events,
            ItemRepository items, ObjectProvider<StockRemover> remover, TransactionTemplate transactions,
            Clock clock) {
        this.batches = batches;
        this.waste = waste;
        this.events = events;
        this.items = items;
        this.remover = remover;
        this.transactions = transactions;
        this.clock = clock;
    }

    /**
     * One expired batch to take off the shelf. {@code quantity} is pieces, or a weight in
     * {@code measureUnit} (null for pieces). {@code lossCents} is null when the cost is unknown.
     */
    public record ToPull(java.util.UUID batchId, String itemName, String sku, LocalDate expiresOn,
            BigDecimal quantity, String measureUnit, Long lossCents) {
    }

    /** The open batches at this store whose expiry date is before the store's today. Changes nothing. */
    public List<ToPull> expired(Location location, LocalDate storeToday) {
        List<ToPull> result = new ArrayList<>();
        for (Batch batch : batches.findAllByMerchantIdAndLocationIdAndStatusInAndExpiresOnLessThanEqualOrderByExpiresOnAsc(
                location.getMerchantId(), location.getId(), OPEN, storeToday.minusDays(1))) {
            if (batch.getQuantityRemaining() <= 0) {
                continue;
            }
            Item item = items.findByMerchantIdAndId(location.getMerchantId(), batch.getItemId()).orElse(null);
            result.add(new ToPull(batch.getId(), item == null ? null : item.getName(),
                    item == null ? null : item.getSku(), batch.getExpiresOn(),
                    batch.amount(batch.getQuantityRemaining()), item == null ? null : item.getMeasureUnit(),
                    batch.costOf(batch.getQuantityRemaining())));
        }
        return result;
    }

    /**
     * Writes these batches off as waste and takes the units or weight out of Square's stock. Each batch is
     * handled on its own: one that fails is logged and stays open, so the next morning tries again.
     *
     * @return how many batches were pulled
     */
    public int pull(Location location, List<ToPull> toPull) {
        int pulled = 0;
        for (ToPull candidate : toPull) {
            try {
                Boolean done = transactions.execute(status -> pullOne(location, candidate.batchId()));
                if (Boolean.TRUE.equals(done)) {
                    pulled++;
                }
            } catch (RuntimeException e) {
                log.warn("Could not pull expired batch {}; it will be tried again tomorrow", candidate.batchId(), e);
            }
        }
        return pulled;
    }

    private boolean pullOne(Location location, java.util.UUID batchId) {
        Batch batch = batches.findByMerchantIdAndId(location.getMerchantId(), batchId).orElse(null);
        if (batch == null || !OPEN.contains(batch.getStatus()) || batch.getQuantityRemaining() <= 0) {
            return false;
        }
        int quantity = batch.getQuantityRemaining();
        Item item = items.findByMerchantIdAndId(location.getMerchantId(), batch.getItemId()).orElse(null);
        StockRemover pos = remover.getIfAvailable();
        // Square counts the item the way it is sold now. A batch kept in other steps (logged in pieces
        // before the item was sold by the pound) would take the wrong amount, so Square is left alone.
        if (pos != null && item != null && batch.getQuantityScale() == item.quantityScale()) {
            BigDecimal amount = batch.amount(quantity);
            BigDecimal removed = pos.removeAsWaste(item, location, amount, "shelflife-expired-" + batchId);
            log.info("Took {} of {} expired of item {} out of Square stock", removed.toPlainString(),
                    Quantity.format(amount, item.getMeasureUnit()), item.getId());
        }
        Instant now = clock.instant();
        waste.save(batch.recordWaste(quantity, now));
        events.save(BatchEvent.moved(batch, BatchAction.WASTED, quantity, BatchEventSource.AUTO, now));
        batches.save(batch);
        return true;
    }
}
