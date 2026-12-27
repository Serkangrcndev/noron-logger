package io.noron.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import io.noron.security.SecurityEventSeverity;
import io.noron.security.SecurityEventService;
import io.noron.settings.WebhookSecretCipher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class UserMfaService {

    private static final String RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int RECOVERY_CODE_COUNT = 10;
    private static final int RECOVERY_CODE_LENGTH = 12;

    private final UserAccountRepository users;
    private final WebhookSecretCipher secretCipher;
    private final TotpService totp;
    private final SecurityEventService securityEvents;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    public UserMfaService(
            UserAccountRepository users,
            WebhookSecretCipher secretCipher,
            TotpService totp,
            SecurityEventService securityEvents,
            Clock clock) {
        this.users = users;
        this.secretCipher = secretCipher;
        this.totp = totp;
        this.securityEvents = securityEvents;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public boolean isTotpEnabled(String username) {
        return requireUser(username).isTotpEnabled();
    }

    @Transactional
    public MfaChallengeResponse beginEnrollment(String username) {
        requireEncryptionKey();
        UserAccountEntity user = requireUserForUpdate(username);
        if (user.isTotpEnabled()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Hesapta MFA zaten etkin.");
        }
        String secret = totp.generateSecret();
        return new MfaChallengeResponse(true, true, secret, totp.otpauthUri(user.getUsername(), secret));
    }

    public boolean isValidEnrollmentCode(String secret, String code) {
        return totp.verify(secret, normalizeCode(code), clock.instant());
    }

    @Transactional
    public List<String> enableTotp(String username, String secret, String code, String sourceIp) {
        requireEncryptionKey();
        UserAccountEntity user = requireUserForUpdate(username);
        if (user.isTotpEnabled()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Hesapta MFA zaten etkin.");
        }
        if (!totp.verify(secret, normalizeCode(code), clock.instant())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Doğrulama kodu geçersiz veya süresi doldu.");
        }
        List<String> recoveryCodes = generateRecoveryCodes();
        user.enableTotp(secretCipher.encrypt(secret), hashRecoveryCodes(recoveryCodes));
        securityEvents.record(
                "MFA_ENABLED",
                user.getUsername() + " hesabında zorunlu TOTP MFA etkinleştirildi.",
                SecurityEventSeverity.HIGH,
                sourceIp);
        return recoveryCodes;
    }

    @Transactional
    public boolean verifyLoginCode(String username, String submittedCode, String sourceIp) {
        UserAccountEntity user = requireUserForUpdate(username);
        if (!user.isTotpEnabled()) {
            return false;
        }
        String code = normalizeCode(submittedCode);
        if (totp.verify(secretCipher.decrypt(user.getTotpSecretEncrypted()), code, clock.instant())) {
            return true;
        }
        return consumeRecoveryCode(user, code, sourceIp);
    }

    @Transactional
    public List<String> regenerateRecoveryCodes(String username, String submittedCode, String sourceIp) {
        UserAccountEntity user = requireUserForUpdate(username);
        if (!user.isTotpEnabled()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Önce TOTP MFA kaydı tamamlanmalıdır.");
        }
        String code = normalizeCode(submittedCode);
        boolean validTotp = totp.verify(secretCipher.decrypt(user.getTotpSecretEncrypted()), code, clock.instant());
        if (!validTotp && !consumeRecoveryCode(user, code, sourceIp)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Doğrulama veya kurtarma kodu geçersiz.");
        }
        List<String> recoveryCodes = generateRecoveryCodes();
        user.updateTotpRecoveryCodeHashes(hashRecoveryCodes(recoveryCodes));
        securityEvents.record(
                "MFA_RECOVERY_CODES_REGENERATED",
                user.getUsername() + " hesabının MFA kurtarma kodları yenilendi.",
                SecurityEventSeverity.HIGH,
                sourceIp);
        return recoveryCodes;
    }

    @Transactional
    public UserResponse resetTotp(UUID userId, String actorUsername, String sourceIp) {
        UserAccountEntity user = users.findByIdForUpdate(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Kullanıcı bulunamadı."));
        if (!user.isTotpEnabled()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Bu hesapta etkin MFA kaydı yok.");
        }
        user.resetTotp();
        securityEvents.record(
                "MFA_RESET",
                actorUsername + " " + user.getUsername() + " hesabının MFA kaydını sıfırladı; yeniden kurulum sonraki girişte zorunlu.",
                SecurityEventSeverity.HIGH,
                sourceIp);
        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                user.getRole(),
                user.isEnabled(),
                false,
                user.getCreatedAt());
    }

    private boolean consumeRecoveryCode(UserAccountEntity user, String code, String sourceIp) {
        String hashes = user.getTotpRecoveryCodeHashes();
        if (hashes == null || hashes.isBlank()) {
            return false;
        }
        String candidateHash = hashRecoveryCode(code);
        List<String> remaining = new ArrayList<>();
        boolean matched = false;
        for (String savedHash : hashes.split("\\R")) {
            if (!matched && MessageDigest.isEqual(
                    savedHash.getBytes(StandardCharsets.US_ASCII),
                    candidateHash.getBytes(StandardCharsets.US_ASCII))) {
                matched = true;
            } else {
                remaining.add(savedHash);
            }
        }
        if (matched) {
            user.updateTotpRecoveryCodeHashes(String.join("\n", remaining));
            securityEvents.record(
                    "MFA_RECOVERY_CODE_USED",
                    user.getUsername() + " hesabında tek kullanımlık MFA kurtarma kodu kullanıldı.",
                    SecurityEventSeverity.HIGH,
                    sourceIp);
        }
        return matched;
    }

    private List<String> generateRecoveryCodes() {
        List<String> codes = new ArrayList<>(RECOVERY_CODE_COUNT);
        for (int i = 0; i < RECOVERY_CODE_COUNT; i++) {
            StringBuilder code = new StringBuilder(RECOVERY_CODE_LENGTH + 2);
            for (int j = 0; j < RECOVERY_CODE_LENGTH; j++) {
                if (j > 0 && j % 4 == 0) {
                    code.append('-');
                }
                code.append(RECOVERY_ALPHABET.charAt(secureRandom.nextInt(RECOVERY_ALPHABET.length())));
            }
            codes.add(code.toString());
        }
        return List.copyOf(codes);
    }

    private static String hashRecoveryCodes(List<String> codes) {
        return codes.stream()
                .map(UserMfaService::hashRecoveryCode)
                .reduce((first, second) -> first + "\n" + second)
                .orElse("");
    }

    private static String hashRecoveryCode(String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(normalizeCode(code).getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Kurtarma kodu özeti oluşturulamadı.", exception);
        }
    }

    private static String normalizeCode(String code) {
        return code == null ? "" : code.replace("-", "").trim().toUpperCase(Locale.ROOT);
    }

    private void requireEncryptionKey() {
        if (!secretCipher.isConfigured()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "TOTP gizli anahtarını saklamak için NORON_WEBHOOK_ENCRYPTION_KEY tanımlanmalıdır.");
        }
    }

    private UserAccountEntity requireUser(String username) {
        return users.findByUsername(username.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Oturum geçersiz."));
    }

    private UserAccountEntity requireUserForUpdate(String username) {
        return users.findByUsernameForUpdate(username.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Oturum geçersiz."));
    }
}
