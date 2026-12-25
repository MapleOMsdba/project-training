package com.classlens.service;

import com.classlens.common.ApiException;
import com.classlens.common.TimeUtil;
import com.classlens.config.AppProperties;
import com.classlens.dto.Dtos;
import com.classlens.model.SessionRow;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReceiverIngestService {

    public record ReceiveResult(String msgId, String stage, Long signId, boolean duplicate, String reasonCode) {
    }

    private record Receipt(String stage, Long signId, String reasonCode) {
    }

    private record StudentInfo(long id, long classId) {
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final SessionService sessionService;
    private final CameraService cameraService;
    private final DeviceHealthService deviceHealthService;
    private final AppProperties properties;
    private final Clock clock;

    public ReceiverIngestService(
            JdbcTemplate jdbc,
            ObjectMapper objectMapper,
            SessionService sessionService,
            CameraService cameraService,
            DeviceHealthService deviceHealthService,
            AppProperties properties,
            Clock clock
    ) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.sessionService = sessionService;
        this.cameraService = cameraService;
        this.deviceHealthService = deviceHealthService;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public synchronized ReceiveResult receivePush(String jsonText) {
        JsonNode root;
        try {
            root = objectMapper.readTree(jsonText);
        } catch (JsonProcessingException exception) {
            throw ApiException.badRequest("INVALID_PUSH_JSON", "回调 json 字段不是合法 JSON 对象");
        }
        if (root == null || !root.isObject()) {
            throw ApiException.badRequest("INVALID_PUSH_JSON", "回调 json 字段必须是 JSON 对象");
        }
        String msgId = text(root, "msg_id");
        if ("775".equals(msgId)) {
            return handleHeartbeat(root, jsonText);
        }
        if (!"774".equals(msgId)) {
            throw ApiException.badRequest("UNSUPPORTED_MSG_ID", "仅支持 774 布控结果与 775 心跳");
        }
        JsonNode data = root.get("data");
        if (data == null || !data.isObject()) {
            insertAnomaly("push", null, null, null, 774, null, "MISSING_DATA", jsonText, "data is missing or not an object");
            return new ReceiveResult("774", "rejected", null, false, "MISSING_DATA");
        }
        return processRecognition(data, "push", "774", jsonText);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public synchronized ReceiveResult ingestBackfillRecord(JsonNode data) {
        if (data == null || !data.isObject()) {
            return new ReceiveResult("1036", "rejected", null, false, "INVALID_BACKFILL_RECORD");
        }
        return processRecognition(data, "backfill", "1036", data.toString());
    }

    private ReceiveResult handleHeartbeat(JsonNode root, String raw) {
        JsonNode data = root.get("data");
        if (data == null || !data.isObject()) {
            insertAnomaly("push", null, null, null, 775, null, "MISSING_DATA", raw, "775 data missing");
            return new ReceiveResult("775", "rejected", null, false, "MISSING_DATA");
        }
        String deviceId = text(data, "device_id");
        if (deviceId == null || deviceId.isBlank()) {
            insertAnomaly("push", null, null, null, 775, null, "MISSING_DEVICE_ID", raw, "775 device_id missing");
            return new ReceiveResult("775", "rejected", null, false, "MISSING_DEVICE_ID");
        }
        List<CameraService.CameraRow> cameras = cameraService.findByDeviceId(deviceId);
        if (cameras.isEmpty()) {
            insertAnomaly("push", null, null, deviceId, 775, null, "UNKNOWN_DEVICE_ID", raw, "no camera binding for device_id");
            return new ReceiveResult("775", "rejected", null, false, "UNKNOWN_DEVICE_ID");
        }
        boolean any = false;
        String lastReason = null;
        for (CameraService.CameraRow camera : cameras) {
            Instant at = TimeUtil.parseDeviceTrigger(text(data, "trigger"), ZoneId.of(camera.zone()));
            if (at == null) {
                lastReason = "INVALID_TRIGGER";
                insertAnomaly("push", null, null, deviceId, 775, null, "INVALID_TRIGGER", raw, "775 trigger invalid");
                continue;
            }
            deviceHealthService.recordHeartbeat(camera.id(), at);
            any = true;
        }
        return new ReceiveResult("775", any ? "heartbeat" : "rejected", null, false, any ? null : lastReason);
    }

    private ReceiveResult processRecognition(JsonNode data, String source, String msgId, String rawForDigest) {
        String cameraName = text(data, "camera_name");
        Integer payloadChannel = intOrNull(data, "channel");
        CameraService.CameraRow camera = cameraName == null ? null : cameraService.findByName(cameraName);
        if (camera == null) {
            insertAnomaly(source, cameraName, payloadChannel, text(data, "device_id"), msgIdInt(msgId),
                    null, "UNKNOWN_CAMERA", rawForDigest, "camera not registered or camera_name missing");
            return new ReceiveResult(msgId, "unmatched", null, false, "UNKNOWN_CAMERA");
        }
        if (payloadChannel != null && payloadChannel != camera.channel()) {
            insertAnomaly(source, cameraName, payloadChannel, text(data, "device_id"), msgIdInt(msgId),
                    null, "CAMERA_CHANNEL_MISMATCH", rawForDigest, "camera_name resolved but channel differs from t_camera");
            return new ReceiveResult(msgId, "rejected", null, false, "CAMERA_CHANNEL_MISMATCH");
        }

        ZoneId zone = ZoneId.of(camera.zone());
        Instant trigger = TimeUtil.parseDeviceTrigger(text(data, "trigger"), zone);
        String eventKey = eventKey(camera, text(data, "snap_id"), text(data, "snap_path"), trigger);
        if (eventKey == null) {
            String reason = trigger == null ? "INVALID_TRIGGER" : "NO_STABLE_EVENT_ID";
            insertAnomaly(source, cameraName, camera.channel(), text(data, "device_id"), msgIdInt(msgId),
                    null, reason, rawForDigest, "no snap_id and no usable snap_path/trigger fallback");
            return new ReceiveResult(msgId, "rejected", null, false, reason);
        }

        if ("push".equals(source)) {
            deviceHealthService.recordEvent(camera.id(), 774, "received");
        }
        Receipt existing = findReceipt(camera.id(), eventKey);
        if (existing != null) {
            if ("push".equals(source)) {
                deviceHealthService.recordEvent(camera.id(), 774, "duplicate");
            }
            return new ReceiveResult(msgId, existing.stage(), existing.signId(), true, existing.reasonCode());
        }

        Instant receivedAt = clock.instant();
        try {
            jdbc.update("""
                    INSERT INTO event_receipt(camera_id, event_key, received_at, stage, msg_id,
                                              trigger_at, source, payload_digest)
                    VALUES (?, ?, ?, 'received', ?, ?, ?, ?)
                    """, camera.id(), eventKey, TimeUtil.toUtcLocal(receivedAt), msgIdInt(msgId),
                    trigger == null ? null : TimeUtil.toUtcLocal(trigger), source,
                    TimeUtil.sha256Hex(rawForDigest == null ? "" : rawForDigest));
        } catch (DuplicateKeyException race) {
            Receipt raced = findReceipt(camera.id(), eventKey);
            if (raced != null) {
                if ("push".equals(source)) {
                    deviceHealthService.recordEvent(camera.id(), 774, "duplicate");
                }
                return new ReceiveResult(msgId, raced.stage(), raced.signId(), true, raced.reasonCode());
            }
            throw race;
        }

        String stage;
        String reason = null;
        Long signId = null;
        boolean faceEvent = true;
        Integer objLabel = intOrNull(data, "obj_label");
        if (objLabel != null && objLabel != 1) {
            faceEvent = false;
        }

        if (trigger == null) {
            stage = "rejected";
            reason = "INVALID_TRIGGER";
        } else if (!faceEvent) {
            stage = "rejected";
            reason = "NOT_FACE_EVENT";
        } else if (camera.direction() != 1) {
            stage = "rejected";
            reason = "NOT_CHECKIN_DIRECTION";
        } else if (camera.classroomId() == null) {
            stage = "unmatched";
            reason = "NO_SESSION";
        } else {
            LocalDateTime local = LocalDateTime.ofInstant(trigger, zone);
            List<SessionRow> covering = sessionService.findForClassroomDay(camera.classroomId(), local.toLocalDate())
                    .stream()
                    .filter(row -> !local.toLocalTime().isBefore(row.startTime())
                            && local.toLocalTime().isBefore(row.stopTime()))
                    .toList();
            if (covering.isEmpty()) {
                stage = "unmatched";
                reason = "NO_SESSION";
            } else if (covering.size() > 1) {
                stage = "rejected";
                reason = "SESSION_CONFLICT";
            } else {
                SessionRow session = covering.get(0);
                StudentInfo student = findStudent(text(data, "img_id"));
                if (student == null) {
                    stage = "unmatched";
                    reason = "UNKNOWN_IMG_ID";
                } else if (student.classId() != session.classId()) {
                    stage = "unmatched";
                    reason = "OUTSIDE_CLASS";
                } else {
                    signId = insertSign(trigger, student.id(), session.id(), camera.direction());
                    stage = "saved";
                }
            }
        }

        jdbc.update("""
                UPDATE event_receipt
                SET stage = ?, sign_id = ?, reason_code = ?
                WHERE camera_id = ? AND event_key = ?
                """, stage, signId, reason, camera.id(), eventKey);

        if ("push".equals(source)) {
            if ("saved".equals(stage)) {
                deviceHealthService.recordEvent(camera.id(), 774, "matched");
                deviceHealthService.recordEvent(camera.id(), 774, "saved");
            } else {
                deviceHealthService.recordEvent(camera.id(), 774, stage);
            }
        }
        return new ReceiveResult(msgId, stage, signId, false, reason);
    }

    private Receipt findReceipt(long cameraId, String eventKey) {
        List<Receipt> rows = jdbc.query(
                "SELECT stage, sign_id, reason_code FROM event_receipt WHERE camera_id = ? AND event_key = ?",
                (rs, index) -> new Receipt(
                        rs.getString("stage"),
                        rs.getObject("sign_id", Long.class),
                        rs.getString("reason_code")
                ),
                cameraId, eventKey
        );
        return rows.isEmpty() ? null : rows.get(0);
    }

    private StudentInfo findStudent(String imgId) {
        if (imgId == null || imgId.isBlank()) {
            return null;
        }
        List<StudentInfo> rows = jdbc.query(
                "SELECT id, class_id FROM t_student WHERE img_id = ? AND active = TRUE",
                (rs, index) -> new StudentInfo(rs.getLong("id"), rs.getLong("class_id")),
                imgId
        );
        return rows.isEmpty() ? null : rows.get(0);
    }

    private long insertSign(Instant trigger, long studentId, long sessionId, int direction) {
        LocalDateTime dbTime = TimeUtil.toUtcLocal(trigger);
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO t_sign(ts, student_id, curriculum_schedule_id, direction, picture) VALUES (?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS
            );
            statement.setObject(1, dbTime);
            statement.setLong(2, studentId);
            statement.setLong(3, sessionId);
            statement.setInt(4, direction);
            statement.setNull(5, java.sql.Types.VARCHAR);
            return statement;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("t_sign insert did not return a generated key");
        }
        return key.longValue();
    }

    private String eventKey(CameraService.CameraRow camera, String snapId, String snapPath, Instant trigger) {
        if (snapId != null && !snapId.isBlank()) {
            String normalized = normalizeSnapId(snapId);
            if (normalized.length() > 170) {
                return "snap:h:" + TimeUtil.sha256Hex(normalized);
            }
            return "snap:" + normalized;
        }
        if (snapPath == null || snapPath.isBlank() || trigger == null) {
            return null;
        }
        String normalizedPath = snapPath.trim().replace('\\', '/');
        while (normalizedPath.startsWith("./")) {
            normalizedPath = normalizedPath.substring(2);
        }
        String source = camera.id() + "|" + camera.channel() + "|" + trigger + "|" + normalizedPath;
        return "fp:" + TimeUtil.sha256Hex(source);
    }

    private String normalizeSnapId(String snapId) {
        String trimmed = snapId.trim();
        try {
            return UUID.fromString(trimmed).toString().toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException notUuid) {
            return trimmed;
        }
    }

    private void insertAnomaly(
            String source,
            String cameraNameRaw,
            Integer channel,
            String deviceId,
            Integer msgId,
            String eventKey,
            String reasonCode,
            String raw,
            String rawMeta
    ) {
        Instant now = clock.instant();
        String meta = rawMeta == null ? null : rawMeta.substring(0, Math.min(2000, rawMeta.length()));
        jdbc.update("""
                INSERT INTO ingest_anomaly(received_at, source, camera_name_raw, channel, device_id,
                                           msg_id, event_key, reason_code, payload_digest, raw_meta, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, TimeUtil.toUtcLocal(now), source, cameraNameRaw, channel, deviceId, msgId, eventKey,
                reasonCode, raw == null ? null : TimeUtil.sha256Hex(raw), meta,
                TimeUtil.toUtcLocal(now.plus(Duration.ofDays(7))));
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isValueNode()) {
            return null;
        }
        String text = value.asText();
        return text.trim().isEmpty() ? null : text;
    }

    private static Integer intOrNull(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isValueNode()) {
            return null;
        }
        if (value.isIntegralNumber()) {
            return value.intValue();
        }
        try {
            return Integer.valueOf(value.asText().trim());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static Integer msgIdInt(String msgId) {
        try {
            return Integer.valueOf(msgId);
        } catch (RuntimeException exception) {
            return null;
        }
    }
}
