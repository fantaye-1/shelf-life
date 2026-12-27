package com.shelflife.square;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Seals and opens a store's Square tokens with AES-256-GCM before they are stored (M6 slice 2b).
 *
 * <p>A sealed token reads {@code v1:<key id>:<Base64url of nonce + ciphertext + tag>}. The key id is the
 * first 8 hex digits of the key's SHA-256, which names the key without giving it away, so tokens sealed
 * before a key change still open with the previous key. Each seal uses a fresh random 12-byte nonce. The
 * store's id is bound in as associated data: a sealed token copied onto another store's row does not open.
 * Anything changed, cut short or sealed with an unknown key is refused, never half-read.
 */
@Component
public class SquareTokenCipher {

    static final String VERSION = "v1";

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final SquareTokenKeys keys;
    private final SecureRandom random;

    @Autowired
    public SquareTokenCipher(SquareTokenKeys keys) {
        this(keys, new SecureRandom());
    }

    SquareTokenCipher(SquareTokenKeys keys, SecureRandom random) {
        this.keys = Objects.requireNonNull(keys, "keys");
        this.random = Objects.requireNonNull(random, "random");
    }

    public boolean isConfigured() {
        return keys.isConfigured();
    }

    /** Seals {@code token} for the store {@code merchantId}; throws if no key is set. */
    public String seal(UUID merchantId, String token) {
        Objects.requireNonNull(merchantId, "merchantId");
        if (token == null || token.isEmpty()) {
            throw new IllegalArgumentException("token must not be empty");
        }
        byte[] key = keys.currentKey();
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(associatedData(merchantId));
            byte[] sealed = cipher.doFinal(token.getBytes(StandardCharsets.UTF_8));
            byte[] out = ByteBuffer.allocate(nonce.length + sealed.length).put(nonce).put(sealed).array();
            return VERSION + ":" + keyId(key) + ":" + ENCODER.encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM is not available", e);
        }
    }

    /**
     * Opens a token sealed for the store {@code merchantId}.
     *
     * @throws SealedTokenException if it is not a sealed token, was changed, belongs to another store, or
     *                              was sealed with a key that is no longer set
     */
    public String open(UUID merchantId, String sealedToken) {
        Objects.requireNonNull(merchantId, "merchantId");
        if (sealedToken == null) {
            throw new SealedTokenException("No sealed token");
        }
        String[] parts = sealedToken.split(":", -1);
        if (parts.length != 3 || !parts[0].equals(VERSION)) {
            throw new SealedTokenException("Not a sealed Square token");
        }
        byte[] key = keysById().get(parts[1]);
        if (key == null) {
            throw new SealedTokenException(
                    "This Square token was sealed with a key that is no longer set (key id " + parts[1] + ")");
        }
        byte[] data;
        try {
            data = DECODER.decode(parts[2]);
        } catch (IllegalArgumentException e) {
            throw new SealedTokenException("Not a sealed Square token");
        }
        if (data.length < NONCE_BYTES + TAG_BITS / 8) {
            throw new SealedTokenException("Sealed Square token is cut short");
        }
        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(TAG_BITS, data, 0, NONCE_BYTES));
            cipher.updateAAD(associatedData(merchantId));
            byte[] plain = cipher.doFinal(data, NONCE_BYTES, data.length - NONCE_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (AEADBadTagException e) {
            throw new SealedTokenException("Sealed Square token was changed or belongs to another store");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM is not available", e);
        }
    }

    /** True when {@code sealedToken} was sealed with an older key and should be sealed again. */
    public boolean needsResealing(String sealedToken) {
        String[] parts = sealedToken == null ? new String[0] : sealedToken.split(":", -1);
        return parts.length != 3 || !parts[1].equals(keyId(keys.currentKey()));
    }

    private Map<String, byte[]> keysById() {
        Map<String, byte[]> byId = new LinkedHashMap<>();
        if (keys.isConfigured()) {
            byte[] current = keys.currentKey();
            byId.put(keyId(current), current);
        }
        for (byte[] key : keys.previousKeys()) {
            byId.putIfAbsent(keyId(key), key);
        }
        return byId;
    }

    static String keyId(byte[] key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key);
            return HexFormat.of().formatHex(digest, 0, 4);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static byte[] associatedData(UUID merchantId) {
        return ("shelflife:square-token:" + VERSION + ":" + merchantId).getBytes(StandardCharsets.UTF_8);
    }

    /** A sealed token that can't be opened. The message never contains the token. */
    public static class SealedTokenException extends RuntimeException {
        public SealedTokenException(String message) {
            super(message);
        }
    }
}
