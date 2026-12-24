package com.tomatolive.auth.infrastructure.security;

import com.tomatolive.auth.application.port.TokenClaims;
import com.tomatolive.auth.application.port.TokenPort;
import com.tomatolive.auth.application.port.TokenVerificationException;
import com.tomatolive.auth.domain.model.AuthenticatedUser;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Extracts and verifies Bearer JWTs on every request.
 * Populates {@link SecurityContextHolder} with an immutable {@link AuthenticatedUser}.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final TokenPort tokenPort;

    public JwtAuthenticationFilter(TokenPort tokenPort) {
        this.tokenPort = tokenPort;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith(BEARER_PREFIX)) {
            String token = header.substring(BEARER_PREFIX.length()).trim();
            try {
                TokenClaims claims = tokenPort.verifyAndExtract(token);
                AuthenticatedUser principal = new AuthenticatedUser(
                        claims.userId(),
                        claims.email(),
                        claims.role());
                var authentication = new UsernamePasswordAuthenticationToken(
                        principal,
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + claims.role().name())));
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } catch (TokenVerificationException ex) {
                SecurityContextHolder.clearContext();
                request.setAttribute(RestAuthenticationEntryPoint.ATTR_TOKEN_ERROR, ex.getMessage());
                request.setAttribute(RestAuthenticationEntryPoint.ATTR_TOKEN_EXPIRED, ex.isExpired());
            }
        }
        filterChain.doFilter(request, response);
    }
}
