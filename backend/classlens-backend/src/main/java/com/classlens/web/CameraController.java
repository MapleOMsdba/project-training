package com.classlens.web;

import com.classlens.dto.Dtos;
import com.classlens.service.ReportService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cameras")
public class CameraController {

    private final ReportService reportService;

    public CameraController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping("/{cameraId}/health")
    public Dtos.DeviceResponse health(@PathVariable long cameraId, Authentication authentication) {
        return reportService.cameraHealth(cameraId, authentication.getName());
    }
}
