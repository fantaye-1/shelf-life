package com.shelflife.square;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Single-store Square link: the store owner's own access token from the Square Developer Console.
 * It is read from the environment only and is never stored in the database or written to the log.
 *
 * @param accessToken Square access token; blank means Square sync is off
 * @param environment {@code sandbox} (test data, the default) or {@code production} (the real store)
 * @param apiVersion  the Square-Version header sent with every call
 */
@ConfigurationProperties(prefix = "shelflife.square")
public record SquareProperties(String accessToken, String environment, String apiVersion) {

    static final String SANDBOX_URL = "https://connect.squareupsandbox.com";
    static final String PRODUCTION_URL = "https://connect.squareup.com";

    public SquareProperties {
        accessToken = accessToken == null ? "" : accessToken.trim();
        environment = environment == null || environment.isBlank() ? "sandbox" : environment.trim().toLowerCase();
        apiVersion = apiVersion == null || apiVersion.isBlank() ? "2025-01-23" : apiVersion.trim();
        if (!environment.equals("sandbox") && !environment.equals("production")) {
            throw new IllegalArgumentException(
                    "shelflife.square.environment must be sandbox or production, not " + environment);
        }
    }

    public boolean isConfigured() {
        return !accessToken.isEmpty();
    }

    public String baseUrl() {
        return environment.equals("production") ? PRODUCTION_URL : SANDBOX_URL;
    }

    @Override
    public String toString() {
        // Never print the token.
        return "SquareProperties[environment=" + environment + ", apiVersion=" + apiVersion
                + ", configured=" + isConfigured() + "]";
    }
}
