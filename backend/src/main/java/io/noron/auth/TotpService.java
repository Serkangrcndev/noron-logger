package io.noron.auth;

import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Service;

@Service
public class TotpService {

    private static final String BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final long TIME_STEP_SECONDS = 30;
    private static final int CODE_DIGITS = 6;
    private static final int WINDOW_STEPS = 1;
    private final SecureRandom secureRandom = new SecureRandom();

    public String generateSecret() {
        byte[] secret = new byte[20];
        secureRandom.nextBytes(secret);
        return encodeBase32(secret);
    }

    public boolean verify(String secret, String submittedCode, Instant now) {
        if (submittedCode == null || !submittedCode.matches("\\d{6}")) {
            return false;
        }
        long currentStep = now.getEpochSecond() / TIME_STEP_SECONDS;
        for (long offset = -WINDOW_STEPS; offset <= WINDOW_STEPS; offset++) {
            String expected = codeForStep(secret, currentStep + offset);
            if (MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.US_ASCII),
                    submittedCode.getBytes(StandardCharsets.US_ASCII))) {
                return true;
            }
        }
        return false;
    }

    String codeAt(String secret, Instant time) {
        return codeForStep(secret, time.getEpochSecond() / TIME_STEP_SECONDS);
    }

    String otpauthUri(String username, String secret) {
        String label = URLEncoder.encode("Nöron:" + username, StandardCharsets.UTF_8);
        String issuer = URLEncoder.encode("Nöron", StandardCharsets.UTF_8);
        return "otpauth://totp/" + label
                + "?secret=" + secret
                + "&issuer=" + issuer + "&algorithm=SHA1&digits=" + CODE_DIGITS
                + "&period=" + TIME_STEP_SECONDS;
    }

    private String codeForStep(String secret, long step) {
        try {
            Mac hmac = Mac.getInstance("HmacSHA1");
            hmac.init(new SecretKeySpec(decodeBase32(secret), "HmacSHA1"));
            byte[] hash = hmac.doFinal(ByteBuffer.allocate(Long.BYTES).putLong(step).array());
            int offset = hash[hash.length - 1] & 0x0f;
            int binary = ((hash[offset] & 0x7f) << 24)
                    | ((hash[offset + 1] & 0xff) << 16)
                    | ((hash[offset + 2] & 0xff) << 8)
                    | (hash[offset + 3] & 0xff);
            int code = binary % 1_000_000;
            return String.format(Locale.ROOT, "%06d", code);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("TOTP doğrulaması başlatılamadı.", exception);
        }
    }

    private static String encodeBase32(byte[] bytes) {
        StringBuilder encoded = new StringBuilder((bytes.length * 8 + 4) / 5);
        int buffer = 0;
        int bitsInBuffer = 0;
        for (byte value : bytes) {
            buffer = (buffer << 8) | (value & 0xff);
            bitsInBuffer += 8;
            while (bitsInBuffer >= 5) {
                encoded.append(BASE32_ALPHABET.charAt((buffer >> (bitsInBuffer - 5)) & 0x1f));
                bitsInBuffer -= 5;
            }
        }
        if (bitsInBuffer > 0) {
            encoded.append(BASE32_ALPHABET.charAt((buffer << (5 - bitsInBuffer)) & 0x1f));
        }
        return encoded.toString();
    }

    private static byte[] decodeBase32(String encoded) {
        String normalized = encoded.toUpperCase(Locale.ROOT).replace("=", "");
        byte[] decoded = new byte[normalized.length() * 5 / 8];
        int buffer = 0;
        int bitsInBuffer = 0;
        int index = 0;
        for (int i = 0; i < normalized.length(); i++) {
            int value = BASE32_ALPHABET.indexOf(normalized.charAt(i));
            if (value < 0) {
                throw new IllegalArgumentException("TOTP anahtarı geçersiz Base32 değeridir.");
            }
            buffer = (buffer << 5) | value;
            bitsInBuffer += 5;
            if (bitsInBuffer >= 8) {
                decoded[index++] = (byte) ((buffer >> (bitsInBuffer - 8)) & 0xff);
                bitsInBuffer -= 8;
            }
        }
        if (index == 0) {
            throw new IllegalArgumentException("TOTP anahtarı boş olamaz.");
        }
        return decoded;
    }
}
