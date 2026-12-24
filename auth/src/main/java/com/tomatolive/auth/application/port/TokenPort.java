package com.tomatolive.auth.application.port;

import com.tomatolive.auth.domain.model.User;

/**
 * Outbound port: access token generation and verification.
 * Implementations live in the infrastructure layer.
 */
public interface TokenPort {

    String generateAccessToken(User user);

    TokenClaims verifyAndExtract(String token);

    long getTokenTtlSeconds();
}
