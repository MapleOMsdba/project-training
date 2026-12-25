package com.classlens;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.classlens.service.DeviceHealthService;
import com.classlens.service.DemoDataInitializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class BackendApiIntegrationTest {

    private static final String PUSH_KEY = "change-me-demo-key";
    private static final String INTERNAL_TOKEN = "dev-internal-token";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DeviceHealthService deviceHealthService;

    @Autowired
    private DemoDataInitializer demoDataInitializer;

    @Autowired
    private Clock clock;

    @BeforeEach
    void resetTransientDemoState() {
        deviceHealthService.resetAll();
        deviceHealthService.updateMedia(1L, true, 25.0, "/media/demo/101.m3u8");
        deviceHealthService.recordHeartbeat(1L, clock.instant());
    }

    @Test
    void baselineSixEndpointsMatchTheContract() throws Exception {
        mockMvc.perform(get("/api/v1/sessions").with(user("teacher1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].sessionId").value(101))
                .andExpect(jsonPath("$[0].course").value("人工智能应用开发"))
                .andExpect(jsonPath("$[0].room").value("A301"))
                .andExpect(jsonPath("$[0].startsAt").value("2026-12-23T08:00:00+08:00"))
                .andExpect(jsonPath("$[0].endsAt").value("2026-12-23T08:45:00+08:00"))
                .andExpect(jsonPath("$[0].mode").value("demo"))
                .andExpect(jsonPath("$[0].cameraId").value(1));

        mockMvc.perform(get("/api/v1/sessions/101/live").with(user("teacher1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionId").value(101))
                .andExpect(jsonPath("$.expected").value(40))
                .andExpect(jsonPath("$.signed").value(36))
                .andExpect(jsonPath("$.pending").value(4))
                .andExpect(jsonPath("$.absent").value(0))
                .andExpect(jsonPath("$.online").value(true))
                .andExpect(jsonPath("$.lastSample.sampledAt").value("2026-12-23T08:30:00+08:00"))
                .andExpect(jsonPath("$.lastSample.visible").value(34))
                .andExpect(jsonPath("$.lastSample.assessable").value(32))
                .andExpect(jsonPath("$.lastSample.headsUp").value(24))
                .andExpect(jsonPath("$.samples[0].sampledAt").value("2026-12-23T08:10:00+08:00"))
                .andExpect(jsonPath("$.samples[1].sampledAt").value("2026-12-23T08:30:00+08:00"))
                .andExpect(jsonPath("$.segments[0].start").value("08:00"))
                .andExpect(jsonPath("$.segments[0].end").value("08:22"))
                .andExpect(jsonPath("$.segments[1].start").value("08:22"))
                .andExpect(jsonPath("$.segments[1].activity").value("练习"))
                .andExpect(jsonPath("$.summary").value("练习时段，画面中低头书写的人数增加。"))
                .andExpect(jsonPath("$.overlay").value(nullValue()))
                .andExpect(jsonPath("$.previewUrl").value("/media/demo/101.m3u8"));

        mockMvc.perform(get("/api/v1/sessions/101/attendance").with(user("teacher1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(40)))
                .andExpect(jsonPath("$[0].studentId").value(1))
                .andExpect(jsonPath("$[0].label").value("S001"))
                .andExpect(jsonPath("$[0].status").value("auto"))
                .andExpect(jsonPath("$[0].firstSeenAt").value("2026-12-23T08:00:00+08:00"))
                .andExpect(jsonPath("$[35].label").value("S036"))
                .andExpect(jsonPath("$[35].firstSeenAt").value("2026-12-23T08:05:40+08:00"))
                .andExpect(jsonPath("$[36].label").value("S037"))
                .andExpect(jsonPath("$[36].status").value("pending"))
                .andExpect(jsonPath("$[36].firstSeenAt").value(nullValue()));

        mockMvc.perform(get("/api/v1/sessions/101/report").with(user("teacher1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionId").value(101))
                .andExpect(jsonPath("$.expected").value(40))
                .andExpect(jsonPath("$.signed").value(36))
                .andExpect(jsonPath("$.pending").value(4))
                .andExpect(jsonPath("$.absent").value(0))
                .andExpect(jsonPath("$.samples", hasSize(2)))
                .andExpect(jsonPath("$.segments", hasSize(2)))
                .andExpect(jsonPath("$.summary").value("练习时段，画面中低头书写的人数增加。"))
                .andExpect(jsonPath("$.online").doesNotExist());

        mockMvc.perform(get("/api/v1/cameras/1/health").with(user("teacher1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cameraId").value(1))
                .andExpect(jsonPath("$.label").value("CAM01"))
                .andExpect(jsonPath("$.online").value(true))
                .andExpect(jsonPath("$.edgeOnline").value(true))
                .andExpect(jsonPath("$.serviceOnline").value(true))
                .andExpect(jsonPath("$.lastHeartbeat").isNotEmpty())
                .andExpect(jsonPath("$.fps").value(25.0))
                .andExpect(jsonPath("$.events").isArray());
    }

    @Test
    void reviewIsIdempotentAndDoesNotInventFirstSeenTime() throws Exception {
        mockMvc.perform(put("/api/v1/sessions/101/attendance/37").with(user("teacher1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"present\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.studentId").value(37))
                .andExpect(jsonPath("$.status").value("present"))
                .andExpect(jsonPath("$.effectiveStatus").value("present"));

        mockMvc.perform(put("/api/v1/sessions/101/attendance/37").with(user("teacher1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"present\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.effectiveStatus").value("present"));

        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM attendance_review WHERE session_id = 101 AND student_id = 37", Integer.class));

        mockMvc.perform(get("/api/v1/sessions/101/live").with(user("teacher1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.signed").value(37))
                .andExpect(jsonPath("$.pending").value(3));
        mockMvc.perform(get("/api/v1/sessions/101/report").with(user("teacher1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.signed").value(37))
                .andExpect(jsonPath("$.pending").value(3));

        MvcResult roster = mockMvc.perform(get("/api/v1/sessions/101/attendance").with(user("teacher1")))
                .andExpect(status().isOk()).andReturn();
        JsonNode s037 = objectMapper.readTree(roster.getResponse().getContentAsString()).get(36);
        assertEquals("S037", s037.get("label").asText());
        assertEquals("present", s037.get("status").asText());
        assertTrue(s037.get("firstSeenAt").isNull());
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_sign WHERE curriculum_schedule_id = 101 AND student_id = 37", Integer.class));

        mockMvc.perform(put("/api/v1/sessions/101/attendance/37").with(user("teacher1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"absent\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.effectiveStatus").value("absent"));
        mockMvc.perform(get("/api/v1/sessions/101/live").with(user("teacher1")))
                .andExpect(jsonPath("$.signed").value(36))
                .andExpect(jsonPath("$.pending").value(3))
                .andExpect(jsonPath("$.absent").value(1));

        mockMvc.perform(put("/api/v1/sessions/101/attendance/37").with(user("teacher1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"pending\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("pending"))
                .andExpect(jsonPath("$.effectiveStatus").value("pending"));
        mockMvc.perform(get("/api/v1/sessions/101/live").with(user("teacher1")))
                .andExpect(jsonPath("$.signed").value(36))
                .andExpect(jsonPath("$.pending").value(4))
                .andExpect(jsonPath("$.absent").value(0));
    }

    @Test
    void overrideOnAutoStudentRestoresAutoAfterRevoke() throws Exception {
        mockMvc.perform(put("/api/v1/sessions/101/attendance/1").with(user("teacher1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"absent\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("absent"))
                .andExpect(jsonPath("$.effectiveStatus").value("absent"));
        mockMvc.perform(get("/api/v1/sessions/101/live").with(user("teacher1")))
                .andExpect(jsonPath("$.signed").value(35))
                .andExpect(jsonPath("$.pending").value(4))
                .andExpect(jsonPath("$.absent").value(1));

        mockMvc.perform(put("/api/v1/sessions/101/attendance/1").with(user("teacher1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"pending\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.effectiveStatus").value("auto"));
        mockMvc.perform(get("/api/v1/sessions/101/live").with(user("teacher1")))
                .andExpect(jsonPath("$.signed").value(36))
                .andExpect(jsonPath("$.pending").value(4))
                .andExpect(jsonPath("$.absent").value(0));
        assertNotNull(jdbc.queryForObject(
                "SELECT MIN(ts) FROM t_sign WHERE curriculum_schedule_id = 101 AND student_id = 1", Object.class));
    }

    @Test
    void reviewRejectsInvalidInputAndEnforcesAccess() throws Exception {
        mockMvc.perform(get("/api/v1/sessions")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/sessions/101/live").with(user("teacher2")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/sessions").with(user("teacher2")))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(get("/api/v1/cameras/1/health").with(user("teacher2")))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/sessions/101/attendance/37").with(user("teacher1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"auto\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REVIEW_STATUS"));
        mockMvc.perform(put("/api/v1/sessions/101/attendance/37").with(user("teacher1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"present\",\"extra\":1}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/v1/sessions/101/attendance/999").with(user("teacher1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"present\"}"))
                .andExpect(status().isNotFound());

        jdbc.update("INSERT INTO t_class(id, label, lib_id) VALUES (2, '外班', 2)");
        jdbc.update("""
                INSERT INTO t_student(id, name, class_id, img_id, active)
                VALUES (41, 'OUTSIDE', 2, 'outside-041', TRUE)
                """);
        mockMvc.perform(put("/api/v1/sessions/101/attendance/41").with(user("teacher1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"present\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("STUDENT_NOT_IN_CLASS"));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM attendance_review WHERE student_id = 41", Integer.class));
    }

    @Test
    void minimal774StoresOnceAndKeepsMultipleDifferentSnapshots() throws Exception {
        String first = """
                {"msg_id":774,"data":{"img_id":"demo-037","camera_name":"CAM01",
                 "snap_path":"demo/037.jpg","trigger":"2026-12-23 08:30:00"}}
                """;
        MvcResult firstResult = mockMvc.perform(multipart("/receiver")
                        .param("key", PUSH_KEY).param("json", first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.stage").value("saved"))
                .andExpect(jsonPath("$.data.duplicate").value(false))
                .andExpect(jsonPath("$.data.signId").isNumber())
                .andReturn();
        long signId = objectMapper.readTree(firstResult.getResponse().getContentAsString())
                .path("data").path("signId").asLong();

        mockMvc.perform(multipart("/receiver").param("key", PUSH_KEY).param("json", first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stage").value("saved"))
                .andExpect(jsonPath("$.data.duplicate").value(true))
                .andExpect(jsonPath("$.data.signId").value(signId));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_sign WHERE curriculum_schedule_id = 101 AND student_id = 37", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM event_receipt", Integer.class));

        String secondSnapshot = first.replace("demo/037.jpg", "demo/037-second.jpg");
        mockMvc.perform(multipart("/receiver").param("key", PUSH_KEY).param("json", secondSnapshot))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stage").value("saved"))
                .andExpect(jsonPath("$.data.duplicate").value(false));
        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_sign WHERE curriculum_schedule_id = 101 AND student_id = 37", Integer.class));
        mockMvc.perform(get("/api/v1/sessions/101/live").with(user("teacher1")))
                .andExpect(jsonPath("$.signed").value(37))
                .andExpect(jsonPath("$.pending").value(3));
        mockMvc.perform(get("/api/v1/sessions/101/attendance").with(user("teacher1")))
                .andExpect(jsonPath("$[36].status").value("auto"))
                .andExpect(jsonPath("$[36].firstSeenAt").value("2026-12-23T08:30:00+08:00"));
    }

    @Test
    void receiverRejectsBadKeyUnknownCameraAndOutsideClassWithoutCredit() throws Exception {
        String valid = """
                {"msg_id":774,"data":{"img_id":"demo-038","camera_name":"CAM01",
                 "snap_id":"bad-key-snap","trigger":"2026-12-23 08:20:00"}}
                """;
        mockMvc.perform(multipart("/receiver").param("key", "wrong").param("json", valid))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_PUSH_KEY"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM event_receipt", Integer.class));

        String unknownCamera = valid.replace("CAM01", "CAM-DOES-NOT-EXIST");
        mockMvc.perform(multipart("/receiver").param("key", PUSH_KEY).param("json", unknownCamera))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stage").value("unmatched"))
                .andExpect(jsonPath("$.data.reasonCode").value("UNKNOWN_CAMERA"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM ingest_anomaly", Integer.class));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_sign WHERE student_id = 38", Integer.class));

        jdbc.update("INSERT INTO t_class(id, label, lib_id) VALUES (2, '外班', 2)");
        jdbc.update("""
                INSERT INTO t_student(id, name, class_id, img_id, active)
                VALUES (41, 'OUTSIDE', 2, 'outside-041', TRUE)
                """);
        String outside = valid.replace("demo-038", "outside-041").replace("bad-key-snap", "outside-snap");
        mockMvc.perform(multipart("/receiver").param("key", PUSH_KEY).param("json", outside))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stage").value("unmatched"))
                .andExpect(jsonPath("$.data.reasonCode").value("OUTSIDE_CLASS"));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_sign WHERE student_id = 41", Integer.class));
        assertEquals("unmatched", jdbc.queryForObject(
                "SELECT stage FROM event_receipt WHERE event_key = 'snap:outside-snap'", String.class));

        mockMvc.perform(multipart("/receiver").param("key", PUSH_KEY).param("json", "not-json"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void halfOpenBoundaryAndConflictNeverUseLastMatchWins() throws Exception {
        jdbc.update("""
                INSERT INTO t_curriculum_schedule(id, day, start_time, stop_time, course_id, teacher_id,
                                                  class_id, classroom_id)
                VALUES (102, ?, ?, ?, 1, 1, 1, 1)
                """, LocalDate.of(2026, 12, 23), LocalTime.of(8, 45), LocalTime.of(9, 30));

        String beforeBoundary = """
                {"msg_id":774,"data":{"img_id":"demo-037","camera_name":"CAM01","channel":1,
                 "snap_id":"boundary-before","trigger":"2026-12-23 08:44:59"}}
                """;
        String atBoundary = beforeBoundary.replace("boundary-before", "boundary-at")
                .replace("08:44:59", "08:45:00");
        mockMvc.perform(multipart("/receiver").param("key", PUSH_KEY).param("json", beforeBoundary))
                .andExpect(jsonPath("$.data.stage").value("saved"));
        mockMvc.perform(multipart("/receiver").param("key", PUSH_KEY).param("json", atBoundary))
                .andExpect(jsonPath("$.data.stage").value("saved"));

        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_sign WHERE student_id = 37 AND curriculum_schedule_id = 101", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_sign WHERE student_id = 37 AND curriculum_schedule_id = 102", Integer.class));

        jdbc.update("""
                INSERT INTO t_curriculum_schedule(id, day, start_time, stop_time, course_id, teacher_id,
                                                  class_id, classroom_id)
                VALUES (103, ?, ?, ?, 1, 1, 1, 1)
                """, LocalDate.of(2026, 12, 23), LocalTime.of(8, 30), LocalTime.of(9, 0));
        String conflict = """
                {"msg_id":774,"data":{"img_id":"demo-038","camera_name":"CAM01","channel":1,
                 "snap_id":"conflict-snap","trigger":"2026-12-23 08:35:00"}}
                """;
        mockMvc.perform(multipart("/receiver").param("key", PUSH_KEY).param("json", conflict))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stage").value("rejected"))
                .andExpect(jsonPath("$.data.reasonCode").value("SESSION_CONFLICT"));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_sign WHERE curriculum_schedule_id IN (101, 102, 103) AND student_id = 38",
                Integer.class));
        assertEquals("SESSION_CONFLICT", jdbc.queryForObject(
                "SELECT reason_code FROM event_receipt WHERE event_key = 'snap:conflict-snap'", String.class));
    }

    @Test
    void heartbeatAndVideoHealthAreIndependentAndHeartbeatUpdatesFrom775() throws Exception {
        ZoneId zone = ZoneId.of("Asia/Shanghai");
        String trigger = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                .format(clock.instant().atZone(zone));
        String heartbeat = "{\"msg_id\":775,\"data\":{\"device_id\":\"demo-edge-01\",\"trigger\":\""
                + trigger + "\"}}";
        mockMvc.perform(multipart("/receiver").param("key", PUSH_KEY).param("json", heartbeat))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stage").value("heartbeat"));

        mockMvc.perform(put("/internal/cameras/1/media")
                        .header("X-Internal-Token", INTERNAL_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"online\":false,\"fps\":0,\"previewUrl\":null}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/cameras/1/health").with(user("teacher1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.online").value(false))
                .andExpect(jsonPath("$.edgeOnline").value(true))
                .andExpect(jsonPath("$.serviceOnline").value(true))
                .andExpect(jsonPath("$.fps").value(0.0))
                .andExpect(jsonPath("$.lastHeartbeat").isNotEmpty())
                .andExpect(jsonPath("$.events[?(@.stage == 'heartbeat')].msgId").value(hasItem(775)));

        mockMvc.perform(get("/api/v1/sessions/101/live").with(user("teacher1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.online").value(false))
                .andExpect(jsonPath("$.previewUrl").value(nullValue()))
                .andExpect(jsonPath("$.lastSample.visible").value(34))
                .andExpect(jsonPath("$.signed").value(36));

        mockMvc.perform(put("/internal/cameras/1/media")
                        .header("X-Internal-Token", "wrong")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"online\":true,\"fps\":25,\"previewUrl\":\"/p.m3u8\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void samplesSegmentsAndOverlayAreValidatedAndRecomputed() throws Exception {
        String validSample = """
                {"sampledAt":"2026-12-23T08:20:00+08:00","visible":30,"assessable":20,"headsUp":10,
                 "boxes":[{"x":0.1,"y":0.2,"width":0.1,"height":0.2}]}
                """;
        mockMvc.perform(post("/internal/sessions/101/samples")
                        .header("X-Internal-Token", INTERNAL_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(validSample))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sampledAt").value("2026-12-23T08:20:00+08:00"));

        mockMvc.perform(get("/api/v1/sessions/101/live").with(user("teacher1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.samples", hasSize(3)))
                .andExpect(jsonPath("$.lastSample.sampledAt").value("2026-12-23T08:30:00+08:00"))
                .andExpect(jsonPath("$.overlay").value(nullValue()));

        String newest = """
                {"sampledAt":"2026-12-23T08:40:00+08:00","visible":34,"assessable":21,"headsUp":11,
                 "boxes":[{"x":0.1,"y":0.2,"width":0.1,"height":0.2}]}
                """;
        mockMvc.perform(post("/internal/sessions/101/samples")
                        .header("X-Internal-Token", INTERNAL_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(newest))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/sessions/101/live").with(user("teacher1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.samples", hasSize(4)))
                .andExpect(jsonPath("$.lastSample.sampledAt").value("2026-12-23T08:40:00+08:00"))
                .andExpect(jsonPath("$.overlay.sampledAt").value("2026-12-23T08:40:00+08:00"))
                .andExpect(jsonPath("$.overlay.boxes[0].x").value(0.1));

        String badCounts = validSample.replace("08:20:00", "08:21:00")
                .replace("\"headsUp\":10", "\"headsUp\":21");
        mockMvc.perform(post("/internal/sessions/101/samples")
                        .header("X-Internal-Token", INTERNAL_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(badCounts))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SAMPLE_COUNTS"));
        String badBox = validSample.replace("08:20:00", "08:22:00").replace("\"width\":0.1", "\"width\":0.95");
        mockMvc.perform(post("/internal/sessions/101/samples")
                        .header("X-Internal-Token", INTERNAL_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(badBox))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_BOX"));

        String segments = """
                [{"start":"08:00","end":"08:30","activity":"讲授"},
                 {"start":"08:30","end":"08:45","activity":"练习"}]
                """;
        mockMvc.perform(put("/internal/sessions/101/segments")
                        .header("X-Internal-Token", INTERNAL_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(segments))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].end").value("08:30"))
                .andExpect(jsonPath("$[1].start").value("08:30"));
        mockMvc.perform(get("/api/v1/sessions/101/report").with(user("teacher1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.segments[0].end").value("08:30"));

        String overlap = """
                [{"start":"08:00","end":"08:31","activity":"讲授"},
                 {"start":"08:30","end":"08:45","activity":"练习"}]
                """;
        mockMvc.perform(put("/internal/sessions/101/segments")
                        .header("X-Internal-Token", INTERNAL_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(overlap))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("OVERLAPPING_SEGMENTS"));
        mockMvc.perform(get("/api/v1/sessions/101/report").with(user("teacher1")))
                .andExpect(jsonPath("$.segments[0].end").value("08:30"));
    }

    @Test
    void mockSummaryAndNoSampleSessionKeepNullableFields() throws Exception {
        mockMvc.perform(post("/internal/sessions/101/summary")
                        .header("X-Internal-Token", INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionId").value(101))
                .andExpect(jsonPath("$.model").value("mock"))
                .andExpect(jsonPath("$.summary", containsString("78.1%")))
                .andExpect(jsonPath("$.summary", containsString("演示模式")));

        jdbc.update("""
                INSERT INTO t_curriculum_schedule(id, day, start_time, stop_time, course_id, teacher_id,
                                                  class_id, classroom_id)
                VALUES (104, ?, ?, ?, 1, 1, 1, 1)
                """, LocalDate.of(2026, 12, 23), LocalTime.of(10, 0), LocalTime.of(10, 45));
        mockMvc.perform(get("/api/v1/sessions/104/live").with(user("teacher1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastSample").value(nullValue()))
                .andExpect(jsonPath("$.samples", hasSize(0)))
                .andExpect(jsonPath("$.summary").value(nullValue()))
                .andExpect(jsonPath("$.overlay").value(nullValue()))
                .andExpect(jsonPath("$.online").value(true));
        mockMvc.perform(post("/internal/sessions/104/summary")
                        .header("X-Internal-Token", INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary").value(nullValue()));
    }

    @Test
    void existingDemoDatabaseIsNotSeededTwiceAndRestoresTransientDemoHealth() throws Exception {
        deviceHealthService.resetAll();
        demoDataInitializer.run(null);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM t_curriculum_schedule", Integer.class));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM app_user", Integer.class));
        assertEquals(40, jdbc.queryForObject("SELECT COUNT(*) FROM t_student", Integer.class));
        mockMvc.perform(get("/api/v1/sessions/101/live").with(user("teacher1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.online").value(true))
                .andExpect(jsonPath("$.signed").value(36));
        mockMvc.perform(get("/api/v1/cameras/1/health").with(user("teacher1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.online").value(true))
                .andExpect(jsonPath("$.edgeOnline").value(true));
    }

    @Test
    void sessionLoginCreatesAuthenticatedSessionAndRejectsBadPassword() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"teacher1\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"teacher1\",\"password\":\"Demo@12345\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("teacher1"))
                .andExpect(jsonPath("$.teacherId").value(1))
                .andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        assertNotNull(session);
        mockMvc.perform(get("/api/v1/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("teacher1"))
                .andExpect(jsonPath("$.teacherId").value(1));
        assertFalse(login.getResponse().getContentAsString().contains("password"));
    }

    @Test
    void corsAllowsLocalFrontendWithCredentialsButNotArbitraryOrigins() throws Exception {
        mockMvc.perform(options("/api/v1/sessions")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));

        mockMvc.perform(options("/api/v1/sessions")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());

        mockMvc.perform(options("/internal/sessions/101/samples")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }
}
