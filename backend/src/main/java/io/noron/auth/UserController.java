package io.noron.auth;

import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserAccountService users;
    private final UserMfaService mfa;

    public UserController(UserAccountService users, UserMfaService mfa) {
        this.users = users;
        this.mfa = mfa;
    }

    @GetMapping
    public List<UserResponse> list() {
        return users.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse create(@Valid @RequestBody CreateUserRequest request, Authentication authentication) {
        return users.createUser(request, authentication.getName());
    }

    @PatchMapping("/{id}")
    public UserResponse updateAccess(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateUserAccessRequest request,
            Authentication authentication) {
        return users.updateAccess(id, request, authentication.getName());
    }

    @PostMapping("/{id}/mfa/reset")
    public UserResponse resetMfa(
            @PathVariable UUID id,
            Authentication authentication,
            HttpServletRequest request) {
        return mfa.resetTotp(id, authentication.getName(), request.getRemoteAddr());
    }
}
