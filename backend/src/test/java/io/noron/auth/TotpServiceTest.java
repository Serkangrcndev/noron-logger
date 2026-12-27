package io.noron.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class TotpServiceTest {

    private final TotpService service = new TotpService();

    @Test
    void generatesRfc6238CompatibleSixDigitCodes() {
        String secret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";
        Instant timestamp = Instant.ofEpochSecond(59);

        assertEquals("287082", service.codeAt(secret, timestamp));
        assertTrue(service.verify(secret, "287082", timestamp));
        assertFalse(service.verify(secret, "287083", timestamp));
    }

    @Test
    void acceptsOneAdjacentTimeStepForClockDrift() {
        String secret = service.generateSecret();
        Instant timestamp = Instant.ofEpochSecond(1_800);
        String previousStepCode = service.codeAt(secret, timestamp.minusSeconds(30));

        assertTrue(service.verify(secret, previousStepCode, timestamp));
        assertFalse(service.verify(secret, "not-a-code", timestamp));
    }

    @Test
    void createsAuthenticatorCompatibleSetupUri() {
        String uri = service.otpauthUri("first.last", "ABCDEFGHIJKLMNOP");

        assertEquals(
                "otpauth://totp/N%C3%B6ron%3Afirst.last?secret=ABCDEFGHIJKLMNOP&issuer=N%C3%B6ron&algorithm=SHA1&digits=6&period=30",
                uri);
    }
}
