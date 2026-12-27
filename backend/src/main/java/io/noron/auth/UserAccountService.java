package io.noron.auth;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import io.noron.security.SecurityEventSeverity;
import io.noron.security.SecurityEventService;

@Service
public class UserAccountService implements UserDetailsService {

    private final UserAccountRepository users;
    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final SecurityEventService securityEvents;

    public UserAccountService(
            UserAccountRepository users,
            JdbcTemplate jdbcTemplate,
            PasswordEncoder passwordEncoder,
            Clock clock,
            SecurityEventService securityEvents) {
        this.users = users;
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.securityEvents = securityEvents;
    }

    @Transactional(readOnly = true)
    public boolean setupRequired() {
        return !Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "select setup_completed from auth_setup_state where singleton_id = 1",
                Boolean.class));
    }

    @Transactional
    public UserResponse createInitialAdmin(SetupAdminRequest request) {
        Boolean completed = jdbcTemplate.queryForObject(
                "select setup_completed from auth_setup_state where singleton_id = 1 for update",
                Boolean.class);
        if (Boolean.TRUE.equals(completed)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "İlk yönetici kurulumu zaten tamamlandı.");
        }
        UserAccountEntity admin = newUser(
                request.username(), request.displayName(), request.password(), AuthRole.ADMIN);
        try {
            users.saveAndFlush(admin);
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Bu kullanıcı adı zaten kullanımda.", exception);
        }
        jdbcTemplate.update("update auth_setup_state set setup_completed = true where singleton_id = 1");
        securityEvents.record(
                "INITIAL_ADMIN_CREATED",
                "İlk yönetici hesabı oluşturuldu: " + admin.getUsername(),
                SecurityEventSeverity.HIGH);
        return toResponse(admin);
    }

    @Transactional(readOnly = true)
    public List<UserResponse> list() {
        return users.findAllByOrderByCreatedAtAsc().stream().map(UserAccountService::toResponse).toList();
    }

    @Transactional
    public UserResponse createUser(CreateUserRequest request, String actorUsername) {
        UserAccountEntity user = newUser(
                request.username(), request.displayName(), request.password(), request.role());
        try {
            UserAccountEntity savedUser = users.saveAndFlush(user);
            securityEvents.record(
                    "USER_CREATED",
                    actorUsername + " hesabı yeni kullanıcı oluşturdu: " + savedUser.getUsername(),
                    SecurityEventSeverity.INFO);
            return toResponse(savedUser);
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Bu kullanıcı adı zaten kullanımda.", exception);
        }
    }

    @Transactional
    public UserResponse updateAccess(UUID id, UpdateUserAccessRequest request, String actorUsername) {
        jdbcTemplate.queryForObject(
                "select setup_completed from auth_setup_state where singleton_id = 1 for update",
                Boolean.class);
        UserAccountEntity user = users.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Kullanıcı bulunamadı."));
        if (user.getUsername().equals(actorUsername)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Kendi hesabınızın erişimini değiştiremezsiniz.");
        }
        boolean removesAdmin = user.getRole() == AuthRole.ADMIN
                && user.isEnabled()
                && (request.role() != AuthRole.ADMIN || !request.enabled());
        if (removesAdmin && users.countByRoleAndEnabledTrue(AuthRole.ADMIN) <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "En az bir etkin yönetici hesabı kalmalıdır.");
        }
        user.updateAccess(request.role(), request.enabled());
        securityEvents.record(
                "USER_ACCESS_UPDATED",
                actorUsername + " hesabı " + user.getUsername() + " kullanıcısının rolünü veya erişimini değiştirdi.",
                SecurityEventSeverity.HIGH);
        return toResponse(user);
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        return users.findByUsername(normalizeUsername(username))
                .map(user -> User.withUsername(user.getUsername())
                        .password(user.getPasswordHash())
                        .roles(user.getRole().name())
                        .disabled(!user.isEnabled())
                        .build())
                .orElseThrow(() -> new UsernameNotFoundException("Kullanıcı bulunamadı."));
    }

    @Transactional(readOnly = true)
    public UserResponse requireByUsername(String username) {
        return users.findByUsername(normalizeUsername(username))
                .map(UserAccountService::toResponse)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Oturum geçersiz."));
    }

    @Transactional
    public void changePassword(
            String username,
            String currentPassword,
            String newPassword,
            String sourceIp) {
        if (newPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Parola UTF-8 olarak en fazla 72 bayt olabilir.");
        }
        UserAccountEntity user = users.findByUsername(normalizeUsername(username))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Oturum geçersiz."));
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mevcut parola hatalı.");
        }
        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Yeni parola mevcut paroladan farklı olmalıdır.");
        }

        user.updatePasswordHash(passwordEncoder.encode(newPassword));
        securityEvents.record(
                "PASSWORD_CHANGED",
                user.getUsername() + " hesabının parolası değiştirildi.",
                SecurityEventSeverity.HIGH,
                sourceIp);
    }

    private UserAccountEntity newUser(String username, String displayName, String password, AuthRole role) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Parola UTF-8 olarak en fazla 72 bayt olabilir.");
        }
        if (displayName.isBlank()) {
            throw new IllegalArgumentException("Görünen ad boş olamaz.");
        }
        return new UserAccountEntity(
                UUID.randomUUID(),
                normalizeUsername(username),
                displayName.trim(),
                passwordEncoder.encode(password),
                role,
                true,
                clock.instant());
    }

    private static String normalizeUsername(String username) {
        return username.trim().toLowerCase(Locale.ROOT);
    }

    private static UserResponse toResponse(UserAccountEntity user) {
        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                user.getRole(),
                user.isEnabled(),
                user.isTotpEnabled(),
                user.getCreatedAt());
    }
}
