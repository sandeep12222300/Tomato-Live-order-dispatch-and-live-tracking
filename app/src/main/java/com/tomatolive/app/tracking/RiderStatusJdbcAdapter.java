package com.tomatolive.app.tracking;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.tracking.application.port.RiderStatusPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collections;
import java.util.List;

/**
 * Targeted single-column SQL updates for rider online/offline transitions.
 * Avoids loading or saving full Rider entities on location heartbeats.
 */
@Component
public class RiderStatusJdbcAdapter implements RiderStatusPort {

    private final JdbcTemplate jdbcTemplate;

    public RiderStatusJdbcAdapter(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional
    public int markOnlineIfOffline(EntityId riderId, Instant updatedAt) {
        return jdbcTemplate.update(
                "UPDATE riders SET status = 'AVAILABLE', updated_at = ? WHERE id = ? AND status = 'OFFLINE'",
                Timestamp.from(updatedAt),
                riderId.value());
    }

    @Override
    @Transactional
    public int markOffline(List<EntityId> riderIds, Instant updatedAt) {
        if (riderIds == null || riderIds.isEmpty()) {
            return 0;
        }
        String placeholders = String.join(",", Collections.nCopies(riderIds.size(), "?"));
        Object[] params = new Object[riderIds.size() + 1];
        params[0] = Timestamp.from(updatedAt);
        for (int i = 0; i < riderIds.size(); i++) {
            params[i + 1] = riderIds.get(i).value();
        }
        return jdbcTemplate.update(
                "UPDATE riders SET status = 'OFFLINE', updated_at = ? "
                        + "WHERE status <> 'OFFLINE' AND id IN (" + placeholders + ")",
                params);
    }
}
