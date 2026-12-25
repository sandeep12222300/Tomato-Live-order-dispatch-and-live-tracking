package com.tomatolive.app.support;

import com.tomatolive.auth.domain.model.AuthenticatedUser;
import com.tomatolive.auth.domain.model.Role;
import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.common.domain.exception.ResourceNotFoundException;
import com.tomatolive.common.domain.exception.UnauthorizedException;
import com.tomatolive.support.application.port.AiProvider;
import com.tomatolive.support.application.port.AiProvider.AiResponse;
import com.tomatolive.support.application.port.AiProvider.AiSupportPrompt;
import com.tomatolive.support.application.port.SupportToolResult;
import com.tomatolive.support.application.service.SupportAskResponse;
import com.tomatolive.support.application.service.SupportToolRegistry;
import com.tomatolive.support.domain.model.DelayCategory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Orchestrates read-only support tool execution, strict authorization, AI response generation,
 * strict output validation, and grounded deterministic fallback.
 */
@Service
public class SupportService {

    private static final int MAX_ANSWER_LENGTH = 2000;
    private static final List<String> STANDARD_TOOLS = List.of(
            OrderLookupTool.TOOL_NAME,
            RiderLocationTool.TOOL_NAME,
            EtaLookupTool.TOOL_NAME,
            DelayClassificationTool.TOOL_NAME);

    private final JdbcTemplate jdbcTemplate;
    private final SupportToolRegistry toolRegistry;
    private final AiProvider aiProvider;

    public SupportService(JdbcTemplate jdbcTemplate,
                          SupportToolRegistry toolRegistry,
                          AiProvider aiProvider) {
        this.jdbcTemplate = jdbcTemplate;
        this.toolRegistry = toolRegistry;
        this.aiProvider = aiProvider;
    }

    public SupportAskResponse ask(UUID orderId, String question) {
        AuthenticatedUser caller = requireAuthenticatedCaller();
        verifyOrderOwnership(orderId, caller);

        // Execute strictly read-only tools — never trust facts supplied only by the user
        Map<String, Object> evidence = new LinkedHashMap<>();
        SupportToolResult orderRes = toolRegistry.execute(OrderLookupTool.TOOL_NAME, orderId);
        SupportToolResult locationRes = toolRegistry.execute(RiderLocationTool.TOOL_NAME, orderId);
        SupportToolResult etaRes = toolRegistry.execute(EtaLookupTool.TOOL_NAME, orderId);
        SupportToolResult delayRes = toolRegistry.execute(DelayClassificationTool.TOOL_NAME, orderId);

        evidence.put(OrderLookupTool.TOOL_NAME, toEvidenceMap(orderRes));
        evidence.put(RiderLocationTool.TOOL_NAME, toEvidenceMap(locationRes));
        evidence.put(EtaLookupTool.TOOL_NAME, toEvidenceMap(etaRes));
        evidence.put(DelayClassificationTool.TOOL_NAME, toEvidenceMap(delayRes));

        String actualStatus = String.valueOf(orderRes.facts().getOrDefault("status", "UNKNOWN"));
        DelayCategory actualDelay = parseDelayCategory(delayRes.facts().get("category"));

        AiResponse aiResponse = aiProvider.generateAnswer(
                new AiSupportPrompt(question, evidence, toolRegistry.registeredToolNames()));

        boolean validAi = isValidAiResponse(aiResponse, actualStatus, actualDelay, locationRes);
        String answer = validAi
                ? aiResponse.answer().trim()
                : buildGroundedFallback(actualStatus, locationRes, etaRes, actualDelay, delayRes);

        return new SupportAskResponse(
                orderId.toString(),
                answer,
                actualStatus,
                actualDelay,
                STANDARD_TOOLS,
                evidence,
                validAi);
    }

    private void verifyOrderOwnership(UUID orderId, AuthenticatedUser caller) {
        List<UUID> owners = jdbcTemplate.query("""
                SELECT c.user_id
                FROM orders o
                JOIN customers c ON c.id = o.customer_id
                WHERE o.id = ?
                """,
                (rs, rowNum) -> rs.getObject("user_id", UUID.class),
                orderId);
        if (owners.isEmpty()) {
            throw new ResourceNotFoundException("Order", orderId.toString());
        }
        if (caller.role() != Role.ADMIN && !caller.userId().value().equals(owners.getFirst())) {
            throw new AccessDeniedException("Customer is not authorized to ask about this order");
        }
    }

    private static boolean isValidAiResponse(AiResponse response,
                                             String actualStatus,
                                             DelayCategory actualDelay,
                                             SupportToolResult locationRes) {
        if (response == null || !response.available()) {
            return false;
        }
        if (response.answer() == null || response.answer().isBlank()
                || response.answer().length() > MAX_ANSWER_LENGTH) {
            return false;
        }
        // Reject AI responses contradicting authoritative PostgreSQL status
        if (response.claimedStatus() != null && !response.claimedStatus().isBlank()
                && !response.claimedStatus().trim().equalsIgnoreCase(actualStatus)) {
            return false;
        }
        // Reject AI responses contradicting deterministic DelayClassificationTool output
        if (response.claimedDelayCategory() != null && !response.claimedDelayCategory().isBlank()
                && !response.claimedDelayCategory().trim().equalsIgnoreCase(actualDelay.name())) {
            return false;
        }
        // Reject fabricated numeric coordinates when GPS is unavailable or stale
        if (!locationRes.available() && containsCoordinatePair(response.answer())) {
            return false;
        }
        return true;
    }

    private static boolean containsCoordinatePair(String text) {
        return text.matches("(?s).*-?\\d{1,3}\\.\\d{3,}\\s*,\\s*-?\\d{1,3}\\.\\d{3,}.*");
    }

    private static String buildGroundedFallback(String status,
                                                SupportToolResult locationRes,
                                                SupportToolResult etaRes,
                                                DelayCategory delayCategory,
                                                SupportToolResult delayRes) {
        StringBuilder sb = new StringBuilder();
        sb.append("Your order is currently ").append(status).append(". ");

        if (locationRes.available()) {
            sb.append("Latest rider location is (")
                    .append(locationRes.facts().get("latitude"))
                    .append(", ")
                    .append(locationRes.facts().get("longitude"))
                    .append("). ");
        } else {
            sb.append("Live rider location is currently unavailable (")
                    .append(locationRes.reason())
                    .append("). ");
        }

        if (etaRes.available()) {
            sb.append("Estimated arrival is approximately ")
                    .append(etaRes.facts().get("etaMinutes"))
                    .append(" minute(s). ");
        } else {
            sb.append("ETA is currently unavailable (")
                    .append(etaRes.reason())
                    .append("). ");
        }

        sb.append("Delay assessment: ").append(delayCategory.name());
        Object basis = delayRes.facts().get("basis");
        if (basis != null) {
            sb.append(" (").append(basis).append(")");
        }
        sb.append(".");
        return sb.toString();
    }

    private static Map<String, Object> toEvidenceMap(SupportToolResult result) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("available", result.available());
        if (result.reason() != null) {
            map.put("reason", result.reason());
        }
        map.put("facts", result.facts());
        return map;
    }

    private static DelayCategory parseDelayCategory(Object value) {
        if (value == null) {
            return DelayCategory.UNKNOWN;
        }
        try {
            return DelayCategory.valueOf(value.toString());
        } catch (IllegalArgumentException ex) {
            return DelayCategory.UNKNOWN;
        }
    }

    private static AuthenticatedUser requireAuthenticatedCaller() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user)) {
            throw new UnauthorizedException("Authentication required");
        }
        return user;
    }
}
