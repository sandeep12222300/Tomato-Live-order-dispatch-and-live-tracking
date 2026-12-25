package com.tomatolive.app.support;

import com.tomatolive.support.application.port.SupportTool;
import com.tomatolive.support.application.service.SupportAskResponse;
import com.tomatolive.support.application.service.SupportToolRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * AI-assisted customer support endpoint backed strictly by read-only operational tools.
 */
@RestController
@Tag(name = "Support", description = "AI-assisted customer order support")
public class AiSupportController {

    private final SupportService supportService;

    public AiSupportController(SupportService supportService) {
        this.supportService = supportService;
    }

    @PostMapping("/api/support/ask")
    @Operation(summary = "Ask grounded questions about an owned order (location, ETA, delay cause)")
    public ResponseEntity<SupportAskResponse> ask(@Valid @RequestBody SupportAskRequest request) {
        return ResponseEntity.ok(supportService.ask(request.orderId(), request.question()));
    }

    public record SupportAskRequest(
            @NotNull UUID orderId,
            @NotBlank @Size(max = 500) String question) {
    }

    @Configuration
    static class SupportToolConfig {

        @Bean
        SupportToolRegistry supportToolRegistry(List<SupportTool> tools) {
            return new SupportToolRegistry(tools);
        }
    }
}
