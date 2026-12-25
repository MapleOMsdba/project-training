package com.classlens.service;

import com.classlens.config.AppProperties;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CameraService {

    public record CameraRow(
            long id,
            String cameraName,
            int channel,
            Long classroomId,
            String zone,
            int direction
    ) {
    }

    private final JdbcTemplate jdbc;
    private final AppProperties properties;

    public CameraService(JdbcTemplate jdbc, AppProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    private static final String SELECT = """
            SELECT c.id, c.cameraname, c.channel, c.direction,
                   cl.id AS classroom_id, cl.time_zone AS room_zone
            FROM t_camera c
            LEFT JOIN t_classroom cl ON cl.camera_id = c.id
            """;

    @Transactional(readOnly = true)
    public CameraRow findByName(String cameraName) {
        List<CameraRow> rows = jdbc.query(SELECT + " WHERE c.cameraname = ?", (rs, i) -> map(rs), cameraName);
        return rows.stream().findFirst().orElse(null);
    }

    @Transactional(readOnly = true)
    public CameraRow findById(long cameraId) {
        List<CameraRow> rows = jdbc.query(SELECT + " WHERE c.id = ?", (rs, i) -> map(rs), cameraId);
        return rows.stream().findFirst().orElse(null);
    }

    @Transactional(readOnly = true)
    public List<CameraRow> findByDeviceId(String deviceId) {
        String sql = """
                SELECT c.id, c.cameraname, c.channel, c.direction,
                       cl.id AS classroom_id, cl.time_zone AS room_zone
                FROM camera_edge_binding b
                JOIN t_camera c ON c.id = b.camera_id
                LEFT JOIN t_classroom cl ON cl.camera_id = c.id
                WHERE b.device_id = ?
                ORDER BY c.id
                """;
        return jdbc.query(sql, (rs, i) -> map(rs), deviceId);
    }

    @Transactional(readOnly = true)
    public boolean isVisibleToTeacher(long cameraId, long teacherId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM t_camera c
                JOIN t_classroom cl ON cl.camera_id = c.id
                JOIN t_curriculum_schedule s ON s.classroom_id = cl.id
                WHERE c.id = ? AND s.teacher_id = ?
                """, Integer.class, cameraId, teacherId);
        return count != null && count > 0;
    }

    @Transactional(readOnly = true)
    public List<Long> findAllIds() {
        return jdbc.query("SELECT id FROM t_camera ORDER BY id", (rs, index) -> rs.getLong(1));
    }

    private CameraRow map(java.sql.ResultSet rs) throws java.sql.SQLException {
        Long classroomId = rs.getObject("classroom_id", Long.class);
        String zone = rs.getString("room_zone");
        return new CameraRow(
                rs.getLong("id"),
                rs.getString("cameraname"),
                rs.getInt("channel"),
                classroomId,
                zone == null ? properties.getZone() : zone,
                rs.getInt("direction")
        );
    }
}
