package io.noron.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import io.noron.security.SecurityEventSeverity;
import io.noron.security.SecurityEventService;

@ExtendWith(MockitoExtension.class)
class UserAccountServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-27T07:00:00Z");

    @Mock
    private UserAccountRepository users;

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Mock
    private SecurityEventService securityEvents;

    private BCryptPasswordEncoder passwordEncoder;
    private UserAccountService service;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder(4);
        service = new UserAccountService(
                users,
                jdbcTemplate,
                passwordEncoder,
                Clock.fixed(NOW, ZoneOffset.UTC),
                securityEvents);
    }

    @Test
    void initialSetupCreatesOnlyOneNormalizedAdminAndStoresAHash() {
        when(jdbcTemplate.queryForObject(
                "select setup_completed from auth_setup_state where singleton_id = 1 for update",
                Boolean.class)).thenReturn(false);
        when(users.saveAndFlush(any(UserAccountEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        UserResponse response = service.createInitialAdmin(
                new SetupAdminRequest("Root.Admin", " Root Admin ", "very-secure-password"));

        ArgumentCaptor<UserAccountEntity> saved = ArgumentCaptor.forClass(UserAccountEntity.class);
        verify(users).saveAndFlush(saved.capture());
        assertEquals("root.admin", response.username());
        assertEquals(AuthRole.ADMIN, response.role());
        assertEquals("root.admin", saved.getValue().getUsername());
        assertEquals("Root Admin", saved.getValue().getDisplayName());
        assertEquals(NOW, saved.getValue().getCreatedAt());
        assertNotEquals("very-secure-password", saved.getValue().getPasswordHash());
        assertTrue(passwordEncoder.matches("very-secure-password", saved.getValue().getPasswordHash()));
        verify(jdbcTemplate).update("update auth_setup_state set setup_completed = true where singleton_id = 1");
    }

    @Test
    void setupCannotCreateAnotherInitialAdminAfterCompletion() {
        when(jdbcTemplate.queryForObject(
                "select setup_completed from auth_setup_state where singleton_id = 1 for update",
                Boolean.class)).thenReturn(true);

        assertThrows(ResponseStatusException.class, () -> service.createInitialAdmin(
                new SetupAdminRequest("second.admin", "Second Admin", "very-secure-password")));

        verify(users, never()).saveAndFlush(any(UserAccountEntity.class));
        verify(jdbcTemplate, never()).update(any(String.class));
    }

    @Test
    void cannotDisableTheLastActiveAdministrator() {
        UUID userId = UUID.randomUUID();
        UserAccountEntity admin = new UserAccountEntity(
                userId,
                "second.admin",
                "Second Admin",
                "hash",
                AuthRole.ADMIN,
                true,
                NOW);
        when(users.findById(userId)).thenReturn(Optional.of(admin));
        when(users.countByRoleAndEnabledTrue(AuthRole.ADMIN)).thenReturn(1L);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.updateAccess(
                        userId,
                        new UpdateUserAccessRequest(AuthRole.VIEWER, false),
                        "root.admin"));

        assertEquals(409, exception.getStatusCode().value());
        assertEquals(AuthRole.ADMIN, admin.getRole());
        assertTrue(admin.isEnabled());
    }

    @Test
    void cannotChangeTheCurrentUsersOwnRoleOrEnabledState() {
        UUID userId = UUID.randomUUID();
        UserAccountEntity admin = new UserAccountEntity(
                userId,
                "root.admin",
                "Root Admin",
                "hash",
                AuthRole.ADMIN,
                true,
                NOW);
        when(users.findById(userId)).thenReturn(Optional.of(admin));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.updateAccess(
                        userId,
                        new UpdateUserAccessRequest(AuthRole.VIEWER, false),
                        "root.admin"));

        assertEquals(400, exception.getStatusCode().value());
        assertEquals(AuthRole.ADMIN, admin.getRole());
        assertTrue(admin.isEnabled());
    }

    @Test
    void passwordChangeRequiresTheCurrentPasswordAndStoresOnlyTheNewHash() {
        UserAccountEntity user = new UserAccountEntity(
                UUID.randomUUID(),
                "root.admin",
                "Root Admin",
                passwordEncoder.encode("old-secure-password"),
                AuthRole.ADMIN,
                true,
                NOW);
        when(users.findByUsername("root.admin")).thenReturn(Optional.of(user));

        service.changePassword(
                "ROOT.ADMIN",
                "old-secure-password",
                "new-secure-password",
                "192.0.2.10");

        assertTrue(passwordEncoder.matches("new-secure-password", user.getPasswordHash()));
        assertTrue(!passwordEncoder.matches("old-secure-password", user.getPasswordHash()));
        verify(securityEvents).record(
                "PASSWORD_CHANGED",
                "root.admin hesabının parolası değiştirildi.",
                SecurityEventSeverity.HIGH,
                "192.0.2.10");
    }

    @Test
    void passwordChangeRejectsAnIncorrectCurrentPasswordWithoutChangingTheHash() {
        String oldHash = passwordEncoder.encode("old-secure-password");
        UserAccountEntity user = new UserAccountEntity(
                UUID.randomUUID(),
                "root.admin",
                "Root Admin",
                oldHash,
                AuthRole.ADMIN,
                true,
                NOW);
        when(users.findByUsername("root.admin")).thenReturn(Optional.of(user));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.changePassword(
                        "root.admin",
                        "incorrect-password",
                        "new-secure-password",
                        "192.0.2.10"));

        assertEquals(400, exception.getStatusCode().value());
        assertEquals(oldHash, user.getPasswordHash());
        verify(securityEvents, never()).record(
                any(String.class),
                any(String.class),
                any(SecurityEventSeverity.class),
                any(String.class));
    }
}
