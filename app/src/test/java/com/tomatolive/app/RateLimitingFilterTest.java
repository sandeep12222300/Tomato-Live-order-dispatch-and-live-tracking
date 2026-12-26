package com.tomatolive.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.app.config.RateLimitingFilter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pure unit tests for {@link RateLimitingFilter} (using local fallback with null RedisTemplate)
 * covering allowed requests, 429 enforcement, and non-throttled endpoints.
 */
class RateLimitingFilterTest {

    @Test
    void enforcesPerMinuteLimitOnAuthEndpointsAndReturnsProblemDetail() throws Exception {
        RateLimitingFilter filter = new RateLimitingFilter(null, new ObjectMapper(), true, 2, 2);

        MockHttpServletResponse res1 = runPost(filter, "/api/v1/auth/login", "10.0.0.1");
        assertThat(res1.getStatus()).isEqualTo(200);
        assertThat(res1.getHeader("X-RateLimit-Limit")).isEqualTo("2");
        assertThat(res1.getHeader("X-RateLimit-Remaining")).isEqualTo("1");

        MockHttpServletResponse res2 = runPost(filter, "/api/v1/auth/login", "10.0.0.1");
        assertThat(res2.getStatus()).isEqualTo(200);
        assertThat(res2.getHeader("X-RateLimit-Remaining")).isEqualTo("0");

        MockHttpServletResponse res3 = runPost(filter, "/api/v1/auth/login", "10.0.0.1");
        assertThat(res3.getStatus()).isEqualTo(429);
        assertThat(res3.getHeader("Retry-After")).isNotNull();
        assertThat(res3.getContentType()).contains("application/problem+json");
        assertThat(res3.getContentAsString()).contains("rate-limit-exceeded");

        // Different IP is unaffected
        MockHttpServletResponse otherIp = runPost(filter, "/api/v1/auth/login", "10.0.0.2");
        assertThat(otherIp.getStatus()).isEqualTo(200);
    }

    @Test
    void doesNotThrottleLocationOrWebhookEndpoints() throws Exception {
        RateLimitingFilter filter = new RateLimitingFilter(null, new ObjectMapper(), true, 1, 1);

        for (int i = 0; i < 5; i++) {
            assertThat(runPost(filter, "/api/riders/123/location", "10.0.0.9").getStatus()).isEqualTo(200);
            assertThat(runPost(filter, "/api/payments/webhook", "10.0.0.9").getStatus()).isEqualTo(200);
        }
    }

    private static MockHttpServletResponse runPost(RateLimitingFilter filter, String uri, String ip)
            throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", uri);
        request.setRemoteAddr(ip);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
