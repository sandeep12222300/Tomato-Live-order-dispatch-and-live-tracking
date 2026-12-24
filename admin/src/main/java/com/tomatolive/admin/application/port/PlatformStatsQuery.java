package com.tomatolive.admin.application.port;

import com.tomatolive.admin.domain.model.PlatformStats;

/**
 * Outbound port: platform-wide statistics queries.
 */
public interface PlatformStatsQuery {

    PlatformStats fetchCurrentStats();
}
