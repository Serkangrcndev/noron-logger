package io.noron.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import io.noron.security.SecurityEventSeverity;
import io.noron.security.SecurityEventService;
import io.noron.settings.WebhookSecretCipher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class UserMfaServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-27T07:00:00Z");
    private static final String ENCRYPTION_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    @Mock
    private UserAccountRepository users;

    @Mock
    private SecurityEventService securityEvents;

    private TotpService totp;
    private WebhookSecretCipher secretCipher;
    private UserMfaService service;
    private UserAccountEntity user;

    @BeforeEach
    void setUp() {
        totp = new TotpService();
        secretCipher = new WebhookSecretCipher(ENCRYPTION_KEY);
        service = new UserMfaService(
                users,
                secretCipher,
                totp,
                securityEvents,
                Clock.fixed(NOW, ZoneOffset.UTC));
        user = new UserAccountEntity(
                UUID.randomUUID(),
                "root.admin",
                "Root Admin",
                "password-hash",
                AuthRole.ADMIN,
                true,
                NOW);
    }

    @Test
    void enrollmentEncryptsTheSecretAndCreatesOneTimeHashedRecoveryCodes() {
        stubUsernameLookup();
        MfaChallengeResponse challenge = service.beginEnrollment("ROOT.ADMIN");
        String code = totp.codeAt(challenge.secret(), NOW);

        var recoveryCodes = service.enableTotp(
                "root.admin",
                challenge.secret(),
                code,
                "192.0.2.10");

        assertTrue(user.isTotpEnabled());
        assertNotEquals(challenge.secret(), user.getTotpSecretEncrypted());
        assertEquals(challenge.secret(), secretCipher.decrypt(user.getTotpSecretEncrypted()));
        assertEquals(10, recoveryCodes.size());
        assertEquals(10, recoveryCodes.stream().distinct().count());
        assertFalse(user.getTotpRecoveryCodeHashes().contains(recoveryCodes.get(0)));
        verify(securityEvents).record(
                "MFA_ENABLED",
                "root.admin hesabında zorunlu TOTP MFA etkinleştirildi.",
                SecurityEventSeverity.HIGH,
                "192.0.2.10");
    }

    @Test
    void recoveryCodesAreSingleUseAndStoredAsHashes() {
        stubUsernameLookup();
        MfaChallengeResponse challenge = service.beginEnrollment("root.admin");
        var recoveryCodes = service.enableTotp(
                "root.admin",
                challenge.secret(),
                totp.codeAt(challenge.secret(), NOW),
                "192.0.2.10");
        String recoveryCode = recoveryCodes.get(0);

        assertTrue(service.verifyLoginCode("root.admin", recoveryCode.toLowerCase(), "192.0.2.10"));
        assertFalse(service.verifyLoginCode("root.admin", recoveryCode, "192.0.2.10"));
        verify(securityEvents).record(
                "MFA_RECOVERY_CODE_USED",
                "root.admin hesabında tek kullanımlık MFA kurtarma kodu kullanıldı.",
                SecurityEventSeverity.HIGH,
                "192.0.2.10");
    }

    @Test
    void authenticatorCodeCanCompleteARegularLoginWithoutConsumingRecoveryCodes() {
        stubUsernameLookup();
        MfaChallengeResponse challenge = service.beginEnrollment("root.admin");
        service.enableTotp(
                "root.admin",
                challenge.secret(),
                totp.codeAt(challenge.secret(), NOW),
                "192.0.2.10");
        String recoveryHashes = user.getTotpRecoveryCodeHashes();

        assertTrue(service.verifyLoginCode(
                "root.admin",
                totp.codeAt(challenge.secret(), NOW),
                "192.0.2.10"));
        assertEquals(recoveryHashes, user.getTotpRecoveryCodeHashes());
    }

    @Test
    void enrollmentFailsClosedWithoutTheEncryptionKey() {
        UserMfaService unconfigured = new UserMfaService(
                users,
                new WebhookSecretCipher(""),
                totp,
                securityEvents,
                Clock.fixed(NOW, ZoneOffset.UTC));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> unconfigured.beginEnrollment("root.admin"));

        assertEquals(503, exception.getStatusCode().value());
    }

    @Test
    void invalidEnrollmentCodeDoesNotEnableMfa() {
        stubUsernameLookup();
        MfaChallengeResponse challenge = service.beginEnrollment("root.admin");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.enableTotp("root.admin", challenge.secret(), "invalid", "192.0.2.10"));

        assertEquals(400, exception.getStatusCode().value());
        assertFalse(user.isTotpEnabled());
    }

    @Test
    void administratorResetRemovesTheTotpSecretAndRecoveryCodes() {
        user.enableTotp(secretCipher.encrypt("ABCDEFGHIJKLMNOP"), "recovery-hash");
        when(users.findByIdForUpdate(user.getId())).thenReturn(Optional.of(user));

        UserResponse response = service.resetTotp(user.getId(), "second.admin", "192.0.2.10");

        assertFalse(user.isTotpEnabled());
        assertNull(user.getTotpSecretEncrypted());
        assertNull(user.getTotpRecoveryCodeHashes());
        assertFalse(response.mfaEnabled());
        verify(securityEvents).record(
                "MFA_RESET",
                "second.admin root.admin hesabının MFA kaydını sıfırladı; yeniden kurulum sonraki girişte zorunlu.",
                SecurityEventSeverity.HIGH,
                "192.0.2.10");
    }

    private void stubUsernameLookup() {
        when(users.findByUsernameForUpdate("root.admin")).thenReturn(Optional.of(user));
    }
}
