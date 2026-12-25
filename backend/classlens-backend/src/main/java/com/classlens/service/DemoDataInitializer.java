package com.classlens.service;

import com.classlens.common.TimeUtil;
import com.classlens.config.AppProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class DemoDataInitializer implements ApplicationRunner {

    private final JdbcTemplate jdbc;
    private final AppProperties properties;
    private final PasswordEncoder passwordEncoder;
    private final DeviceHealthService deviceHealthService;
    private final Clock clock;

    public DemoDataInitializer(
            JdbcTemplate jdbc,
            AppProperties properties,
            PasswordEncoder passwordEncoder,
            DeviceHealthService deviceHealthService,
            Clock clock
    ) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.passwordEncoder = passwordEncoder;
        this.deviceHealthService = deviceHealthService;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!properties.getSeed().isEnabled()) {
            return;
        }
        Instant now = clock.instant();
        Integer existingSchedules = jdbc.queryForObject("SELECT COUNT(*) FROM t_curriculum_schedule", Integer.class);
        if (existingSchedules != null && existingSchedules > 0) {
            // Persistent demo databases keep rows across restarts, but media/heartbeat
            // state is intentionally in-memory. Restore the explicit demo state so a
            // restart does not make the demo look like a broken live camera.
            restoreDemoTransientState(now);
            return;
        }
        String zoneText = properties.getZone();
        ZoneId zone = ZoneId.of(zoneText);
        LocalDate day = LocalDate.parse(properties.getDemoDate());
        LocalTime start = LocalTime.of(8, 0);
        LocalTime end = LocalTime.of(8, 45);

        jdbc.update("INSERT INTO t_teacher(id, name) VALUES (?, ?)", 1L, "王老师");
        jdbc.update("INSERT INTO t_teacher(id, name) VALUES (?, ?)", 2L, "李老师");
        insertUser(properties.getDemoUsername(), "王老师", 1L, now);
        insertUser("teacher2", "李老师", 2L, now);

        jdbc.update("INSERT INTO t_course(id, label) VALUES (?, ?)", 1L, "人工智能应用开发");
        jdbc.update("INSERT INTO t_class(id, label, lib_id) VALUES (?, ?, ?)", 1L, "人工智能2301班", 1L);
        jdbc.update("""
                INSERT INTO t_camera(id, cameraname, channel, rtsp_addr, direction)
                VALUES (?, ?, ?, ?, ?)
                """, 1L, "CAM01", 1, null, 1);
        jdbc.update("""
                INSERT INTO t_classroom(id, label, camera_id, time_zone)
                VALUES (?, ?, ?, ?)
                """, 1L, "A301", 1L, zoneText);
        jdbc.update("""
                INSERT INTO t_curriculum_schedule(id, day, start_time, stop_time, course_id, teacher_id,
                                                  class_id, classroom_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, 101L, day, start, end, 1L, 1L, 1L, 1L);
        jdbc.update("INSERT INTO t_signtype(id, direction, label) VALUES (?, ?, ?)", 1L, 1, "进");
        jdbc.update("INSERT INTO t_signtype(id, direction, label) VALUES (?, ?, ?)", 2L, 2, "出");

        for (int i = 1; i <= 40; i++) {
            String label = String.format("S%03d", i);
            jdbc.update(
                    "INSERT INTO t_student(id, name, class_id, img_id, active) VALUES (?, ?, ?, ?, TRUE)",
                    (long) i, label, 1L, String.format("demo-%03d", i)
            );
        }

        for (int i = 1; i <= 36; i++) {
            int block = (i - 1) / 6;
            int position = (i - 1) % 6;
            long seconds = block * 60L + position * 8L;
            Instant signedAt = day.atTime(start).plusSeconds(seconds).atZone(zone).toInstant();
            jdbc.update("""
                    INSERT INTO t_sign(ts, student_id, curriculum_schedule_id, direction, picture)
                    VALUES (?, ?, ?, ?, ?)
                    """, TimeUtil.toUtcLocal(signedAt), (long) i, 101L, 1, null);
        }

        insertSample(101L, day, zone, LocalTime.of(8, 10), 34, 32, 26);
        insertSample(101L, day, zone, LocalTime.of(8, 30), 34, 32, 24);

        jdbc.update("""
                INSERT INTO lesson_segment(session_id, start_time, end_time, activity)
                VALUES (?, ?, ?, ?)
                """, 101L, LocalTime.of(8, 0), LocalTime.of(8, 22), "讲授");
        jdbc.update("""
                INSERT INTO lesson_segment(session_id, start_time, end_time, activity)
                VALUES (?, ?, ?, ?)
                """, 101L, LocalTime.of(8, 22), LocalTime.of(8, 45), "练习");
        jdbc.update("""
                INSERT INTO lesson_summary(session_id, summary, model, generated_at)
                VALUES (?, ?, ?, ?)
                """, 101L, "练习时段，画面中低头书写的人数增加。", "demo-fixture", TimeUtil.toUtcLocal(now));

        jdbc.update("""
                INSERT INTO camera_edge_binding(camera_id, device_id, created_at)
                VALUES (?, ?, ?)
                """, 1L, "demo-edge-01", TimeUtil.toUtcLocal(now));

        restoreDemoTransientState(now);
    }

    private void restoreDemoTransientState(Instant now) {
        if (!"demo".equalsIgnoreCase(properties.getMode())) {
            return;
        }
        Integer cameras = jdbc.queryForObject("SELECT COUNT(*) FROM t_camera WHERE id = 1", Integer.class);
        if (cameras != null && cameras > 0) {
            deviceHealthService.updateMedia(1L, true, 25.0, properties.getPreviewUrl());
            deviceHealthService.recordHeartbeat(1L, now);
        }
    }

    private void insertUser(String username, String displayName, long teacherId, Instant now) {
        jdbc.update("""
                INSERT INTO app_user(username, password_hash, display_name, role, teacher_id, enabled, created_at)
                VALUES (?, ?, ?, ?, ?, TRUE, ?)
                """, username, passwordEncoder.encode(properties.getDemoPassword()), displayName,
                "TEACHER", teacherId, TimeUtil.toUtcLocal(now));
    }

    private void insertSample(
            long sessionId,
            LocalDate day,
            ZoneId zone,
            LocalTime localTime,
            int visible,
            int assessable,
            int headsUp
    ) {
        Instant sampledAt = day.atTime(localTime).atZone(zone).toInstant();
        jdbc.update("""
                INSERT INTO classroom_sample(session_id, sampled_at, visible, assessable, heads_up)
                VALUES (?, ?, ?, ?, ?)
                """, sessionId, TimeUtil.toUtcLocal(sampledAt), visible, assessable, headsUp);
    }
}
