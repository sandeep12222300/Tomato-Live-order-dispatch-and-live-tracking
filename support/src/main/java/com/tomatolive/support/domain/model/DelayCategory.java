package com.tomatolive.support.domain.model;

/**
 * Evidence-based delay classification categories.
 * Kept strictly separate from natural-language response generation.
 */
public enum DelayCategory {
    NONE,
    RESTAURANT_PREPARATION_DELAY,
    RIDER_ALLOCATION_DELAY,
    RIDER_ARRIVAL_DELAY,
    DELIVERY_DELAY,
    UNKNOWN
}
