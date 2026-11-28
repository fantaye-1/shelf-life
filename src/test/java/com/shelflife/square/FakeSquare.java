package com.shelflife.square;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** A Square that returns whatever the test put in it. Filters orders the way Square's search does. */
public class FakeSquare implements SquareApi {

    SquareMerchant merchant;
    final List<SquareLocation> locations = new ArrayList<>();
    final List<SquareVariation> variations = new ArrayList<>();
    final List<SquareOrder> orders = new ArrayList<>();

    void reset(String squareMerchantId) {
        merchant = new SquareMerchant(squareMerchantId, "Zmarket23");
        locations.clear();
        variations.clear();
        orders.clear();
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
