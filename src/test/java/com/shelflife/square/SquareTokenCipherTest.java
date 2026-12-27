package com.shelflife.square;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shelflife.square.SquareTokenCipher.SealedTokenException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SquareTokenCipherTest {

    // Bytes 0..31.
    private static final String KEY = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=";
    private static final String OTHER_KEY = Base64.getEncoder().encodeToString(filled(32, 9));
    private static final UUID STORE = UUID.fromString("0b6f3c1e-2d4a-4f5b-9c8d-7e6f5a4b3c2d");
    private static final UUID OTHER_STORE = UUID.fromString("1c7f4d2f-3e5b-4a6c-8d9e-8f7a6b5c4d3e");
    private static final String TOKEN = "EAAAexample-access-token";

    // Made outside Java with Python's cryptography library: AESGCM(bytes(range(32))).encrypt(
    //   bytes([7] * 12), b"EAAAexample-access-token", b"shelflife:square-token:v1:" + STORE),
    // key id sha256(key)[:8 hex], nonce + ciphertext + tag in Base64url without padding.
    private static final String SEALED_ELSEWHERE =
            "v1:630dcd29:BwcHBwcHBwcHBwcHSivnHQp3tpm28Xat4TKX_tIvoAfnnOR3T8fbKcij3LK8cLRh9wHsOQ";

    private final SquareTokenCipher cipher = new SquareTokenCipher(new SquareTokenKeys(KEY, ""));

    @Test
    void matchesATokenSealedByAnotherAesGcmLibrary() {
        SquareTokenCipher fixedNonce = new SquareTokenCipher(new SquareTokenKeys(KEY, ""), new FixedRandom(7));
        assertThat(fixedNonce.seal(STORE, TOKEN)).isEqualTo(SEALED_ELSEWHERE);
        assertThat(cipher.open(STORE, SEALED_ELSEWHERE)).isEqualTo(TOKEN);
    }

    @Test
    void sealsAndOpensWithoutShowingTheToken() {
        String sealed = cipher.seal(STORE, TOKEN);
        assertThat(sealed).startsWith("v1:630dcd29:").doesNotContain(TOKEN).doesNotContain(KEY);
        assertThat(cipher.open(STORE, sealed)).isEqualTo(TOKEN);
    }

    @Test
    void usesAFreshNonceEachTime() {
        assertThat(cipher.seal(STORE, TOKEN)).isNotEqualTo(cipher.seal(STORE, TOKEN));
    }

    @Test
    void aTokenCopiedToAnotherStoreDoesNotOpen() {
        String sealed = cipher.seal(STORE, TOKEN);
        assertThatThrownBy(() -> cipher.open(OTHER_STORE, sealed))
                .isInstanceOf(SealedTokenException.class)
                .hasMessageContaining("another store");
    }

    @Test
    void refusesAnyChangedByte() {
        String sealed = cipher.seal(STORE, TOKEN);
        String prefix = sealed.substring(0, sealed.lastIndexOf(':') + 1);
        byte[] data = Base64.getUrlDecoder().decode(sealed.substring(prefix.length()));
        for (int i = 0; i < data.length; i++) {
            byte[] changed = data.clone();
            changed[i] ^= 1;
            String tampered = prefix + Base64.getUrlEncoder().withoutPadding().encodeToString(changed);
            assertThatThrownBy(() -> cipher.open(STORE, tampered)).as("byte " + i)
                    .isInstanceOf(SealedTokenException.class);
        }
        String cutShort = prefix + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(Arrays.copyOf(data, data.length - 1));
        assertThatThrownBy(() -> cipher.open(STORE, cutShort)).isInstanceOf(SealedTokenException.class);
    }

    @Test
    void refusesThingsThatAreNotSealedTokens() {
        for (String bad : new String[] {TOKEN, "", "v1:630dcd29", "v2:630dcd29:AAAA", "v1:630dcd29:not*base64",
                "v1:630dcd29:AAAA", "v1:630dcd29:AAAA:extra"}) {
            assertThatThrownBy(() -> cipher.open(STORE, bad)).as(bad).isInstanceOf(SealedTokenException.class);
        }
        assertThatThrownBy(() -> cipher.open(STORE, null)).isInstanceOf(SealedTokenException.class);
    }

    @Test
    void tokensSealedWithThePreviousKeyStillOpenAfterAKeyChange() {
        String sealedWithOld = cipher.seal(STORE, TOKEN);
        SquareTokenCipher rotated = new SquareTokenCipher(new SquareTokenKeys(OTHER_KEY, KEY));

        assertThat(rotated.open(STORE, sealedWithOld)).isEqualTo(TOKEN);
        assertThat(rotated.needsResealing(sealedWithOld)).isTrue();

        String resealed = rotated.seal(STORE, TOKEN);
        assertThat(rotated.needsResealing(resealed)).isFalse();
        assertThat(resealed).doesNotStartWith("v1:630dcd29:");
    }

    @Test
    void aDroppedKeyIsNamedByItsIdOnly() {
        String sealedWithOld = cipher.seal(STORE, TOKEN);
        SquareTokenCipher newKeyOnly = new SquareTokenCipher(new SquareTokenKeys(OTHER_KEY, ""));
        assertThatThrownBy(() -> newKeyOnly.open(STORE, sealedWithOld))
                .isInstanceOf(SealedTokenException.class)
                .hasMessageContaining("630dcd29")
                .hasMessageNotContaining(KEY);
    }

    @Test
    void cannotSealWithoutAKey() {
        SquareTokenCipher off = new SquareTokenCipher(new SquareTokenKeys("", ""));
        assertThat(off.isConfigured()).isFalse();
        assertThatThrownBy(() -> off.seal(STORE, TOKEN))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SQUARE_TOKEN_KEY");
    }

    @Test
    void refusesAnEmptyToken() {
        assertThatThrownBy(() -> cipher.seal(STORE, "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cipher.seal(STORE, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void keysAreCheckedAtStartupWithoutRepeatingThem() {
        String shortKey = Base64.getEncoder().encodeToString(filled(16, 1));
        assertThatThrownBy(() -> new SquareTokenKeys(shortKey, ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("32 bytes")
                .hasMessageNotContaining(shortKey);
        assertThatThrownBy(() -> new SquareTokenKeys("not base64!", ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Base64")
                .hasMessageNotContaining("not base64!");
        assertThatThrownBy(() -> new SquareTokenKeys(KEY, OTHER_KEY + ",bad"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("previous");
        assertThatThrownBy(() -> new SquareTokenKeys("", KEY))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("current is blank");
        assertThat(new SquareTokenKeys(null, null).isConfigured()).isFalse();
        assertThat(new SquareTokenKeys(" " + KEY + " ", " " + OTHER_KEY + " , ").previousKeys()).hasSize(1);
    }

    @Test
    void neverPrintsTheKeys() {
        assertThat(new SquareTokenKeys(KEY, OTHER_KEY).toString()).doesNotContain(KEY).doesNotContain(OTHER_KEY);
    }

    private static byte[] filled(int length, int value) {
        byte[] bytes = new byte[length];
        Arrays.fill(bytes, (byte) value);
        return bytes;
    }

    /** Gives the same bytes every time, for the known-answer test only. */
    private static final class FixedRandom extends SecureRandom {
        private final int value;

        FixedRandom(int value) {
            this.value = value;
        }

        @Override
        public void nextBytes(byte[] bytes) {
            Arrays.fill(bytes, (byte) value);
        }
    }
}
