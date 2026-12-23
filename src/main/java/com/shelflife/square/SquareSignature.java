package com.shelflife.square;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Checks that a webhook really came from Square: its signature header is the Base64 HMAC-SHA256 of the
 * notification address followed by the raw body, keyed with the subscription's signature key.
 */
final class SquareSignature {

    static final String HEADER = "x-square-hmacsha256-signature";

    private static final String ALGORITHM = "HmacSHA256";

    private SquareSignature() {
    }

    static boolean isValid(String signature, SquareWebhookProperties properties, byte[] body) {
        if (signature == null || !properties.isConfigured()) {
            return false;
        }
        // Compared in constant time, so response times don't help anyone guess a signature.
        return MessageDigest.isEqual(sign(properties, body).getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8));
    }

    static String sign(SquareWebhookProperties properties, byte[] body) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(properties.signatureKey().getBytes(StandardCharsets.UTF_8), ALGORITHM));
            mac.update(properties.notificationUrl().getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(mac.doFinal(body));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available", e);
        }
    }
}
