package com.tomatolive.auth;

import com.tomatolive.auth.application.port.PasswordHasher;
import com.tomatolive.auth.application.port.TokenPort;
import com.tomatolive.auth.application.port.UserRepository;
import com.tomatolive.auth.application.service.AuthService;
import com.tomatolive.auth.domain.model.Role;
import com.tomatolive.auth.domain.model.User;
import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.common.domain.exception.DuplicateResourceException;
import com.tomatolive.common.domain.exception.UnauthorizedException;
import com.tomatolive.common.domain.model.EntityId;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthServiceTest {

    private final InMemoryUserRepository userRepository = new InMemoryUserRepository();
    private final PasswordHasher passwordHasher = new FakePasswordHasher();
    private final TokenPort tokenPort = new StubTokenPort();
    private final AuthService authService = new AuthService(userRepository, passwordHasher, tokenPort);

    @Test
    void registersNonPrivilegedRolesAndHashesPassword() {
        AuthService.AuthResult result = authService.register("Alice@Example.com", "StrongPass1!", Role.CUSTOMER);
        assertThat(result.user().getEmail()).isEqualTo("alice@example.com");
        assertThat(result.user().getRole()).isEqualTo(Role.CUSTOMER);
        assertThat(result.user().getPasswordHash()).startsWith("hashed:");
        assertThat(result.accessToken()).isNotBlank();
    }

    @Test
    void defaultsNullRoleToCustomer() {
        AuthService.AuthResult result = authService.register("bob@example.com", "StrongPass1!", null);
        assertThat(result.user().getRole()).isEqualTo(Role.CUSTOMER);
    }

    @Test
    void blocksAdminSelfRegistration() {
        assertThatThrownBy(() -> authService.register("hacker@example.com", "StrongPass1!", Role.ADMIN))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void blocksDuplicateEmailRegistration() {
        authService.register("dup@example.com", "StrongPass1!", Role.RIDER);
        assertThatThrownBy(() -> authService.register("DUP@example.com", "StrongPass1!", Role.CUSTOMER))
                .isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void loginRejectsWrongPasswordAndInactiveUser() {
        authService.register("carol@example.com", "StrongPass1!", Role.RESTAURANT);
        assertThatThrownBy(() -> authService.login("carol@example.com", "WrongPass!"))
                .isInstanceOf(UnauthorizedException.class);

        Instant now = Instant.now();
        userRepository.save(new User(EntityId.generate(), "inactive@example.com",
                passwordHasher.hash("StrongPass1!"), Role.CUSTOMER, false, now, now));
        assertThatThrownBy(() -> authService.login("inactive@example.com", "StrongPass1!"))
                .isInstanceOf(UnauthorizedException.class);
    }

    private static final class InMemoryUserRepository implements UserRepository {
        private final Map<String, User> byEmail = new HashMap<>();

        @Override
        public User save(User user) {
            byEmail.put(user.getEmail(), user);
            return user;
        }

        @Override
        public Optional<User> findById(EntityId id) {
            return byEmail.values().stream().filter(u -> u.getId().equals(id)).findFirst();
        }

        @Override
        public Optional<User> findByEmail(String email) {
            return Optional.ofNullable(byEmail.get(email));
        }

        @Override
        public boolean existsByEmail(String email) {
            return byEmail.containsKey(email);
        }
    }

    private static final class FakePasswordHasher implements PasswordHasher {
        @Override
        public String hash(String rawPassword) {
            return "hashed:" + rawPassword;
        }

        @Override
        public boolean matches(String rawPassword, String encodedHash) {
            return encodedHash.equals("hashed:" + rawPassword);
        }
    }

    private static final class StubTokenPort implements TokenPort {
        @Override
        public String generateAccessToken(User user) {
            return "token-for-" + user.getEmail();
        }

        @Override
        public com.tomatolive.auth.application.port.TokenClaims verifyAndExtract(String token) {
            throw new UnsupportedOperationException();
        }

        @Override
        public long getTokenTtlSeconds() {
            return 3600L;
        }
    }
}
