package com.shelflife.square;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Square webhook subscription settings. Both come from the subscription's page in the Square Developer
 * Console; until both are set the webhook address answers 404.
 *
 * @param signatureKey    the subscription's signature key; read from the environment only, never logged
 * @param notificationUrl the public address exactly as typed in Square, because Square signs it
 */
@ConfigurationProperties(prefix = "shelflife.square.webhook")
public record SquareWebhookProperties(String signatureKey, String notificationUrl) {

    public SquareWebhookProperties {
        signatureKey = signatureKey == null ? "" : signatureKey.trim();
        notificationUrl = notificationUrl == null ? "" : notificationUrl.trim();
    }

    public boolean isConfigured() {
        return !signatureKey.isEmpty() && !notificationUrl.isEmpty();
    }

    @Override
    public String toString() {
        // Never print the key.
        return "SquareWebhookProperties[notificationUrl=" + notificationUrl + ", configured=" + isConfigured() + "]";
    }
}
