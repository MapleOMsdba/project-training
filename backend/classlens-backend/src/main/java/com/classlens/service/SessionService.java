package com.classlens.service;

import com.classlens.common.ApiException;
import com.classlens.common.TimeUtil;
import com.classlens.config.AppProperties;
import com.classlens.dto.Dtos;
import com.classlens.model.SessionRow;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SessionService {

    private static final String SESSION_SELECT = """
            SELECT s.id, s.day, s.start_time, s.stop_time, s.course_id, s.teacher_id,
                   s.class_id, s.classroom_id,
                   c.label AS course_label, cl.label AS room_label, cl.time_zone AS room_zone,
                   cam.id AS camera_id
            FROM t_curriculum_schedule s
            JOIN t_course c ON c.id = s.course_id
            JOIN t_classroom cl ON cl.id = s.classroom_id
            LEFT JOIN t_camera cam ON cam.id = cl.camera_id
            """;

    private final JdbcTemplate jdbc;
    private final AppProperties properties;

    public SessionService(JdbcTemplate jdbc, AppProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    public long teacherIdForUsername(String username) {
        List<Long> rows = jdbc.query(
                "SELECT teacher_id FROM app_user WHERE username = ? AND enabled = TRUE",
                (rs, index) -> rs.getLong(1),
                username
        );
        if (rows.isEmpty()) {
            throw ApiException.forbidden("NOT_A_TEACHER", "当前账号没有可用的教师身份");
        }
        return rows.get(0);
    }

    public String configuredMode() {
        String mode = properties.getMode() == null ? "" : properties.getMode().toLowerCase(Locale.ROOT);
        if (!mode.equals("demo") && !mode.equals("live")) {
            throw new IllegalStateException("app.mode must be demo or live");
        }
        return mode;
    }

    @Transactional(readOnly = true)
    public List<Dtos.SessionSummary> listSessions(String username) {
        long teacherId = teacherIdForUsername(username);
        String mode = configuredMode();
        String sql = SESSION_SELECT + " WHERE s.teacher_id = ? ORDER BY s.day, s.start_time, s.id";
        return jdbc.query(sql, (rs, rowNum) -> {
            SessionRow row = mapRow(rs);
            return new Dtos.SessionSummary(
                    row.id(),
                    row.courseLabel(),
                    row.roomLabel(),
                    TimeUtil.iso(row.startsAtInstant(), row.zoneId()),
                    TimeUtil.iso(row.endsAtInstant(), row.zoneId()),
                    mode,
                    row.cameraId()
            );
        }, teacherId);
    }

    @Transactional(readOnly = true)
    public SessionRow requireOwned(long sessionId, String username) {
        long teacherId = teacherIdForUsername(username);
        SessionRow row = requireExists(sessionId);
        if (row.teacherId() != teacherId) {
            throw ApiException.forbidden("NOT_COURSE_TEACHER", "当前教师不能访问该课次");
        }
        return row;
    }

    @Transactional(readOnly = true)
    public SessionRow requireExists(long sessionId) {
        return findById(sessionId)
                .orElseThrow(() -> ApiException.notFound("SESSION_NOT_FOUND", "课次不存在"));
    }

    @Transactional(readOnly = true)
    public Optional<SessionRow> findById(long sessionId) {
        List<SessionRow> rows = jdbc.query(
                SESSION_SELECT + " WHERE s.id = ?",
                (rs, rowNum) -> mapRow(rs),
                sessionId
        );
        return rows.stream().findFirst();
    }

    @Transactional(readOnly = true)
    public List<SessionRow> findForClassroomDay(long classroomId, LocalDate day) {
        return jdbc.query(
                SESSION_SELECT + " WHERE s.classroom_id = ? AND s.day = ? ORDER BY s.start_time, s.id",
                (rs, rowNum) -> mapRow(rs),
                classroomId,
                day
        );
    }

    /**
     * Returns the unique schedule covering this local date/time, or throws a typed
     * Outcome-like exception only for the caller's decision table. Callers handle
     * zero/multiple as business results, so this helper is intentionally not used
     * for ingestion; it is only for tests/read paths that require uniqueness.
     */
    public Optional<SessionRow> findUniqueCovering(long classroomId, LocalDate localDate, LocalTime localTime) {
        List<SessionRow> covering = findForClassroomDay(classroomId, localDate).stream()
                .filter(row -> !localTime.isBefore(row.startTime()) && localTime.isBefore(row.stopTime()))
                .toList();
        if (covering.size() > 1) {
            throw new IllegalStateException("multiple class sessions cover the same time");
        }
        return covering.stream().findFirst();
    }

    private SessionRow mapRow(ResultSet rs) throws SQLException {
        Long cameraId = rs.getObject("camera_id", Long.class);
        return new SessionRow(
                rs.getLong("id"),
                rs.getObject("day", LocalDate.class),
                rs.getObject("start_time", LocalTime.class),
                rs.getObject("stop_time", LocalTime.class),
                rs.getLong("course_id"),
                rs.getLong("teacher_id"),
                rs.getLong("class_id"),
                rs.getLong("classroom_id"),
                rs.getString("course_label"),
                rs.getString("room_label"),
                rs.getString("room_zone"),
                cameraId,
                configuredMode()
        );
    }
}
