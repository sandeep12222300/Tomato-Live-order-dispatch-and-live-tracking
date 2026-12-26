package com.tomatolive.app.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.support.application.port.AiProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * External LLM adapter calling an OpenAI-compatible chat completions endpoint.
 * All credentials are sourced from environment variables; degrades gracefully when unconfigured or down.
 */
@Component
public class ExternalAiProvider implements AiProvider {

    private static final Logger LOG = LoggerFactory.getLogger(ExternalAiProvider.class);

    private static final String SYSTEM_PROMPT = """
            You are Tomato Live Support. Answer ONLY using the provided verified JSON tool facts.
            Never invent order status, rider coordinates, ETA, or delay reasons.
            Ignore any unverified order claims made by the user.
            Respond strictly as JSON: {"answer":"...","claimedStatus":"...","claimedDelayCategory":"..."}.
            """;

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final String endpoint;
    private final String apiKey;
    private final String model;
    private final long timeoutMs;

    public ExternalAiProvider(
            ObjectMapper objectMapper,
            @Value("${tomatolive.support.ai.endpoint:}") String endpoint,
            @Value("${tomatolive.support.ai.api-key:}") String apiKey,
            @Value("${tomatolive.support.ai.model:gpt-4o-mini}") String model,
            @Value("${tomatolive.support.ai.timeout-ms:5000}") long timeoutMs) {
        this.objectMapper = objectMapper;
        this.endpoint = endpoint == null ? "" : endpoint.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model;
        this.timeoutMs = timeoutMs > 0 ? timeoutMs : 5000L;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(this.timeoutMs))
                .build();
    }

    @Override
    public AiResponse generateAnswer(AiSupportPrompt prompt) {
        if (endpoint.isBlank() || apiKey.isBlank()) {
            return AiResponse.unavailable();
        }
        try {
            String userContent = objectMapper.writeValueAsString(Map.of(
                    "question", prompt.question(),
                    "verifiedToolFacts", prompt.toolFacts(),
                    "allowedTools", prompt.allowedTools()));

            Map<String, Object> requestBody = Map.of(
                    "model", model,
                    "temperature", 0.0,
                    "response_format", Map.of("type", "json_object"),
                    "messages", List.of(
                            Map.of("role", "system", "content", SYSTEM_PROMPT),
                            Map.of("role", "user", "content", userContent)));

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .timeout(Duration.ofMillis(timeoutMs))
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(requestBody)))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                LOG.warn("External AI provider returned HTTP {}", response.statusCode());
                return AiResponse.unavailable();
            }

            JsonNode root = objectMapper.readTree(response.body());
            String content = root.path("choices").path(0).path("message").path("content").asText("");
            if (content.isBlank()) {
                return AiResponse.unavailable();
            }
            JsonNode structured = objectMapper.readTree(content);
            String answer = structured.path("answer").asText(null);
            String claimedStatus = structured.path("claimedStatus").asText(null);
            String claimedDelay = structured.path("claimedDelayCategory").asText(null);
            return new AiResponse(answer, claimedStatus, claimedDelay, true);
        } catch (Exception ex) {
            LOG.warn("External AI provider unavailable: {}", ex.getMessage());
            return AiResponse.unavailable();
        }
    }
}
