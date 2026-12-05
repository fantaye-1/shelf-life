package com.shelflife.inventory;

import com.shelflife.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * One change to a batch, kept for the audit log. Events are only added, never edited or removed,
 * and are written in the same transaction as the change, so a failed change leaves no event.
 */
@Entity
@Table(name = "batch_event")
public class BatchEvent extends BaseEntity {

    // Filled by the database (identity column); used only to order events.
    @Column(insertable = false, updatable = false)
    private Long seq;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private UUID merchantId;

    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 24)
    private BatchAction action;

    @Column(updatable = false)
    private Integer quantity;

    @Column(name = "expires_on_before", updatable = false)
    private LocalDate expiresOnBefore;

    @Column(name = "expires_on_after", updatable = false)
    private LocalDate expiresOnAfter;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 16)
    private BatchEventSource source;

    protected BatchEvent() {
    }

    private BatchEvent(Batch batch, BatchAction action, Integer quantity, LocalDate expiresOnBefore,
            LocalDate expiresOnAfter, Instant recordedAt, BatchEventSource source) {
        this.merchantId = batch.getMerchantId();
        this.batchId = Objects.requireNonNull(batch.getId(), "batch must be saved before its history");
        this.action = action;
        this.quantity = quantity;
        this.expiresOnBefore = expiresOnBefore;
        this.expiresOnAfter = expiresOnAfter;
        this.recordedAt = Objects.requireNonNull(recordedAt, "recordedAt is required");
        this.source = Objects.requireNonNull(source, "source is required");
    }

    /** An action someone took in the app that moved units (logged, sold, sold out, wasted). */
    static BatchEvent moved(Batch batch, BatchAction action, int quantity, Instant recordedAt) {
        return moved(batch, action, quantity, BatchEventSource.APP, recordedAt);
    }

    /** An action that moved units (logged, sold, sold out, wasted, returned), from the given source. */
    static BatchEvent moved(Batch batch, BatchAction action, int quantity, BatchEventSource source,
            Instant recordedAt) {
        if (action == BatchAction.MARKED_DOWN || action == BatchAction.EXPIRY_CORRECTED) {
            throw new IllegalArgumentException(action + " moves no units");
        }
        return new BatchEvent(batch, action, quantity, null, null, recordedAt, source);
    }

    /**
     * A change the Square sync made: a batch started from a Square expiration date ({@code LOGGED}),
     * units sold in Square ({@code SOLD}) or returned in Square ({@code RETURNED}).
     */
    public static BatchEvent fromSquare(Batch batch, BatchAction action, int quantity, Instant recordedAt) {
        if (action != BatchAction.LOGGED && action != BatchAction.SOLD && action != BatchAction.RETURNED) {
            throw new IllegalArgumentException("The Square sync doesn't record " + action);
        }
        return moved(batch, action, quantity, BatchEventSource.SQUARE, recordedAt);
    }

    static BatchEvent markedDown(Batch batch, Instant recordedAt) {
        return new BatchEvent(batch, BatchAction.MARKED_DOWN, null, null, null, recordedAt, BatchEventSource.APP);
    }

    static BatchEvent expiryCorrected(Batch batch, LocalDate before, LocalDate after, Instant recordedAt) {
        return new BatchEvent(batch, BatchAction.EXPIRY_CORRECTED, null,
                Objects.requireNonNull(before), Objects.requireNonNull(after), recordedAt, BatchEventSource.APP);
    }

    public UUID getMerchantId() {
        return merchantId;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public BatchAction getAction() {
        return action;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public LocalDate getExpiresOnBefore() {
        return expiresOnBefore;
    }

    public LocalDate getExpiresOnAfter() {
        return expiresOnAfter;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }

    public BatchEventSource getSource() {
        return source;
    }
}
