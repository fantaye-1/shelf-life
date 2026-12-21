package com.shelflife.square;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class SquareSignatureTest {

    private static final SquareWebhookProperties PROPERTIES =
            new SquareWebhookProperties("test-key", "https://example.com/webhooks/square");
    private static final byte[] BODY = "{\"type\":\"catalog.version.updated\"}".getBytes(StandardCharsets.UTF_8);

    // printf '%s' 'https://example.com/webhooks/square{"type":"catalog.version.updated"}' \
    //   | openssl dgst -sha256 -hmac test-key -binary | base64
    private static final String SIGNATURE = "kgR7VOuc0+Pfq1Z4XAVHotTUGsSmkRjLSPFk51G5nvs=";

    @Test
    void acceptsASignatureMadeWithOpenssl() {
        assertThat(SquareSignature.isValid(SIGNATURE, PROPERTIES, BODY)).isTrue();
    }

    @Test
    void refusesAChangedBodyAddressOrKey() {
        assertThat(SquareSignature.isValid(SIGNATURE, PROPERTIES, "{}".getBytes(StandardCharsets.UTF_8))).isFalse();
        assertThat(SquareSignature.isValid(SIGNATURE,
                new SquareWebhookProperties("test-key", "https://example.com/other"), BODY)).isFalse();
        assertThat(SquareSignature.isValid(SIGNATURE,
                new SquareWebhookProperties("other-key", "https://example.com/webhooks/square"), BODY)).isFalse();
    }

    @Test
    void refusesAMissingSignatureOrSettings() {
        assertThat(SquareSignature.isValid(null, PROPERTIES, BODY)).isFalse();
        assertThat(SquareSignature.isValid("", PROPERTIES, BODY)).isFalse();
        assertThat(SquareSignature.isValid(SIGNATURE, new SquareWebhookProperties("", ""), BODY)).isFalse();
    }

    @Test
    void neverPrintsTheKey() {
        assertThat(PROPERTIES.toString()).doesNotContain("test-key");
    }
}
