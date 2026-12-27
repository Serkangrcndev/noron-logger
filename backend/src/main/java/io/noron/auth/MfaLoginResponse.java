package io.noron.auth;

import java.util.List;

public record MfaLoginResponse(UserResponse user, List<String> recoveryCodes) {
}
