package com.classlens.web;

import com.classlens.common.ApiException;
import com.classlens.common.TimeUtil;
import com.classlens.config.AppProperties;
import com.classlens.service.ReceiverIngestService;
import com.classlens.service.ReceiverIngestService.ReceiveResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartHttpServletRequest;

/**
 * Original SenseNebula HTTP push receiver. It intentionally lives outside /api/v1
 * and uses the vendor's device key/form protocol rather than the browser session.
 */
@RestController
public class ReceiverController {

    private static final long MAX_RAW_JSON_BYTES = 12L * 1024 * 1024;

    private final ReceiverIngestService receiverIngestService;
    private final AppProperties properties;
    private final ObjectMapper objectMapper;

    public ReceiverController(
            ReceiverIngestService receiverIngestService,
            AppProperties properties,
            ObjectMapper objectMapper
    ) {
        this.receiverIngestService = receiverIngestService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/receiver")
    public ResponseEntity<Map<String, Object>> receive(HttpServletRequest request) throws IOException {
        String key = null;
        String json = null;
        String contentType = request.getContentType();
        String normalizedType = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);

        if (normalizedType.startsWith("multipart/")) {
            if (request instanceof MultipartHttpServletRequest multipart) {
                key = multipart.getParameter("key");
                json = multipart.getParameter("json");
            }
            if (key == null) {
                key = request.getParameter("key");
            }
            if (json == null) {
                json = request.getParameter("json");
            }
        } else if (normalizedType.contains("application/json")) {
            if (request.getContentLengthLong() > MAX_RAW_JSON_BYTES) {
                throw ApiException.badRequest("PUSH_TOO_LARGE", "回调请求体过大");
            }
            byte[] body = request.getInputStream().readNBytes((int) MAX_RAW_JSON_BYTES + 1);
            if (body.length > MAX_RAW_JSON_BYTES) {
                throw ApiException.badRequest("PUSH_TOO_LARGE", "回调请求体过大");
            }
            JsonNode root;
            try {
                root = objectMapper.readTree(body);
            } catch (JsonProcessingException exception) {
                throw ApiException.badRequest("INVALID_PUSH_BODY", "回调请求体不是合法 JSON");
            }
            if (root == null || !root.isObject()) {
                throw ApiException.badRequest("INVALID_PUSH_BODY", "回调请求体必须是 JSON 对象");
            }
            JsonNode keyNode = root.get("key");
            key = keyNode == null || keyNode.isNull() ? null : keyNode.asText();
            JsonNode embedded = root.get("json");
            if (embedded != null && !embedded.isNull()) {
                json = embedded.isTextual() ? embedded.asText() : embedded.toString();
            } else {
                ObjectNode copy = ((ObjectNode) root).deepCopy();
                copy.remove("key");
                json = copy.toString();
            }
        } else {
            key = request.getParameter("key");
            json = request.getParameter("json");
        }

        if (key == null || key.isBlank() || !TimeUtil.constantTimeEquals(key, properties.getPushKey())) {
            throw ApiException.unauthorized("INVALID_PUSH_KEY", "回调 key 校验失败");
        }
        if (json == null || json.isBlank()) {
            throw ApiException.badRequest("MISSING_PUSH_JSON", "缺少回调 json 字段");
        }

        ReceiveResult result = receiverIngestService.receivePush(json);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("stage", result.stage());
        data.put("signId", result.signId());
        data.put("duplicate", result.duplicate());
        data.put("reasonCode", result.reasonCode());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", 0);
        body.put("message", "ok");
        body.put("data", data);
        return ResponseEntity.ok(body);
    }
}
