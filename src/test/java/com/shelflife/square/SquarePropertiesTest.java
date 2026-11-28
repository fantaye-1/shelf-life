package com.shelflife.square;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class SquarePropertiesTest {

    @Test
    void defaultsToSandboxAndIsOffWithoutAToken() {
        SquareProperties properties = new SquareProperties(null, null, null);
        assertThat(properties.isConfigured()).isFalse();
        assertThat(properties.environment()).isEqualTo("sandbox");
        assertThat(properties.baseUrl()).isEqualTo("https://connect.squareupsandbox.com");
        assertThat(properties.apiVersion()).isNotBlank();
    }

    @Test
    void productionUsesSquaresLiveAddress() {
        SquareProperties properties = new SquareProperties(" tok ", "Production", null);
        assertThat(properties.isConfigured()).isTrue();
        assertThat(properties.accessToken()).isEqualTo("tok");
        assertThat(properties.baseUrl()).isEqualTo("https://connect.squareup.com");
    }

    @Test
    void rejectsAnUnknownEnvironment() {
        assertThatThrownBy(() -> new SquareProperties("tok", "staging", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sandbox or production");
    }

    @Test
    void neverPrintsTheToken() {
        assertThat(new SquareProperties("secret-token", "sandbox", null).toString()).doesNotContain("secret-token");
    }
}
