package com.classlens.integration;

import com.classlens.config.AppProperties;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Small SenseNebula AIE client. Only endpoints verified from the supplied
 * reference are implemented: 257 login, 1036 alarm query. No guessed endpoints.
 */
@Component
public class SenseNebulaClient {

    private static final DateTimeFormatter VENDOR_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public static class EdgeApiException extends RuntimeException {
        private final int vendorCode;

        public EdgeApiException(int vendorCode, String message) {
            super("SenseNebula code " + vendorCode + ": " + message);
            this.vendorCode = vendorCode;
        }

        public int getVendorCode() {
            return vendorCode;
        }
    }

    public static class EdgeUnauthorizedException extends RuntimeException {
        public EdgeUnauthorizedException(String message) {
            super(message);
        }
    }

    public static class EdgeTransportException extends RuntimeException {
        public EdgeTransportException(String message) {
            super(message);
        }

        public EdgeTransportException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final AppProperties properties;
    private final RestClient restClient;

    public SenseNebulaClient(AppProperties properties) {
        this.properties = properties;
        AppProperties.Edge edge = properties.getEdge();
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(100, edge.getConnectTimeoutMs())))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(Math.max(100, edge.getReadTimeoutMs())));
        String baseUrl = edge.getBaseUrl() == null ? "http://127.0.0.1:8081" : edge.getBaseUrl().replaceAll("/+$", "");
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    public String login() {
        AppProperties.Edge edge = properties.getEdge();
        if (edge.getUsername() == null || edge.getUsername().isBlank()
                || edge.getPassword() == null || edge.getPassword().isBlank()) {
            throw new EdgeApiException(-1, "edge.username/edge.password are not configured");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("msg_id", "257");
        body.put("user_name", edge.getUsername());
        body.put("user_pwd", edge.getPassword());
        JsonNode response = post(body, null);
        JsonNode data = requireSuccess(response).path("data");
        // PDF 2.1 describes data as {"session_id": "..."}; the course tutorial
        // treats data as the id string itself. Accept both real-world variants.
        String sessionId = data.isTextual() ? data.asText("") : data.path("session_id").asText("");
        if (sessionId.isBlank()) {
            throw new EdgeApiException(-1, "login response did not contain data.session_id");
        }
        return sessionId;
    }

    /**
     * msg_id 1036 returns alarm records that include the matched img_id.
     * msg_id 1037/1046 intentionally have no method here because they lack identity.
     */
    public JsonNode queryAlarms(
            String sessionId,
            int channel,
            LocalDateTime startTime,
            LocalDateTime stopTime,
            int startNo,
            int queryLength
    ) {
        if (startNo < 1 || queryLength < 1 || queryLength > 50) {
            throw new IllegalArgumentException("1036 requires start_no >= 1 and 1 <= qry_len <= 50");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("msg_id", "1036");
        body.put("channel", channel);
        body.put("start_time", VENDOR_TIME.format(startTime));
        body.put("stop_time", VENDOR_TIME.format(stopTime));
        body.put("start_no", startNo);
        body.put("qry_len", queryLength);
        return requireSuccess(post(body, sessionId)).path("data");
    }

    private JsonNode post(Map<String, Object> body, String sessionId) {
        try {
            ResponseEntity<JsonNode> response = restClient.post()
                    .uri("/api/json")
                    .contentType(MediaType.APPLICATION_JSON)
                    .headers(headers -> {
                        if (sessionId != null) {
                            headers.set("sessionid", sessionId);
                        }
                    })
                    .body(body)
                    .retrieve()
                    .toEntity(JsonNode.class);
            JsonNode bodyNode = response.getBody();
            if (bodyNode == null || !bodyNode.isObject()) {
                throw new EdgeTransportException("SenseNebula returned a non-object response");
            }
            return bodyNode;
        } catch (HttpClientErrorException exception) {
            int status = exception.getStatusCode().value();
            if (status == 401 || status == 403) {
                throw new EdgeUnauthorizedException("SenseNebula session or authorization rejected (HTTP " + status + ")");
            }
            throw new EdgeTransportException("SenseNebula HTTP client error " + status, exception);
        } catch (ResourceAccessException exception) {
            throw new EdgeTransportException("SenseNebula connection/timeout", exception);
        } catch (RestClientException exception) {
            throw new EdgeTransportException("SenseNebula transport error", exception);
        }
    }

    private JsonNode requireSuccess(JsonNode response) {
        int code = response.path("code").asInt(-1);
        if (code == -141) {
            // Confirmed by the course Java-SpringBoot backend tutorial: -141
            // means the SenseNebula session expired. Let the session manager
            // invalidate only this session and retry the operation once.
            throw new EdgeUnauthorizedException("SenseNebula session expired (code -141)");
        }
        if (code != 0) {
            throw new EdgeApiException(code, response.path("msg").asText(""));
        }
        return response;
    }
}
