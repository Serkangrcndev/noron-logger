package io.noron.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Base64;

import org.junit.jupiter.api.Test;

class WebhookSecretCipherTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);

    @Test
    void encryptsAndDecryptsSecretWithoutStoringPlaintext() {
        WebhookSecretCipher cipher = new WebhookSecretCipher(KEY);
        String encrypted = cipher.encrypt("https://hooks.slack.com/services/T/B/token");

        assertTrue(cipher.isConfigured());
        assertFalse(encrypted.contains("hooks.slack.com"));
        assertEquals("https://hooks.slack.com/services/T/B/token", cipher.decrypt(encrypted));
    }

    @Test
    void refusesToEncryptWithoutAConfiguredKey() {
        WebhookSecretCipher cipher = new WebhookSecretCipher("");

        assertFalse(cipher.isConfigured());
        assertThrows(IllegalStateException.class, () -> cipher.encrypt("secret"));
    }

    @Test
    void detectsTampering() {
        WebhookSecretCipher cipher = new WebhookSecretCipher(KEY);
        byte[] encrypted = Base64.getDecoder().decode(cipher.encrypt("secret"));
        encrypted[encrypted.length - 1] ^= 1;

        assertThrows(
                IllegalStateException.class,
                () -> cipher.decrypt(Base64.getEncoder().encodeToString(encrypted)));
    }
}
