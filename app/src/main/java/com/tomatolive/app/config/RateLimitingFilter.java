package com.tomatolive.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bonus Redis-backed atomic fixed-window rate limiter protecting authentication and AI support endpoints.
 * Falls back gracefully to bounded in-memory counters if Redis is temporarily unavailable.
 * Returns RFC 9457 Problem Details (HTTP 429) with standard rate-limit headers.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RateLimitingFilter extends OncePerRequestFilter {

    private static final Logger LOG = LoggerFactory.getLogger(RateLimitingFilter.class);
    private static final long WINDOW_SECONDS = 60L;

    private static final DefaultRedisScript<Long> INCREMENT_WINDOW_SCRIPT = new DefaultRedisScript<>("""
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
                redis.call('EXPIRE', KEYS[1], ARGV[1])
            end
            return current
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final boolean enabled;
    private final int authPerMinute;
    private final int supportPerMinute;

    private final ConcurrentHashMap<String, LocalWindow> localWindows = new ConcurrentHashMap<>();

    public RateLimitingFilter(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            @Value("${tomatolive.rate-limit.enabled:true}") boolean enabled,
            @Value("${tomatolive.rate-limit.auth-per-minute:300}") int authPerMinute,
            @Value("${tomatolive.rate-limit.support-per-minute:30}") int supportPerMinute) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
        this.authPerMinute = authPerMinute;
        this.supportPerMinute = supportPerMinute;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (!enabled || !"POST".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        Rule rule = matchRule(request.getRequestURI());
        if (rule == null || rule.limit() <= 0) {
            filterChain.doFilter(request, response);
            return;
        }

        long windowBucket = Instant.now().getEpochSecond() / WINDOW_SECONDS;
        String clientIp = extractClientIp(request);
        String key = "rl:" + rule.name() + ":" + clientIp + ":" + windowBucket;
        long count = incrementCounter(key);
        int remaining = (int) Math.max(0L, rule.limit() - count);

        response.setHeader("X-RateLimit-Limit", Integer.toString(rule.limit()));
        response.setHeader("X-RateLimit-Remaining", Integer.toString(remaining));

        if (count > rule.limit()) {
            long retryAfter = WINDOW_SECONDS - (Instant.now().getEpochSecond() % WINDOW_SECONDS);
            response.setHeader("Retry-After", Long.toString(Math.max(1L, retryAfter)));
            writeTooManyRequests(request, response, rule);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private Rule matchRule(String uri) {
        if (uri == null) {
            return null;
        }
        if ("/api/v1/auth/login".equals(uri) || "/api/v1/auth/register".equals(uri)) {
            return new Rule("auth", authPerMinute);
        }
        if ("/api/support/ask".equals(uri)) {
            return new Rule("support", supportPerMinute);
        }
        return null;
    }

    private long incrementCounter(String key) {
        try {
            Long result = redisTemplate.execute(
                    INCREMENT_WINDOW_SCRIPT,
                    List.of(key),
                    Long.toString(WINDOW_SECONDS + 5L));
            if (result != null) {
                return result;
            }
        } catch (DataAccessException | IllegalArgumentException | NullPointerException ex) {
            LOG.debug("Redis unavailable for rate limiter; using local fallback: {}", ex.getMessage());
        }
        return incrementLocally(key);
    }

    private long incrementLocally(String key) {
        long nowSeconds = Instant.now().getEpochSecond();
        if (localWindows.size() > 10_000) {
            localWindows.entrySet().removeIf(e -> e.getValue().expiresAtEpochSecond() <= nowSeconds);
        }
        LocalWindow window = localWindows.compute(key, (k, existing) -> {
            if (existing == null || existing.expiresAtEpochSecond() <= nowSeconds) {
                return new LocalWindow(new AtomicInteger(1), nowSeconds + WINDOW_SECONDS);
            }
            existing.counter().incrementAndGet();
            return existing;
        });
        return window.counter().get();
    }

    private void writeTooManyRequests(HttpServletRequest request,
                                      HttpServletResponse response,
                                      Rule rule) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.TOO_MANY_REQUESTS,
                "Rate limit exceeded for " + rule.name() + " endpoint (" + rule.limit() + " requests/min)");
        problem.setType(URI.create("https://tomatolive.com/errors/rate-limit-exceeded"));
        problem.setInstance(URI.create(request.getRequestURI()));
        String correlationId = MDC.get(RequestCorrelationFilter.MDC_KEY);
        if (correlationId != null && !correlationId.isBlank()) {
            problem.setProperty("correlationId", correlationId);
        }
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), problem);
    }

    private static String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return (comma > 0 ? forwarded.substring(0, comma) : forwarded).trim();
        }
        String remote = request.getRemoteAddr();
        return remote == null || remote.isBlank() ? "unknown" : remote;
    }

    private record Rule(String name, int limit) {
    }

    private record LocalWindow(AtomicInteger counter, long expiresAtEpochSecond) {
    }
}
