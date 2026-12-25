package com.tomatolive.support.application.port;

import java.util.List;
import java.util.Map;

/**
 * Outbound port abstracting external LLM / AI providers for support response phrasing.
 */
public interface AiProvider {

    AiResponse generateAnswer(AiSupportPrompt prompt);

    record AiSupportPrompt(
            String question,
            Map<String, Object> toolFacts,
            List<String> allowedTools) {
    }

    record AiResponse(
            String answer,
            String claimedStatus,
            String claimedDelayCategory,
            boolean available) {

        public static AiResponse unavailable() {
            return new AiResponse(null, null, null, false);
        }
    }
}
