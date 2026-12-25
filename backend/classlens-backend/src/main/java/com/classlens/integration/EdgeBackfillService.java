package com.classlens.integration;

import com.classlens.common.TimeUtil;
import com.classlens.config.AppProperties;
import com.classlens.service.CameraService;
import com.classlens.service.ReceiverIngestService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Reconciles missed 774 push events through 1036 alarm-query. 1037 and 1046
 * deliberately are not used because those records do not identify a student.
 * A cursor is advanced only after every page of a window has been processed.
 */
@Service
public class EdgeBackfillService {

    private static final Logger log = LoggerFactory.getLogger(EdgeBackfillService.class);
    private static final int MSG_ALARM_QUERY = 1036;

    private final JdbcTemplate jdbc;
    private final AppProperties properties;
    private final CameraService cameraService;
    private final SenseNebulaClient client;
    private final EdgeSessionManager sessions;
    private final ReceiverIngestService receiverIngestService;
    private final Clock clock;

    public EdgeBackfillService(
            JdbcTemplate jdbc,
            AppProperties properties,
            CameraService cameraService,
            SenseNebulaClient client,
            EdgeSessionManager sessions,
            ReceiverIngestService receiverIngestService,
            Clock clock
    ) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.cameraService = cameraService;
        this.client = client;
        this.sessions = sessions;
        this.receiverIngestService = receiverIngestService;
        this.clock = clock;
    }

    @Scheduled(
            fixedDelayString = "${app.edge.reconcile-interval-ms:60000}",
            initialDelayString = "${app.edge.initial-delay-ms:10000}"
    )
    public void scheduledReconcile() {
        if (!properties.getEdge().isEnabled()) {
            return;
        }
        for (Long cameraId : cameraService.findAllIds()) {
            try {
                reconcileCamera(cameraId);
            } catch (Exception exception) {
                // Do not log credentials, session ids or response bodies.
                log.warn("Edge reconciliation failed for camera {}: {}", cameraId,
                        exception.getClass().getSimpleName());
            }
        }
    }

    /**
     * Performs one bounded reconciliation window for a camera. Cursor is not
     * advanced on any exception or incomplete pagination.
     */
    public boolean reconcileCamera(long cameraId) {
        CameraService.CameraRow camera = cameraService.findById(cameraId);
        if (camera == null || camera.channel() <= 0) {
            throw new IllegalArgumentException("camera does not exist or has no valid channel");
        }
        AppProperties.Edge edge = properties.getEdge();
        Instant end = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant storedCursor = loadCursor(cameraId);
        Instant start = storedCursor != null
                ? storedCursor.minusSeconds(Math.max(0, edge.getOverlapSeconds()))
                : end.minus(Duration.ofMinutes(Math.max(1, edge.getInitialLookbackMinutes())));
        if (!start.isBefore(end)) {
            return true;
        }
        ZoneId zone = ZoneId.of(camera.zone());
        LocalDateTime startLocal = LocalDateTime.ofInstant(start, zone);
        LocalDateTime endLocal = LocalDateTime.ofInstant(end, zone);
        int pageSize = Math.min(50, Math.max(1, edge.getPageSize()));
        int maxPages = Math.max(1, edge.getMaxPages());
        int startNo = 1;
        int fetched = 0;
        boolean complete = false;
        for (int page = 0; page < maxPages; page++) {
            final int pageStartNo = startNo;
            com.fasterxml.jackson.databind.JsonNode data = sessions.executeWithSession(sessionId ->
                    client.queryAlarms(sessionId, camera.channel(), startLocal, endLocal, pageStartNo, pageSize)
            );
            com.fasterxml.jackson.databind.JsonNode records = data.path("record");
            if (!records.isArray()) {
                throw new SenseNebulaClient.EdgeTransportException("1036 response data.record is not an array");
            }
            int count = records.size();
            for (com.fasterxml.jackson.databind.JsonNode record : records) {
                receiverIngestService.ingestBackfillRecord(record);
            }
            fetched += count;
            int total = data.path("total_num").asInt(-1);
            if (count == 0 || (total >= 0 && fetched >= total)) {
                complete = true;
                break;
            }
            if (total < 0 && count < pageSize) {
                complete = true;
                break;
            }
            startNo += count;
        }
        if (!complete) {
            throw new SenseNebulaClient.EdgeTransportException(
                    "1036 reconciliation did not reach the end within max-pages; cursor stays unchanged");
        }
        saveCursor(cameraId, end);
        return true;
    }

    private Instant loadCursor(long cameraId) {
        List<Instant> rows = jdbc.query("""
                SELECT window_end FROM edge_sync_cursor WHERE camera_id = ? AND msg_id = ?
                """, (rs, index) -> TimeUtil.fromUtcLocal(rs.getObject("window_end", LocalDateTime.class)),
                cameraId, MSG_ALARM_QUERY);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void saveCursor(long cameraId, Instant end) {
        LocalDateTime dbEnd = TimeUtil.toUtcLocal(end);
        LocalDateTime now = TimeUtil.toUtcLocal(clock.instant());
        int updated = jdbc.update("""
                UPDATE edge_sync_cursor SET window_end = ?, updated_at = ?
                WHERE camera_id = ? AND msg_id = ?
                """, dbEnd, now, cameraId, MSG_ALARM_QUERY);
        if (updated == 0) {
            try {
                jdbc.update("""
                        INSERT INTO edge_sync_cursor(camera_id, msg_id, window_end, updated_at)
                        VALUES (?, ?, ?, ?)
                        """, cameraId, MSG_ALARM_QUERY, dbEnd, now);
            } catch (DuplicateKeyException race) {
                jdbc.update("""
                        UPDATE edge_sync_cursor SET window_end = ?, updated_at = ?
                        WHERE camera_id = ? AND msg_id = ?
                        """, dbEnd, now, cameraId, MSG_ALARM_QUERY);
            }
        }
    }
}
