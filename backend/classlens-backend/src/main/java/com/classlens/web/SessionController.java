package com.classlens.web;

import com.classlens.dto.Dtos;
import com.classlens.service.AttendanceService;
import com.classlens.service.ReportService;
import com.classlens.service.SessionService;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class SessionController {

    private final SessionService sessionService;
    private final AttendanceService attendanceService;
    private final ReportService reportService;

    public SessionController(
            SessionService sessionService,
            AttendanceService attendanceService,
            ReportService reportService
    ) {
        this.sessionService = sessionService;
        this.attendanceService = attendanceService;
        this.reportService = reportService;
    }

    @GetMapping("/sessions")
    public List<Dtos.SessionSummary> sessions(Authentication authentication) {
        return sessionService.listSessions(authentication.getName());
    }

    @GetMapping("/sessions/{sessionId}/live")
    public Dtos.LiveResponse live(@PathVariable long sessionId, Authentication authentication) {
        return reportService.live(sessionId, authentication.getName());
    }

    @GetMapping("/sessions/{sessionId}/attendance")
    public List<Dtos.AttendanceItem> attendance(@PathVariable long sessionId, Authentication authentication) {
        return attendanceService.getRoster(sessionId, authentication.getName());
    }

    @PutMapping("/sessions/{sessionId}/attendance/{studentId}")
    public Dtos.ReviewResponse review(
            @PathVariable long sessionId,
            @PathVariable long studentId,
            @RequestBody Dtos.ReviewRequest request,
            Authentication authentication
    ) {
        return attendanceService.review(
                sessionId,
                studentId,
                request == null ? null : request.status(),
                authentication.getName()
        );
    }

    @GetMapping("/sessions/{sessionId}/report")
    public Dtos.ReportResponse report(@PathVariable long sessionId, Authentication authentication) {
        return reportService.report(sessionId, authentication.getName());
    }
}
