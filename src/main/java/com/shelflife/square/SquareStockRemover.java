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
 * Takes expired units out of Square's stock as waste, never more than Square has in stock. Items
 * sold by weight are left alone.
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
    public int removeAsWaste(Item item, Location location, int quantity, String idempotencyKey) {
        String variationId = item.getSquareVariationId();
        String squareLocationId = location.getSquareLocationId();
        // Batches count pieces; Square counts an item sold by weight in pounds or kilos, so taking
        // "pieces" out of that stock would remove the wrong amount.
        if (!properties.isConfigured() || variationId == null || squareLocationId == null || quantity <= 0
                || item.isSoldByMeasure()) {
            return 0;
        }
        BigDecimal inStock = square.inStock(List.of(variationId), squareLocationId).get(variationId);
        int available = inStock == null || inStock.signum() <= 0 ? 0
                : inStock.setScale(0, RoundingMode.DOWN).intValueExact();
        int removing = Math.min(quantity, available);
        if (removing <= 0) {
            return 0;
        }
        square.recordWaste(variationId, squareLocationId, removing, idempotencyKey, clock.instant());
        return removing;
    }
}
