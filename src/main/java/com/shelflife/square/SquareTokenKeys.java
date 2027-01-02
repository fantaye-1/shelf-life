package com.shelflife.square;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Keys that encrypt the Square tokens of stores that connect through OAuth (M6 slice 2b), so a copy of
 * the database or a backup alone never gives anyone a store's Square access.
 *
 * <p>Each key is 32 random bytes in Base64 ({@code openssl rand -base64 32}), read from the environment
 * only and never logged. To change the key, put the new one in {@code current} and the old one in
 * {@code previous}: tokens sealed with either still open, and new ones use the current key.
 *
 * @param current  the key new tokens are sealed with; blank means connecting stores is off
 * @param previous older keys, comma separated, kept only so tokens sealed with them still open
 */
@ConfigurationProperties(prefix = "shelflife.square.token-keys")
public record SquareTokenKeys(String current, String previous) {

    static final int KEY_BYTES = 32;

    public SquareTokenKeys {
        current = current == null ? "" : current.trim();
        previous = previous == null ? "" : previous.trim();
        // Checked at startup, so a mistyped key stops the app instead of failing on the first connect.
        if (!current.isEmpty()) {
            decode(current, "current");
        }
        for (String key : split(previous)) {
            decode(key, "previous");
        }
        if (current.isEmpty() && !previous.isEmpty()) {
            throw new IllegalArgumentException(
                    "shelflife.square.token-keys.previous is set but current is blank; set the current key too");
        }
    }

    public boolean isConfigured() {
        return !current.isEmpty();
    }

    byte[] currentKey() {
        if (!isConfigured()) {
            throw new IllegalStateException("No Square token key is set (SQUARE_TOKEN_KEY)");
        }
        return decode(current, "current");
    }

    List<byte[]> previousKeys() {
        List<byte[]> keys = new ArrayList<>();
        for (String key : split(previous)) {
            keys.add(decode(key, "previous"));
        }
        return keys;
    }

    private static List<String> split(String keys) {
        List<String> parts = new ArrayList<>();
        for (String part : keys.split(",")) {
            if (!part.isBlank()) {
                parts.add(part.trim());
            }
        }
        return parts;
    }

    private static byte[] decode(String key, String which) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(key);
        } catch (IllegalArgumentException e) {
            // The message never repeats the key itself.
            throw new IllegalArgumentException("The " + which + " Square token key is not valid Base64");
        }
        if (bytes.length != KEY_BYTES) {
            throw new IllegalArgumentException("The " + which + " Square token key must be " + KEY_BYTES
                    + " bytes (openssl rand -base64 32), not " + bytes.length);
        }
        return bytes;
    }

    @Override
    public String toString() {
        // Never print the keys.
        return "SquareTokenKeys[configured=" + isConfigured() + ", previousKeys=" + split(previous).size() + "]";
    }
}
