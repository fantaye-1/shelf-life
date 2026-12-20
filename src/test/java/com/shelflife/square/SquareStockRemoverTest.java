package com.shelflife.square;

import static org.assertj.core.api.Assertions.assertThat;

import com.shelflife.catalog.Item;
import com.shelflife.store.Location;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SquareStockRemoverTest {

    private final FakeSquare square = new FakeSquare();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-05T12:05:00Z"), ZoneOffset.UTC);
    private Item milk;
    private Location store;

    @BeforeEach
    void setUp() {
        square.reset("ML-1");
        UUID merchant = UUID.randomUUID();
        milk = new Item(merchant, "Whole milk");
        milk.linkSquare("V-milk");
        store = new Location(merchant, "Zmarket23", "America/New_York");
        store.linkSquare("L-1");
    }

    private SquareStockRemover remover(String token) {
        return new SquareStockRemover(square, new SquareProperties(token, "production", "2025-01-23"), clock);
    }

    @Test
    void removesTheExpiredUnitsAsWaste() {
        square.stock("L-1", "V-milk", 10);

        assertThat(remover("token").removeAsWaste(milk, store, new BigDecimal("4"), "k1")).isEqualByComparingTo("4");

        assertThat(square.wasted).containsExactly("V-milk@L-1 x4 k1");
        assertThat(square.inStock(java.util.List.of("V-milk"), "L-1").get("V-milk")).isEqualByComparingTo("6");
    }

    @Test
    void neverRemovesMoreThanSquareHas() {
        square.stock("L-1", "V-milk", 2);

        assertThat(remover("token").removeAsWaste(milk, store, new BigDecimal("4"), "k2")).isEqualByComparingTo("2");
        assertThat(square.wasted).containsExactly("V-milk@L-1 x2 k2");
    }

    @Test
    void removesWeightForAnItemSoldByWeight() {
        milk.sellBy("lb", 2);
        square.stock("L-1", "V-milk", "10.5");

        assertThat(remover("token").removeAsWaste(milk, store, new BigDecimal("1.25"), "k6"))
                .isEqualByComparingTo("1.25");

        assertThat(square.wasted).containsExactly("V-milk@L-1 x1.25 k6");
        assertThat(square.inStock(java.util.List.of("V-milk"), "L-1").get("V-milk")).isEqualByComparingTo("9.25");
    }

    @Test
    void neverRemovesMoreWeightThanSquareHasOrFinerThanItAllows() {
        milk.sellBy("lb", 2);
        square.stock("L-1", "V-milk", "0.759");

        assertThat(remover("token").removeAsWaste(milk, store, new BigDecimal("1.25"), "k7"))
                .isEqualByComparingTo("0.75");
        assertThat(square.wasted).containsExactly("V-milk@L-1 x0.75 k7");
    }

    @Test
    void oversoldStockIsLeftAlone() {
        square.stock("L-1", "V-milk", -3);

        assertThat(remover("token").removeAsWaste(milk, store, new BigDecimal("4"), "k8")).isZero();
        assertThat(square.wasted).isEmpty();
    }

    @Test
    void doesNothingWithoutSquareOrStock() {
        assertThat(remover("token").removeAsWaste(milk, store, new BigDecimal("4"), "k3")).isZero();
        square.stock("L-1", "V-milk", 5);
        assertThat(remover("").removeAsWaste(milk, store, new BigDecimal("4"), "k4")).isZero();
        assertThat(remover("token").removeAsWaste(new Item(UUID.randomUUID(), "Not in Square"), store, new BigDecimal("4"), "k5"))
                .isZero();
        assertThat(square.wasted).isEmpty();
    }
}
