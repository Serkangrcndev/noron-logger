package io.noron.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import io.noron.security.SecurityEventSeverity;
import io.noron.security.SecurityEventService;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private static final String MFA_USERNAME = "noron:mfa:username";
    private static final String MFA_MODE = "noron:mfa:mode";
    private static final String MFA_ENROLLMENT_SECRET = "noron:mfa:enrollment-secret";
    private static final String MFA_EXPIRES_AT = "noron:mfa:expires-at";
    private static final String MFA_ATTEMPTS = "noron:mfa:attempts";
    private static final String MFA_MODE_ENROLL = "ENROLL";
    private static final String MFA_MODE_VERIFY = "VERIFY";
    private static final int MFA_MAX_ATTEMPTS = 5;

    private final UserAccountService users;
    private final UserMfaService mfa;
    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;
    private final SessionAuthenticationStrategy sessionAuthenticationStrategy;
    private final SecurityEventService securityEvents;
    private final Clock clock;
    private final SecurityContextLogoutHandler logoutHandler = new SecurityContextLogoutHandler();

    public AuthController(
            UserAccountService users,
            UserMfaService mfa,
            AuthenticationManager authenticationManager,
            SecurityContextRepository securityContextRepository,
            SessionAuthenticationStrategy sessionAuthenticationStrategy,
            SecurityEventService securityEvents,
            Clock clock) {
        this.users = users;
        this.mfa = mfa;
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
        this.sessionAuthenticationStrategy = sessionAuthenticationStrategy;
        this.securityEvents = securityEvents;
        this.clock = clock;
    }

    @GetMapping("/csrf")
    public CsrfResponse csrf(CsrfToken token) {
        return new CsrfResponse(token.getToken());
    }

    @GetMapping("/setup-status")
    public SetupStatusResponse setupStatus() {
        return new SetupStatusResponse(users.setupRequired());
    }

    @PostMapping("/setup")
    public ResponseEntity<UserResponse> setup(@Valid @RequestBody SetupAdminRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(users.createInitialAdmin(request));
    }

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(
            @Valid @RequestBody ChangePasswordRequest request,
            HttpServletRequest servletRequest,
            Authentication authentication) {
        users.changePassword(
                authentication.getName(),
                request.currentPassword(),
                request.newPassword(),
                servletRequest.getRemoteAddr());
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest servletRequest) {
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(
                            request.username().trim().toLowerCase(java.util.Locale.ROOT),
                            request.password()));
        } catch (AuthenticationException exception) {
            securityEvents.record(
                    "LOGIN_FAILED",
                    "Başarısız giriş denemesi: " + safeUsername(request.username()),
                    SecurityEventSeverity.MEDIUM,
                    servletRequest.getRemoteAddr());
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Kullanıcı adı veya parola hatalı.");
        }

        String username = authentication.getName();
        MfaChallengeResponse challenge;
        if (mfa.isTotpEnabled(username)) {
            challenge = new MfaChallengeResponse(true, false, null, null);
            prepareMfaSession(servletRequest, username, MFA_MODE_VERIFY, null);
        } else {
            challenge = mfa.beginEnrollment(username);
            prepareMfaSession(servletRequest, username, MFA_MODE_ENROLL, challenge.secret());
        }
        SecurityContextHolder.clearContext();
        return ResponseEntity.accepted().body(challenge);
    }

    @PostMapping("/mfa/totp/verify")
    public MfaLoginResponse verifyTotp(
            @Valid @RequestBody MfaVerificationRequest request,
            HttpServletRequest servletRequest,
            HttpServletResponse servletResponse) {
        HttpSession session = servletRequest.getSession(false);
        if (session == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MFA doğrulama oturumu sona erdi; yeniden giriş yapın.");
        }
        Object usernameValue = session.getAttribute(MFA_USERNAME);
        Object modeValue = session.getAttribute(MFA_MODE);
        Object expiresAtValue = session.getAttribute(MFA_EXPIRES_AT);
        if (!(usernameValue instanceof String username)
                || !(modeValue instanceof String mode)
                || !(expiresAtValue instanceof Instant expiresAt)
                || !clock.instant().isBefore(expiresAt)) {
            clearMfaSession(session);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MFA doğrulama oturumu sona erdi; yeniden giriş yapın.");
        }

        List<String> recoveryCodes = null;
        boolean valid;
        if (MFA_MODE_ENROLL.equals(mode)) {
            Object secretValue = session.getAttribute(MFA_ENROLLMENT_SECRET);
            if (!(secretValue instanceof String secret)) {
                clearMfaSession(session);
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MFA kurulumu yeniden başlatılmalıdır.");
            }
            valid = mfa.isValidEnrollmentCode(secret, request.code());
            if (valid) {
                recoveryCodes = mfa.enableTotp(username, secret, request.code(), servletRequest.getRemoteAddr());
            }
        } else if (MFA_MODE_VERIFY.equals(mode)) {
            valid = mfa.verifyLoginCode(username, request.code(), servletRequest.getRemoteAddr());
        } else {
            clearMfaSession(session);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MFA doğrulama oturumu geçersiz.");
        }

        if (!valid) {
            rejectMfaAttempt(session, username, servletRequest.getRemoteAddr());
        }
        UserResponse user = users.requireByUsername(username);
        if (!user.enabled() || !user.mfaEnabled()) {
            session.invalidate();
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Hesap devre dışı bırakıldı veya MFA yeniden kurulmalıdır.");
        }
        clearMfaSession(session);
        var principal = users.loadUserByUsername(username);
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                principal,
                null,
                principal.getAuthorities());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        sessionAuthenticationStrategy.onAuthentication(authentication, servletRequest, servletResponse);
        securityContextRepository.saveContext(context, servletRequest, servletResponse);
        HttpSession authenticatedSession = servletRequest.getSession(false);
        if (authenticatedSession != null) {
            authenticatedSession.setMaxInactiveInterval((int) Duration.ofHours(8).getSeconds());
        }
        securityEvents.record(
                "LOGIN_SUCCESS",
                username + " hesabıyla MFA doğrulaması üzerinden oturum açıldı.",
                SecurityEventSeverity.INFO,
                servletRequest.getRemoteAddr());
        return new MfaLoginResponse(user, recoveryCodes);
    }

    @GetMapping("/mfa/totp/status")
    public MfaStatusResponse mfaStatus(Authentication authentication) {
        return new MfaStatusResponse(mfa.isTotpEnabled(authentication.getName()), true);
    }

    @PostMapping("/mfa/totp/recovery-codes")
    public List<String> regenerateRecoveryCodes(
            @Valid @RequestBody MfaVerificationRequest request,
            HttpServletRequest servletRequest,
            Authentication authentication) {
        return mfa.regenerateRecoveryCodes(
                authentication.getName(),
                request.code(),
                servletRequest.getRemoteAddr());
    }

    private void prepareMfaSession(
            HttpServletRequest request,
            String username,
            String mode,
            String enrollmentSecret) {
        HttpSession existing = request.getSession(false);
        if (existing != null) {
            existing.invalidate();
        }
        HttpSession session = request.getSession(true);
        session.setMaxInactiveInterval((int) Duration.ofMinutes(5).getSeconds());
        session.setAttribute(MFA_USERNAME, username);
        session.setAttribute(MFA_MODE, mode);
        session.setAttribute(MFA_EXPIRES_AT, clock.instant().plus(Duration.ofMinutes(5)));
        session.setAttribute(MFA_ATTEMPTS, 0);
        if (enrollmentSecret != null) {
            session.setAttribute(MFA_ENROLLMENT_SECRET, enrollmentSecret);
        }
    }

    private void rejectMfaAttempt(HttpSession session, String username, String sourceIp) {
        int attempts = (int) session.getAttribute(MFA_ATTEMPTS) + 1;
        securityEvents.record(
                "MFA_VERIFICATION_FAILED",
                username + " hesabında başarısız MFA doğrulama denemesi.",
                SecurityEventSeverity.MEDIUM,
                sourceIp);
        if (attempts >= MFA_MAX_ATTEMPTS) {
            session.invalidate();
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Çok fazla hatalı kod girildi; yeniden giriş yapın.");
        }
        session.setAttribute(MFA_ATTEMPTS, attempts);
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MFA kodu geçersiz.");
    }

    private static void clearMfaSession(HttpSession session) {
        session.removeAttribute(MFA_USERNAME);
        session.removeAttribute(MFA_MODE);
        session.removeAttribute(MFA_ENROLLMENT_SECRET);
        session.removeAttribute(MFA_EXPIRES_AT);
        session.removeAttribute(MFA_ATTEMPTS);
    }

    @GetMapping("/me")
    public UserResponse currentUser(Authentication authentication) {
        return users.requireByUsername(authentication.getName());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication) {
        securityEvents.record(
                "LOGOUT",
                authentication.getName() + " hesabından çıkış yapıldı.",
                SecurityEventSeverity.INFO,
                request.getRemoteAddr());
        logoutHandler.logout(request, response, authentication);
        return ResponseEntity.noContent().build();
    }

    private static String safeUsername(String username) {
        String normalized = username == null ? "" : username.trim();
        return normalized.length() > 64 ? normalized.substring(0, 64) : normalized;
    }
}
