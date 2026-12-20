package com.shelflife.square;

import com.shelflife.catalog.Item;
import com.shelflife.inventory.StockRemover;
import com.shelflife.store.Location;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Takes expired stock out of Square's stock as waste, never more than Square has in stock: whole
 * pieces, or a weight for an item sold by weight, to the decimals Square allows for it.
 */
@Component
class SquareStockRemover implements StockRemover {

    private final SquareApi square;
    private final SquareProperties properties;
    private final Clock clock;

    SquareStockRemover(SquareApi square, SquareProperties properties, Clock clock) {
        this.square = square;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public BigDecimal removeAsWaste(Item item, Location location, BigDecimal amount, String idempotencyKey) {
        String variationId = item.getSquareVariationId();
        String squareLocationId = location.getSquareLocationId();
        if (!properties.isConfigured() || variationId == null || squareLocationId == null
                || amount.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal inStock = square.inStock(List.of(variationId), squareLocationId).get(variationId);
        if (inStock == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal removing = amount.min(inStock.setScale(item.quantityScale(), RoundingMode.DOWN));
        if (removing.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        square.recordWaste(variationId, squareLocationId, removing, idempotencyKey, clock.instant());
        return removing;
    }
}
