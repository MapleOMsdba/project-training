package com.classlens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.classlens.integration.EdgeBackfillService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:classlens_edge;MODE=MySQL;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=DAY;DB_CLOSE_DELAY=-1",
        "app.edge.enabled=true",
        "app.edge.initial-lookback-minutes=600",
        "app.edge.reconcile-interval-ms=3600000",
        "app.edge.initial-delay-ms=3600000"
})
@AutoConfigureMockMvc
class EdgeIntegrationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final AtomicInteger LOGINS = new AtomicInteger();
    private static final AtomicInteger ALARM_QUERIES = new AtomicInteger();
    private static final AtomicBoolean INJECT_VENDOR_141 = new AtomicBoolean(false);
    private static HttpServer server;

    @DynamicPropertySource
    static void edgeProperties(DynamicPropertyRegistry registry) throws IOException {
        startServer();
        registry.add("app.edge.base-url", () -> "http://127.0.0.1:" + server.getAddress().getPort());
        registry.add("app.edge.username", () -> "edge-test");
        registry.add("app.edge.password", () -> "test-password");
    }

    private static synchronized void startServer() throws IOException {
        if (server != null) {
            return;
        }
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/json", EdgeIntegrationTest::handle);
        server.start();
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    private static void handle(HttpExchange exchange) throws IOException {
        JsonNode request = MAPPER.readTree(exchange.getRequestBody().readAllBytes());
        String msgId = request.path("msg_id").asText();
        if ("257".equals(msgId)) {
            int login = LOGINS.incrementAndGet();
            if (login == 2) {
                // The course tutorial treats login data as a plain session-id string.
                respond(exchange, 200, "{\"code\":0,\"msg\":\"\",\"data\":\"test-session-2\"}");
            } else {
                // The official PDF describes data.session_id as an object.
                respond(exchange, 200, "{\"code\":0,\"msg\":\"\",\"data\":{\"session_id\":\"test-session-"
                        + login + "\"}}");
            }
            return;
        }
        if ("1036".equals(msgId)) {
            String session = exchange.getRequestHeaders().getFirst("sessionid");
            if (session == null || !session.startsWith("test-session-")) {
                respond(exchange, 401, "{\"code\":-1,\"msg\":\"bad session\"}");
                return;
            }
            if (session.equals("test-session-1")) {
                // First failure mode: HTTP 401.
                respond(exchange, 401, "{\"code\":-1,\"msg\":\"simulated expired session\"}");
                return;
            }
            if (INJECT_VENDOR_141.compareAndSet(true, false)) {
                // Second failure mode confirmed by the course tutorial: business code -141.
                respond(exchange, 200, "{\"code\":-141,\"msg\":\"session expired\",\"data\":null}");
                return;
            }
            if (!session.equals("test-session-2") && !session.equals("test-session-3")) {
                respond(exchange, 401, "{\"code\":-1,\"msg\":\"unexpected session\"}");
                return;
            }
            ALARM_QUERIES.incrementAndGet();
            String record = "{\"camera_name\":\"CAM01\",\"channel\":1,\"img_id\":\"demo-037\","
                    + "\"snap_id\":\"backfill-snap-1\",\"snap_path\":\"record/backfill-1.jpg\","
                    + "\"trigger\":\"2026-12-23 08:30:00\",\"similarity\":97}";
            respond(exchange, 200, "{\"code\":0,\"msg\":\"\",\"data\":{\"record\":[" + record
                    + "],\"result_num\":1,\"total_num\":1}}");
            return;
        }
        respond(exchange, 400, "{\"code\":-1,\"msg\":\"unexpected msg_id\"}");
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @Autowired
    private EdgeBackfillService backfillService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void backfillHandlesHttp401AndVendor141LoginShapesAndSharesDedupeWithPush() throws Exception {
        assertTrue(backfillService.reconcileCamera(1L));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_sign WHERE curriculum_schedule_id = 101 AND student_id = 37", Integer.class));
        assertEquals("saved", jdbc.queryForObject(
                "SELECT stage FROM event_receipt WHERE event_key = 'snap:backfill-snap-1'", String.class));
        assertEquals("backfill", jdbc.queryForObject(
                "SELECT source FROM event_receipt WHERE event_key = 'snap:backfill-snap-1'", String.class));
        assertEquals(1036, jdbc.queryForObject(
                "SELECT msg_id FROM event_receipt WHERE event_key = 'snap:backfill-snap-1'", Integer.class));
        assertNotNull(jdbc.queryForObject(
                "SELECT window_end FROM edge_sync_cursor WHERE camera_id = 1 AND msg_id = 1036", Object.class));
        assertEquals(2, LOGINS.get(), "HTTP 401 must cause exactly one re-login and accept string-shaped login data");
        assertEquals(1, ALARM_QUERIES.get());

        String pushSameSnapshot = """
                {"msg_id":774,"data":{"img_id":"demo-037","camera_name":"CAM01","channel":1,
                 "snap_id":"backfill-snap-1","snap_path":"record/backfill-1.jpg",
                 "trigger":"2026-12-23 08:30:00"}}
                """;
        mockMvc.perform(multipart("/receiver").param("key", "change-me-demo-key").param("json", pushSameSnapshot))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stage").value("saved"))
                .andExpect(jsonPath("$.data.duplicate").value(true));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_sign WHERE curriculum_schedule_id = 101 AND student_id = 37", Integer.class));

        INJECT_VENDOR_141.set(true);
        assertTrue(backfillService.reconcileCamera(1L));
        assertEquals(3, LOGINS.get(), "vendor -141 must trigger one re-login");
        assertEquals(2, ALARM_QUERIES.get());
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_sign WHERE curriculum_schedule_id = 101 AND student_id = 37", Integer.class));

        assertTrue(backfillService.reconcileCamera(1L));
        assertEquals(3, LOGINS.get(), "a still-valid session must be reused");
        assertEquals(3, ALARM_QUERIES.get());
    }
}
