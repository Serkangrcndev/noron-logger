package io.noron.auth;

public record MfaChallengeResponse(
        boolean mfaRequired,
        boolean enrollmentRequired,
        String secret,
        String otpauthUri) {
}
