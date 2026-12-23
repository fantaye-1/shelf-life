package com.shelflife.square;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** A Square that returns whatever the test put in it. Filters orders the way Square's search does. */
public class FakeSquare implements SquareApi {

    SquareMerchant merchant;
    final List<SquareLocation> locations = new ArrayList<>();
    final List<SquareVariation> variations = new ArrayList<>();
    final List<SquareOrder> orders = new ArrayList<>();
    /** Units in stock, by Square location id and then variation id. */
    final Map<String, Map<String, BigDecimal>> stock = new HashMap<>();
    int expiryFieldChecks;
    /** Waste adjustments sent to Square: variation id, location id, quantity, idempotency key. */
    final List<String> wasted = new ArrayList<>();

    void reset(String squareMerchantId) {
        merchant = new SquareMerchant(squareMerchantId, "Zmarket23");
        locations.clear();
        variations.clear();
        orders.clear();
        stock.clear();
        expiryFieldChecks = 0;
        wasted.clear();
    }

    void stock(String squareLocationId, String variationId, int units) {
        stock.computeIfAbsent(squareLocationId, id -> new HashMap<>()).put(variationId, BigDecimal.valueOf(units));
    }

    /** Stock of an item sold by weight, like "12.75" lb. */
    void stock(String squareLocationId, String variationId, String amount) {
        stock.computeIfAbsent(squareLocationId, id -> new HashMap<>()).put(variationId, new BigDecimal(amount));
    }

    @Override
    public SquareMerchant merchant() {
        return merchant;
    }

    @Override
    public List<SquareLocation> locations() {
        return List.copyOf(locations);
    }

    @Override
    public List<SquareVariation> variations() {
        return List.copyOf(variations);
    }

    @Override
    public void ensureExpiryField() {
        expiryFieldChecks++;
    }

    @Override
    public Map<String, BigDecimal> inStock(Collection<String> variationIds, String squareLocationId) {
        Map<String, BigDecimal> atLocation = stock.getOrDefault(squareLocationId, Map.of());
        Map<String, BigDecimal> result = new HashMap<>();
        for (String id : variationIds) {
            if (atLocation.containsKey(id)) {
                result.put(id, atLocation.get(id));
            }
        }
        return result;
    }

    @Override
    public void recordWaste(String variationId, String squareLocationId, BigDecimal quantity, String idempotencyKey,
            Instant occurredAt) {
        wasted.add(variationId + "@" + squareLocationId + " x" + quantity.toPlainString() + " " + idempotencyKey);
        Map<String, BigDecimal> atLocation = stock.computeIfAbsent(squareLocationId, id -> new HashMap<>());
        atLocation.merge(variationId, quantity.negate(), BigDecimal::add);
    }

    @Override
    public List<SquareOrder> completedOrders(Collection<String> squareLocationIds, Instant closedFrom) {
        return orders.stream()
                .filter(order -> squareLocationIds.contains(order.locationId()))
                .filter(order -> !order.closedAt().isBefore(closedFrom))
                .sorted(Comparator.comparing(SquareOrder::closedAt))
                .toList();
    }

    /** Puts this fake in place of the real Square client for a Spring test. */
    @TestConfiguration
    public static class Config {
        @Bean
        @Primary
        FakeSquare fakeSquare() {
            return new FakeSquare();
        }
    }
}
