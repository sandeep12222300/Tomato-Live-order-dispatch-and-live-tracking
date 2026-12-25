package com.tomatolive.app;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies {@code POST /api/eval/actors} is NOT exposed in ordinary production mode
 * when {@code EVAL_ACTORS_ENABLED} is false / unset.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:eval_disabled_test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "management.health.redis.enabled=false",
        "tomatolive.tracking.pubsub.enabled=false",
        "tomatolive.security.jwt.secret=eval-disabled-secret-key-at-least-32-chars",
        "tomatolive.security.jwt.ttl-seconds=3600",
        "tomatolive.payment.webhook.secret=whsec_test_secret"
})
class EvalActorsDisabledByDefaultTest {

    @MockBean
    private RedisConnectionFactory redisConnectionFactory;

    @MockBean
    private ReactiveRedisConnectionFactory reactiveRedisConnectionFactory;

    private final MockMvc mockMvc;

    @Autowired
    EvalActorsDisabledByDefaultTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    @Test
    void blocksEvalActorsEndpointByDefaultInProductionMode() throws Exception {
        mockMvc.perform(post("/api/eval/actors")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"riders\":1,\"restaurants\":1,\"customers\":1}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }
}
