package com.tomatolive.auth.application.port;

import com.tomatolive.auth.domain.model.Role;

/**
 * Outbound port: token generation and validation.
 * Implementations live in the infrastructure layer.
 */
public interface TokenPort {

    String generateToken(String subject, Role role);

    String extractSubject(String token);

    Role extractRole(String token);

    boolean isTokenValid(String token);
}
