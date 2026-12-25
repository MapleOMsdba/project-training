package com.classlens.service;

import com.classlens.common.ApiException;
import com.classlens.common.TimeUtil;
import com.classlens.dto.Dtos;
import com.classlens.model.SessionRow;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

@Service
public class AttendanceService {

    public record Stats(int expected, int signed, int pending, int absent) {
    }

    private static final String ROSTER_SQL = """
            SELECT st.id AS student_id,
                   st.name AS label,
                   r.status AS review_status,
                   MIN(CASE WHEN sg.direction = 1 AND sg.ts >= ? AND sg.ts < ? THEN sg.ts END) AS first_seen
            FROM t_student st
            LEFT JOIN attendance_review r
                   ON r.session_id = ? AND r.student_id = st.id
            LEFT JOIN t_sign sg
                   ON sg.curriculum_schedule_id = ? AND sg.student_id = st.id
            WHERE st.class_id = ? AND st.active = TRUE
            GROUP BY st.id, st.name, r.status
            ORDER BY st.id
            """;

    private final JdbcTemplate jdbc;
    private final SessionService sessionService;
    private final Clock clock;

    public AttendanceService(JdbcTemplate jdbc, SessionService sessionService, Clock clock) {
        this.jdbc = jdbc;
        this.sessionService = sessionService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Dtos.AttendanceItem> getRoster(long sessionId, String username) {
        SessionRow session = sessionService.requireOwned(sessionId, username);
        return loadRoster(session);
    }

    /**
     * Caller is responsible for authorising access to the session.
     */
    @Transactional(readOnly = true)
    public List<Dtos.AttendanceItem> loadRoster(SessionRow session) {
        LocalDateTime fromUtc = TimeUtil.toUtcLocal(session.startsAtInstant());
        LocalDateTime toUtc = TimeUtil.toUtcLocal(session.endsAtInstant());
        return jdbc.query(ROSTER_SQL, (rs, index) -> {
            Long studentId = rs.getLong("student_id");
            String label = rs.getString("label");
            String reviewStatus = rs.getString("review_status");
            LocalDateTime firstSeenLocal = rs.getObject("first_seen", LocalDateTime.class);
            Instant firstSeen = TimeUtil.fromUtcLocal(firstSeenLocal);
            String status;
            if (reviewStatus != null) {
                status = reviewStatus;
            } else if (firstSeen != null) {
                status = "auto";
            } else {
                status = "pending";
            }
            String firstSeenAt = firstSeen == null ? null : TimeUtil.iso(firstSeen, session.zoneId());
            return new Dtos.AttendanceItem(studentId, label, status, firstSeenAt);
        }, fromUtc, toUtc, session.id(), session.id(), session.classId());
    }

    public Stats stats(List<Dtos.AttendanceItem> roster) {
        int signed = 0;
        int pending = 0;
        int absent = 0;
        for (Dtos.AttendanceItem item : roster) {
            switch (item.status()) {
                case "auto", "present" -> signed++;
                case "pending" -> pending++;
                case "absent" -> absent++;
                default -> throw new IllegalStateException("Unexpected attendance status: " + item.status());
            }
        }
        return new Stats(roster.size(), signed, pending, absent);
    }

    /**
     * Idempotent manual override. pending removes the override; it is never stored
     * as a value in attendance_review and never fabricates a firstSeenAt.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public synchronized Dtos.ReviewResponse review(long sessionId, long studentId, String requestedStatus, String username) {
        SessionRow session = sessionService.requireOwned(sessionId, username);
        if (requestedStatus == null
                || !(requestedStatus.equals("present")
                || requestedStatus.equals("absent")
                || requestedStatus.equals("pending"))) {
            throw ApiException.badRequest("INVALID_REVIEW_STATUS", "status 只能是 present、absent 或 pending");
        }

        List<Long> classIds = jdbc.query(
                "SELECT class_id FROM t_student WHERE id = ? AND active = TRUE",
                (rs, index) -> rs.getLong(1),
                studentId
        );
        if (classIds.isEmpty()) {
            throw ApiException.notFound("STUDENT_NOT_FOUND", "学生不存在或已停用");
        }
        if (classIds.get(0) != session.classId()) {
            throw ApiException.badRequest("STUDENT_NOT_IN_CLASS", "该学生不在当前课次的班级名单中");
        }

        LocalDateTime nowUtc = TimeUtil.toUtcLocal(clock.instant());
        if (requestedStatus.equals("pending")) {
            jdbc.update(
                    "DELETE FROM attendance_review WHERE session_id = ? AND student_id = ?",
                    sessionId, studentId
            );
        } else {
            int updated = jdbc.update("""
                    UPDATE attendance_review
                    SET status = ?, updated_at = ?
                    WHERE session_id = ? AND student_id = ? AND status <> ?
                    """, requestedStatus, nowUtc, sessionId, studentId, requestedStatus);
            if (updated == 0) {
                Integer exists = jdbc.queryForObject("""
                        SELECT COUNT(*) FROM attendance_review WHERE session_id = ? AND student_id = ?
                        """, Integer.class, sessionId, studentId);
                if (exists == null || exists == 0) {
                    try {
                        jdbc.update("""
                                INSERT INTO attendance_review(session_id, student_id, status, updated_at)
                                VALUES (?, ?, ?, ?)
                                """, sessionId, studentId, requestedStatus, nowUtc);
                    } catch (DuplicateKeyException race) {
                        jdbc.update("""
                                UPDATE attendance_review SET status = ?, updated_at = ?
                                WHERE session_id = ? AND student_id = ?
                                """, requestedStatus, nowUtc, sessionId, studentId);
                    }
                }
            }
        }

        List<Dtos.AttendanceItem> roster = loadRoster(session);
        String effective = roster.stream()
                .filter(item -> item.studentId() == studentId)
                .map(Dtos.AttendanceItem::status)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("reviewed student missing from loaded roster"));
        return new Dtos.ReviewResponse(studentId, requestedStatus, effective);
    }
}
