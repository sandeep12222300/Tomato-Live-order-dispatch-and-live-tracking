package com.tomatolive.support.application.service;

import com.tomatolive.support.domain.model.DelayCategory;

import java.util.List;
import java.util.Map;

/**
 * Strictly validated response returned by {@code POST /api/support/ask}.
 */
public record SupportAskResponse(
        String orderId,
        String answer,
        String orderStatus,
        DelayCategory delayCategory,
        List<String> toolsUsed,
        Map<String, Object> evidence,
        boolean aiGenerated) {
}
