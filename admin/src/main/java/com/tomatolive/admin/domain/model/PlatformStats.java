package com.tomatolive.admin.domain.model;

/**
 * Platform-level statistics snapshot — used by admin dashboards.
 */
public record PlatformStats(long totalOrders, long activeRiders, long openRestaurants) {
}
