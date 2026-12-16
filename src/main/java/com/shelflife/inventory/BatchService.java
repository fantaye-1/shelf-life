package com.shelflife.inventory;

import com.shelflife.catalog.Item;
import com.shelflife.catalog.ItemRepository;
import com.shelflife.store.Location;
import com.shelflife.store.LocationRepository;
import com.shelflife.web.NotFoundException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Batch use cases. Every method takes the merchant id first and only touches that merchant's
 * batches, items and locations. The status rules live in {@link Batch}; this class only loads,
 * checks ownership and saves.
 */
@Service
@Transactional
public class BatchService {

    /** What a list shows when no status is asked for: what is still on the shelf. */
    static final Set<BatchStatus> OPEN = EnumSet.of(BatchStatus.ACTIVE, BatchStatus.MARKED_DOWN);

    private final BatchRepository batches;
    private final ItemRepository items;
    private final LocationRepository locations;
    private final BatchEventRepository events;
    private final Clock clock;

    public BatchService(BatchRepository batches, ItemRepository items, LocationRepository locations,
            BatchEventRepository events, Clock clock) {
        this.batches = batches;
        this.items = items;
        this.locations = locations;
        this.events = events;
        this.clock = clock;
    }

    public BatchResponse log(UUID merchantId, BatchRequest request) {
        // Both checks answer 404 for another store's ids, so ids of other stores are never revealed.
        Item item = items.findByMerchantIdAndId(merchantId, request.itemId())
                .orElseThrow(() -> new NotFoundException("Item", request.itemId()));
        Location location = location(merchantId, request.locationId());
        // An item sold by weight is kept in its unit's smallest step (0.01 lb); anything else in pieces.
        int scale = item.isSoldByMeasure() ? item.getMeasurePrecision() : 0;
        int quantity = Quantity.toSteps(request.quantity(), scale, item.getMeasureUnit());
        Batch batch = batches.save(new Batch(merchantId, request.itemId(), request.locationId(),
                request.expiresOn(), quantity, request.unitCostCents(), scale));
        events.save(BatchEvent.moved(batch, BatchAction.LOGGED, quantity, clock.instant()));
        return BatchResponse.of(batch, location.today(clock));
    }

    @Transactional(readOnly = true)
    public BatchResponse get(UUID merchantId, UUID batchId) {
        return view(merchantId, batch(merchantId, batchId));
    }

    /** Batches at one store, soonest expiry first. Without statuses, only open batches are listed. */
    @Transactional(readOnly = true)
    public List<BatchResponse> listAtLocation(UUID merchantId, UUID locationId,
            Collection<BatchStatus> statuses) {
        Location location = location(merchantId, locationId);
        Collection<BatchStatus> wanted = statuses == null || statuses.isEmpty() ? OPEN : statuses;
        LocalDate today = location.today(clock);
        return batches.findAllByMerchantIdAndLocationIdAndStatusInOrderByExpiresOnAsc(
                        merchantId, locationId, wanted)
                .stream().map(batch -> BatchResponse.of(batch, today)).toList();
    }

    /** What happened to one batch in the app, oldest first. */
    @Transactional(readOnly = true)
    public List<BatchEventResponse> history(UUID merchantId, UUID batchId) {
        int scale = batch(merchantId, batchId).getQuantityScale();
        return events.findAllByMerchantIdAndBatchIdOrderBySeqAsc(merchantId, batchId)
                .stream().map(event -> BatchEventResponse.of(event, scale)).toList();
    }

    /** Marks a batch down. Marking down again is harmless and adds nothing to the history. */
    public BatchResponse markDown(UUID merchantId, UUID batchId) {
        Batch batch = batch(merchantId, batchId);
        boolean wasMarkedDown = batch.getStatus() == BatchStatus.MARKED_DOWN;
        batch.markDown();
        if (!wasMarkedDown) {
            events.save(BatchEvent.markedDown(batch, clock.instant()));
        }
        return view(merchantId, batch);
    }

    /** Records a sale of {@code amount}: pieces, or a weight like 0.5 for a batch kept in weight. */
    public BatchResponse recordSale(UUID merchantId, UUID batchId, BigDecimal amount) {
        Batch batch = batch(merchantId, batchId);
        int quantity = Quantity.toSteps(amount, batch.getQuantityScale(), null);
        batch.recordSale(quantity);
        events.save(BatchEvent.moved(batch, BatchAction.SOLD, quantity, clock.instant()));
        return view(merchantId, batch);
    }

    /** The shelf is empty: what was left counts as sold, and the history keeps how many that was. */
    public BatchResponse markSoldOut(UUID merchantId, UUID batchId) {
        Batch batch = batch(merchantId, batchId);
        int left = batch.getQuantityRemaining();
        batch.markSoldOut();
        events.save(BatchEvent.moved(batch, BatchAction.SOLD_OUT, left, clock.instant()));
        return view(merchantId, batch);
    }

    /** Fixes the expiry date. Saving the same date again adds nothing to the history. */
    public BatchResponse correctExpiry(UUID merchantId, UUID batchId, LocalDate expiresOn) {
        Batch batch = batch(merchantId, batchId);
        LocalDate before = batch.getExpiresOn();
        batch.correctExpiry(expiresOn);
        if (!before.equals(expiresOn)) {
            events.save(BatchEvent.expiryCorrected(batch, before, expiresOn, clock.instant()));
        }
        return view(merchantId, batch);
    }

    private Batch batch(UUID merchantId, UUID batchId) {
        return batches.findByMerchantIdAndId(merchantId, batchId)
                .orElseThrow(() -> new NotFoundException("Batch", batchId));
    }

    private Location location(UUID merchantId, UUID locationId) {
        return locations.findByMerchantIdAndId(merchantId, locationId)
                .orElseThrow(() -> new NotFoundException("Location", locationId));
    }

    private BatchResponse view(UUID merchantId, Batch batch) {
        return BatchResponse.of(batch, location(merchantId, batch.getLocationId()).today(clock));
    }
}
