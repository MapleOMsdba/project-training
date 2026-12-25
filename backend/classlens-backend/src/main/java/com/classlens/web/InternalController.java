package com.classlens.web;

import com.classlens.common.ApiException;
import com.classlens.common.TimeUtil;
import com.classlens.config.AppProperties;
import com.classlens.dto.Dtos;
import com.classlens.service.CameraService;
import com.classlens.service.DeviceHealthService;
import com.classlens.service.ObservationService;
import com.classlens.service.SummaryService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Small service integration surface for BE04/BE05/BE06. These endpoints are not
 * added to the public OpenAPI contract; they require the service token header.
 */
@RestController
@RequestMapping("/internal")
public class InternalController {

    private final ObservationService observationService;
    private final SummaryService summaryService;
    private final DeviceHealthService deviceHealthService;
    private final CameraService cameraService;
    private final AppProperties properties;

    public InternalController(
            ObservationService observationService,
            SummaryService summaryService,
            DeviceHealthService deviceHealthService,
            CameraService cameraService,
            AppProperties properties
    ) {
        this.observationService = observationService;
        this.summaryService = summaryService;
        this.deviceHealthService = deviceHealthService;
        this.cameraService = cameraService;
        this.properties = properties;
    }

    private void requireInternalToken(String token) {
        if (!TimeUtil.constantTimeEquals(token, properties.getInternalToken())) {
            throw ApiException.unauthorized("INVALID_INTERNAL_TOKEN", "内部服务令牌无效");
        }
    }

    @PostMapping("/sessions/{sessionId}/samples")
    public Dtos.Sample ingestSample(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @PathVariable long sessionId,
            @RequestBody Dtos.SampleIngestRequest request
    ) {
        requireInternalToken(token);
        return observationService.ingestSample(sessionId, request);
    }

    @PutMapping("/sessions/{sessionId}/segments")
    public List<Dtos.Segment> replaceSegments(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @PathVariable long sessionId,
            @RequestBody List<Dtos.Segment> segments
    ) {
        requireInternalToken(token);
        return observationService.replaceSegments(sessionId, segments);
    }

    @PostMapping("/sessions/{sessionId}/summary")
    public Dtos.SummaryResponse generateSummary(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @PathVariable long sessionId
    ) {
        requireInternalToken(token);
        return summaryService.generateMock(sessionId);
    }

    @PutMapping("/cameras/{cameraId}/media")
    public Map<String, Object> updateMedia(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @PathVariable long cameraId,
            @RequestBody Dtos.MediaUpdateRequest request
    ) {
        requireInternalToken(token);
        if (cameraService.findById(cameraId) == null) {
            throw ApiException.notFound("CAMERA_NOT_FOUND", "摄像头不存在");
        }
        if (request == null || request.online() == null || request.fps() == null
                || !Double.isFinite(request.fps()) || request.fps() < 0) {
            throw ApiException.badRequest("INVALID_MEDIA_STATE", "online 与 fps(>=0) 必填");
        }
        deviceHealthService.updateMedia(cameraId, request.online(), request.fps(), request.previewUrl());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("cameraId", cameraId);
        result.put("online", request.online());
        result.put("fps", request.fps());
        result.put("accepted", true);
        return result;
    }
}
