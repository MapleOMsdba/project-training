package com.classlens.service;

import com.classlens.common.ApiException;
import com.classlens.dto.Dtos;
import com.classlens.model.SessionRow;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReportService {

    private final SessionService sessionService;
    private final AttendanceService attendanceService;
    private final ObservationService observationService;
    private final DeviceHealthService deviceHealthService;
    private final CameraService cameraService;

    public ReportService(
            SessionService sessionService,
            AttendanceService attendanceService,
            ObservationService observationService,
            DeviceHealthService deviceHealthService,
            CameraService cameraService
    ) {
        this.sessionService = sessionService;
        this.attendanceService = attendanceService;
        this.observationService = observationService;
        this.deviceHealthService = deviceHealthService;
        this.cameraService = cameraService;
    }

    @Transactional(readOnly = true)
    public Dtos.LiveResponse live(long sessionId, String username) {
        SessionRow session = sessionService.requireOwned(sessionId, username);
        List<Dtos.AttendanceItem> roster = attendanceService.loadRoster(session);
        AttendanceService.Stats stats = attendanceService.stats(roster);
        List<Dtos.Sample> samples = observationService.listSamples(session);
        List<Dtos.Segment> segments = observationService.listSegments(session);
        Dtos.Sample lastSample = samples.isEmpty() ? null : samples.get(samples.size() - 1);
        boolean online = session.cameraId() != null && deviceHealthService.isOnline(session.cameraId());
        String previewUrl = online ? deviceHealthService.previewUrl(session.cameraId()) : null;
        Dtos.Overlay overlay = observationService.getOverlay(session, lastSample, online);
        return new Dtos.LiveResponse(
                session.id(),
                stats.expected(),
                stats.signed(),
                stats.pending(),
                online,
                lastSample,
                previewUrl,
                observationService.getSummary(session),
                stats.absent(),
                samples,
                segments,
                overlay
        );
    }

    @Transactional(readOnly = true)
    public Dtos.ReportResponse report(long sessionId, String username) {
        SessionRow session = sessionService.requireOwned(sessionId, username);
        List<Dtos.AttendanceItem> roster = attendanceService.loadRoster(session);
        AttendanceService.Stats stats = attendanceService.stats(roster);
        return new Dtos.ReportResponse(
                session.id(),
                stats.expected(),
                stats.signed(),
                stats.pending(),
                observationService.listSamples(session),
                observationService.listSegments(session),
                observationService.getSummary(session),
                stats.absent()
        );
    }

    @Transactional(readOnly = true)
    public Dtos.DeviceResponse cameraHealth(long cameraId, String username) {
        long teacherId = sessionService.teacherIdForUsername(username);
        CameraService.CameraRow camera = cameraService.findById(cameraId);
        if (camera == null) {
            throw ApiException.notFound("CAMERA_NOT_FOUND", "摄像头不存在");
        }
        if (!cameraService.isVisibleToTeacher(cameraId, teacherId)) {
            throw ApiException.forbidden("CAMERA_NOT_VISIBLE", "当前教师不能查看该摄像头");
        }
        return deviceHealthService.toResponse(camera);
    }
}
