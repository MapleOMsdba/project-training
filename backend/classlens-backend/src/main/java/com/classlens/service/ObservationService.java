package com.classlens.service;

import com.classlens.common.ApiException;
import com.classlens.common.TimeUtil;
import com.classlens.dto.Dtos;
import com.classlens.model.SessionRow;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ObservationService {

    public record SummaryRecord(String summary, String model, Instant generatedAt) {
    }

    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final int MAX_BOXES = 500;

    private final JdbcTemplate jdbc;
    private final SessionService sessionService;
    private final Clock clock;
    private final ConcurrentHashMap<String, List<Dtos.Box>> overlays = new ConcurrentHashMap<>();

    public ObservationService(JdbcTemplate jdbc, SessionService sessionService, Clock clock) {
        this.jdbc = jdbc;
        this.sessionService = sessionService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Dtos.Sample> listSamples(SessionRow session) {
        return jdbc.query("""
                SELECT sampled_at, visible, assessable, heads_up
                FROM classroom_sample
                WHERE session_id = ?
                ORDER BY sampled_at ASC
                """, (rs, index) -> {
            Instant sampledAt = TimeUtil.fromUtcLocal(rs.getObject("sampled_at", LocalDateTime.class));
            return new Dtos.Sample(
                    TimeUtil.iso(sampledAt, session.zoneId()),
                    rs.getInt("visible"),
                    rs.getInt("assessable"),
                    rs.getInt("heads_up")
            );
        }, session.id());
    }

    public Dtos.Sample latestSample(SessionRow session) {
        List<Dtos.Sample> samples = listSamples(session);
        return samples.isEmpty() ? null : samples.get(samples.size() - 1);
    }

    @Transactional(readOnly = true)
    public List<Dtos.Segment> listSegments(SessionRow session) {
        return jdbc.query("""
                SELECT start_time, end_time, activity
                FROM lesson_segment
                WHERE session_id = ?
                ORDER BY start_time ASC
                """, (rs, index) -> {
            LocalTime start = rs.getObject("start_time", LocalTime.class);
            LocalTime end = rs.getObject("end_time", LocalTime.class);
            return new Dtos.Segment(start.format(HHMM), end.format(HHMM), rs.getString("activity"));
        }, session.id());
    }

    public String getSummary(SessionRow session) {
        SummaryRecord record = findSummary(session.id());
        return record == null ? null : record.summary();
    }

    @Transactional(readOnly = true)
    public SummaryRecord findSummary(long sessionId) {
        List<SummaryRecord> rows = jdbc.query(
                "SELECT summary, model, generated_at FROM lesson_summary WHERE session_id = ?",
                (rs, index) -> new SummaryRecord(
                        rs.getString("summary"),
                        rs.getString("model"),
                        TimeUtil.fromUtcLocal(rs.getObject("generated_at", LocalDateTime.class))
                ),
                sessionId
        );
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static String overlayKey(long sessionId, Instant sampledAt) {
        return sessionId + "|" + sampledAt.toEpochMilli();
    }

    private void validateBoxes(List<Dtos.Box> boxes) {
        if (boxes == null) {
            return;
        }
        if (boxes.size() > MAX_BOXES) {
            throw ApiException.badRequest("TOO_MANY_BOXES", "overlay boxes 数量超出限制");
        }
        for (Dtos.Box box : boxes) {
            if (box == null
                    || !Double.isFinite(box.x()) || !Double.isFinite(box.y())
                    || !Double.isFinite(box.width()) || !Double.isFinite(box.height())
                    || box.x() < 0 || box.y() < 0 || box.width() < 0 || box.height() < 0
                    || box.x() + box.width() > 1.0 + 1e-9
                    || box.y() + box.height() > 1.0 + 1e-9) {
                throw ApiException.badRequest("INVALID_BOX", "匿名框坐标越界或不合法");
            }
        }
    }

    /**
     * Internal service boundary for BE05. Same timestamp overwrites the counts.
     * The public OpenAPI intentionally has no sample-write route; this is called
     * by the internal controller or directly in tests.
     */
    @Transactional
    public synchronized Dtos.Sample ingestSample(long sessionId, Dtos.SampleIngestRequest request) {
        SessionRow session = sessionService.requireExists(sessionId);
        if (request == null || request.sampledAt() == null
                || request.visible() == null || request.assessable() == null || request.headsUp() == null) {
            throw ApiException.badRequest("INVALID_SAMPLE", "采样时间及三项计数均为必填");
        }
        int visible = request.visible();
        int assessable = request.assessable();
        int headsUp = request.headsUp();
        if (visible < 0 || assessable < 0 || headsUp < 0
                || headsUp > assessable || assessable > visible) {
            throw ApiException.badRequest("INVALID_SAMPLE_COUNTS", "必须满足 0 ≤ headsUp ≤ assessable ≤ visible");
        }
        Instant sampledAt = TimeUtil.parseOffsetDateTime(request.sampledAt(), "sampledAt");
        if (sampledAt.isBefore(session.startsAtInstant()) || !sampledAt.isBefore(session.endsAtInstant())) {
            throw ApiException.badRequest("SAMPLE_OUTSIDE_SESSION", "采样时间必须位于课次时间窗内");
        }
        validateBoxes(request.boxes());

        LocalDateTime dbTime = TimeUtil.toUtcLocal(sampledAt);
        int updated = jdbc.update("""
                UPDATE classroom_sample
                SET visible = ?, assessable = ?, heads_up = ?
                WHERE session_id = ? AND sampled_at = ?
                """, visible, assessable, headsUp, sessionId, dbTime);
        if (updated == 0) {
            try {
                jdbc.update("""
                        INSERT INTO classroom_sample(session_id, sampled_at, visible, assessable, heads_up)
                        VALUES (?, ?, ?, ?, ?)
                        """, sessionId, dbTime, visible, assessable, headsUp);
            } catch (DuplicateKeyException race) {
                jdbc.update("""
                        UPDATE classroom_sample
                        SET visible = ?, assessable = ?, heads_up = ?
                        WHERE session_id = ? AND sampled_at = ?
                        """, visible, assessable, headsUp, sessionId, dbTime);
            }
        }

        String key = overlayKey(sessionId, sampledAt);
        if (request.boxes() == null || request.boxes().isEmpty()) {
            overlays.remove(key);
        } else {
            overlays.put(key, List.copyOf(request.boxes()));
        }
        return new Dtos.Sample(TimeUtil.iso(sampledAt, session.zoneId()), visible, assessable, headsUp);
    }

    @Transactional
    public synchronized List<Dtos.Segment> replaceSegments(long sessionId, List<Dtos.Segment> input) {
        SessionRow session = sessionService.requireExists(sessionId);
        if (input == null) {
            throw ApiException.badRequest("INVALID_SEGMENTS", "segments 不能为空");
        }
        List<ParsedSegment> parsed = new ArrayList<>();
        for (Dtos.Segment segment : input) {
            if (segment == null || segment.start() == null || segment.end() == null
                    || segment.activity() == null || segment.activity().isBlank()) {
                throw ApiException.badRequest("INVALID_SEGMENT", "教学分段的 start、end、activity 必填");
            }
            LocalTime start;
            LocalTime end;
            try {
                start = LocalTime.parse(segment.start(), HHMM);
                end = LocalTime.parse(segment.end(), HHMM);
            } catch (DateTimeParseException exception) {
                throw ApiException.badRequest("INVALID_SEGMENT_TIME", "教学分段必须使用 HH:mm");
            }
            String activity = segment.activity().trim();
            if (!start.isBefore(end)) {
                throw ApiException.badRequest("INVALID_SEGMENT_RANGE", "教学分段必须 start < end");
            }
            if (start.isBefore(session.startTime()) || end.isAfter(session.stopTime())) {
                throw ApiException.badRequest("SEGMENT_OUTSIDE_SESSION", "教学分段必须位于课次时间内");
            }
            if (activity.length() > 64) {
                throw ApiException.badRequest("ACTIVITY_TOO_LONG", "activity 不能超过 64 个字符");
            }
            parsed.add(new ParsedSegment(start, end, activity));
        }
        parsed.sort(Comparator.comparing(ParsedSegment::start));
        for (int i = 1; i < parsed.size(); i++) {
            if (parsed.get(i).start().isBefore(parsed.get(i - 1).end())) {
                throw ApiException.badRequest("OVERLAPPING_SEGMENTS", "同一课次的教学分段不能重叠");
            }
        }

        jdbc.update("DELETE FROM lesson_segment WHERE session_id = ?", sessionId);
        for (ParsedSegment segment : parsed) {
            jdbc.update("""
                    INSERT INTO lesson_segment(session_id, start_time, end_time, activity)
                    VALUES (?, ?, ?, ?)
                    """, sessionId, segment.start(), segment.end(), segment.activity());
        }
        return listSegments(session);
    }

    public Dtos.Overlay getOverlay(SessionRow session, Dtos.Sample lastSample, boolean online) {
        if (!online || lastSample == null) {
            return null;
        }
        Instant sampledAt = OffsetDateTime.parse(lastSample.sampledAt()).toInstant();
        List<Dtos.Box> boxes = overlays.get(overlayKey(session.id(), sampledAt));
        if (boxes == null || boxes.isEmpty()) {
            return null;
        }
        return new Dtos.Overlay(lastSample.sampledAt(), boxes);
    }

    @Transactional
    public synchronized void saveSummary(long sessionId, String summary, String model, Instant generatedAt) {
        if (summary == null || summary.isBlank()) {
            throw new IllegalArgumentException("successful summary must not be blank");
        }
        LocalDateTime dbTime = TimeUtil.toUtcLocal(generatedAt);
        int updated = jdbc.update("""
                UPDATE lesson_summary SET summary = ?, model = ?, generated_at = ?
                WHERE session_id = ?
                """, summary, model, dbTime, sessionId);
        if (updated == 0) {
            try {
                jdbc.update("""
                        INSERT INTO lesson_summary(session_id, summary, model, generated_at)
                        VALUES (?, ?, ?, ?)
                        """, sessionId, summary, model, dbTime);
            } catch (DuplicateKeyException race) {
                jdbc.update("""
                        UPDATE lesson_summary SET summary = ?, model = ?, generated_at = ?
                        WHERE session_id = ?
                        """, summary, model, dbTime, sessionId);
            }
        }
    }

    public String formatRate(Integer numerator, Integer denominator) {
        if (denominator == null || denominator == 0 || numerator == null) {
            return null;
        }
        double value = Math.round(1000.0 * numerator / denominator) / 10.0;
        return String.format(Locale.ROOT, "%.1f%%", value);
    }

    private record ParsedSegment(LocalTime start, LocalTime end, String activity) {
    }
}
