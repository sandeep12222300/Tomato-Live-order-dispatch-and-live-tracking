package com.tomatolive.auth.application.service;

import com.tomatolive.auth.application.port.PasswordHasher;
import com.tomatolive.auth.application.port.TokenPort;
import com.tomatolive.auth.application.port.UserRepository;
import com.tomatolive.auth.domain.model.Role;
import com.tomatolive.auth.domain.model.User;
import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.common.domain.exception.DuplicateResourceException;
import com.tomatolive.common.domain.exception.UnauthorizedException;
import com.tomatolive.common.domain.model.EntityId;

import java.time.Instant;
import java.util.Locale;

/**
 * Handles user registration and login use cases without depending on Spring or JPA.
 * Blocks self-registration for privileged roles to prevent privilege escalation.
 */
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordHasher passwordHasher;
    private final TokenPort tokenPort;

    public AuthService(UserRepository userRepository,
                       PasswordHasher passwordHasher,
                       TokenPort tokenPort) {
        this.userRepository = userRepository;
        this.passwordHasher = passwordHasher;
        this.tokenPort = tokenPort;
    }

    public AuthResult register(String rawEmail, String rawPassword, Role requestedRole) {
        Role role = requestedRole == null ? Role.CUSTOMER : requestedRole;
        if (role.isPrivileged()) {
            throw new AccessDeniedException("Self-registration is not allowed for role: " + role.name());
        }
        String normalizedEmail = normalizeEmail(rawEmail);
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new DuplicateResourceException("An account with this email already exists");
        }
        Instant now = Instant.now();
        User user = new User(
                EntityId.generate(),
                normalizedEmail,
                passwordHasher.hash(rawPassword),
                role,
                true,
                now,
                now);
        User saved = userRepository.save(user);
        String token = tokenPort.generateAccessToken(saved);
        return new AuthResult(token, tokenPort.getTokenTtlSeconds(), saved);
    }

    public AuthResult login(String rawEmail, String rawPassword) {
        String normalizedEmail = normalizeEmail(rawEmail);
        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new UnauthorizedException("Invalid email or password"));
        if (!user.isActive() || !passwordHasher.matches(rawPassword, user.getPasswordHash())) {
            throw new UnauthorizedException("Invalid email or password");
        }
        String token = tokenPort.generateAccessToken(user);
        return new AuthResult(token, tokenPort.getTokenTtlSeconds(), user);
    }

    private static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("email must not be blank");
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    public record AuthResult(String accessToken, long expiresInSeconds, User user) {
    }
}
