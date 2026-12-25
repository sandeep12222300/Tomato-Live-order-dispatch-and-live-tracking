package com.tomatolive.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.tracking.application.port.NearbyRiderFinder;
import com.tomatolive.tracking.application.port.RiderLocationRepository;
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
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies exact external evaluation hook contracts when {@code tomatolive.eval.actors-enabled=true},
 * plus request correlation ID propagation.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:eval_hooks_test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "management.health.redis.enabled=false",
        "tomatolive.tracking.pubsub.enabled=false",
        "tomatolive.eval.actors-enabled=true",
        "tomatolive.security.jwt.secret=eval-test-secret-key-at-least-32-chars-long",
        "tomatolive.security.jwt.ttl-seconds=3600",
        "tomatolive.payment.webhook.secret=whsec_aiopen_r2_test"
})
class EvalHooksIntegrationTest {

    @MockBean
    private RedisConnectionFactory redisConnectionFactory;

    @MockBean
    private ReactiveRedisConnectionFactory reactiveRedisConnectionFactory;

    @MockBean
    private RiderLocationRepository riderLocationRepository;

    @MockBean
    private NearbyRiderFinder nearbyRiderFinder;

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;

    @Autowired
    EvalHooksIntegrationTest(MockMvc mockMvc, ObjectMapper objectMapper) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
    }

    @Test
    void provisionsActorsWithExactContractAndPropagatesCorrelationId() throws Exception {
        String payload = """
                {
                  "riders": 2,
                  "restaurants": 1,
                  "customers": 1,
                  "near": {"lat": 12.9716, "lng": 77.5946},
                  "rider_capacity": 2
                }
                """;

        MvcResult result = mockMvc.perform(post("/api/eval/actors")
                        .header("X-Request-Id", "eval-corr-123")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", "eval-corr-123"))
                .andExpect(jsonPath("$.riders", hasSize(2)))
                .andExpect(jsonPath("$.riders[0].capacity").value(2))
                .andExpect(jsonPath("$.riders[0].token", notNullValue()))
                .andExpect(jsonPath("$.restaurants", hasSize(1)))
                .andExpect(jsonPath("$.customers", hasSize(1)))
                .andReturn();

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        String riderId = json.get("riders").get(0).get("id").asText();
        String riderToken = json.get("riders").get(0).get("token").asText();
        String restId = json.get("restaurants").get(0).get("id").asText();
        String custToken = json.get("customers").get(0).get("token").asText();

        // Provisioned customer can place an order returning id, status, total
        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + custToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "restaurantId": "%s",
                                  "deliveryAddress": "12 MG Road",
                                  "items": [{"menuItemId":"m-1","name":"Idli","quantity":1,"unitPrice":100}]
                                }
                                """.formatted(restId)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(jsonPath("$.id", notNullValue()))
                .andExpect(jsonPath("$.status").value("PLACED"))
                .andExpect(jsonPath("$.total").value(135.00));

        // Offers endpoint returns exact envelope {"offers": [...]}
        mockMvc.perform(get("/api/riders/" + riderId + "/offers")
                        .header("Authorization", "Bearer " + riderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offers", hasSize(0)));
    }
}
