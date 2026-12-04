package com.shelflife.inventory;

import java.time.LocalDate;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The expiring-soon list for one store.
 *
 * @param storeToday the store's own calendar date the list was judged against
 * @param withinDays how many days ahead the list looks; expired batches still on the shelf are always included
 * @param counts number of batches per window, every window present (zero if empty)
 * @param knownValueAtRiskCents total cost of the listed units whose unit cost is known
 * @param batchesWithUnknownCost listed batches with no unit cost, so the total is a lower bound when this is above zero
 */
public record ExpiringReport(
        UUID locationId,
        String locationName,
        LocalDate storeToday,
        int withinDays,
        Map<ExpiryWindow, Long> counts,
        long knownValueAtRiskCents,
        int batchesWithUnknownCost,
        List<ExpiringBatch> batches) {

    /** The same report without the given batches, with its counts and totals worked out again. */
    public ExpiringReport without(Collection<UUID> batchIds) {
        if (batchIds.isEmpty()) {
            return this;
        }
        List<ExpiringBatch> kept = batches.stream().filter(b -> !batchIds.contains(b.batchId())).toList();
        Map<ExpiryWindow, Long> keptCounts = new EnumMap<>(ExpiryWindow.class);
        for (ExpiryWindow window : ExpiryWindow.values()) {
            keptCounts.put(window, 0L);
        }
        long value = 0;
        int unknown = 0;
        for (ExpiringBatch batch : kept) {
            keptCounts.merge(batch.window(), 1L, Long::sum);
            if (batch.valueAtRiskCents() == null) {
                unknown++;
            } else {
                value += batch.valueAtRiskCents();
            }
        }
        return new ExpiringReport(locationId, locationName, storeToday, withinDays, Map.copyOf(keptCounts), value,
                unknown, kept);
    }
}
