package com.shelflife.catalog;

import com.shelflife.common.BaseEntity;
import com.shelflife.common.Text;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/** A product the store sells; maps to one Square item variation once Square is connected. */
@Entity
@Table(name = "item")
public class Item extends BaseEntity {

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private UUID merchantId;

    @Column(name = "square_variation_id", length = 64)
    private String squareVariationId;

    @Column(nullable = false)
    private String name;

    @Column(length = 64)
    private String sku;

    @Column(length = 14)
    private String gtin;

    /** The last expiry date read from the item's "Expiration date" field in Square; null if none yet. */
    @Column(name = "square_expires_on")
    private LocalDate squareExpiresOn;

    /** Square's unit when the item is sold by weight or another measure, like "lb"; null when sold by the piece. */
    @Column(name = "measure_unit", length = 16)
    private String measureUnit;

    /** Decimal places Square allows for {@link #measureUnit}; null when sold by the piece. */
    @Column(name = "measure_precision")
    private Integer measurePrecision;

    protected Item() {
    }

    public Item(UUID merchantId, String name) {
        this.merchantId = Objects.requireNonNull(merchantId, "merchantId is required");
        rename(name);
    }

    public void rename(String newName) {
        this.name = Text.requireNonBlank(newName, "name");
    }

    public void changeSku(String newSku) {
        this.sku = Text.blankToNull(newSku);
    }

    /** Stores the barcode digits only; rejects barcodes with a wrong check digit. */
    public void changeGtin(String newGtin) {
        this.gtin = Gtin.normalize(newGtin);
    }

    public void linkSquare(String squareVariationId) {
        this.squareVariationId = Text.requireNonBlank(squareVariationId, "squareVariationId");
    }

    public UUID getMerchantId() {
        return merchantId;
    }

    public String getSquareVariationId() {
        return squareVariationId;
    }

    public String getName() {
        return name;
    }

    public String getSku() {
        return sku;
    }

    public String getGtin() {
        return gtin;
    }

    /**
     * Marks the item as sold by a measure such as "lb" with that many decimal places, or by the
     * piece when {@code unit} is null.
     */
    public void sellBy(String unit, Integer precision) {
        String label = Text.blankToNull(unit);
        if (label == null) {
            this.measureUnit = null;
            this.measurePrecision = null;
            return;
        }
        if (label.length() > 16) {
            throw new IllegalArgumentException("measure unit is longer than 16 characters");
        }
        if (precision == null || precision < 0 || precision > 5) {
            throw new IllegalArgumentException("measure precision must be 0 to 5");
        }
        this.measureUnit = label;
        this.measurePrecision = precision;
    }

    /** True when Square sells the item by weight or another measure rather than by the piece. */
    public boolean isSoldByMeasure() {
        return measureUnit != null;
    }

    /** Decimal places this item's quantities are kept with: 0 for pieces, 2 when weighed to 0.01 lb. */
    public int quantityScale() {
        return isSoldByMeasure() ? measurePrecision : 0;
    }

    public String getMeasureUnit() {
        return measureUnit;
    }

    public Integer getMeasurePrecision() {
        return measurePrecision;
    }

    public LocalDate getSquareExpiresOn() {
        return squareExpiresOn;
    }

    /** Remembers the Square expiry date ShelfLife has acted on, so it isn't acted on twice. */
    public void rememberSquareExpiry(LocalDate expiresOn) {
        this.squareExpiresOn = expiresOn;
    }
}
