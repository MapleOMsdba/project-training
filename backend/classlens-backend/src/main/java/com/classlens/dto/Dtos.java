package com.classlens.dto;

import java.util.List;

/**
 * Public API DTOs intentionally mirror ClassLens.openapi.yaml v0.2.
 * Internal DTOs used by /internal routes are also kept here for the standalone build.
 */
public final class Dtos {

    private Dtos() {
    }

    public record ErrorResponse(String code, String message) {
    }

    public record SessionSummary(
            long sessionId,
            String course,
            String room,
            String startsAt,
            String endsAt,
            String mode,
            Long cameraId
    ) {
    }

    public record Sample(String sampledAt, int visible, int assessable, int headsUp) {
    }

    public record Segment(String start, String end, String activity) {
    }

    public record Box(double x, double y, double width, double height) {
    }

    public record Overlay(String sampledAt, List<Box> boxes) {
    }

    public record LiveResponse(
            long sessionId,
            int expected,
            int signed,
            int pending,
            boolean online,
            Sample lastSample,
            String previewUrl,
            String summary,
            int absent,
            List<Sample> samples,
            List<Segment> segments,
            Overlay overlay
    ) {
    }

    public record ReportResponse(
            long sessionId,
            int expected,
            int signed,
            int pending,
            List<Sample> samples,
            List<Segment> segments,
            String summary,
            int absent
    ) {
    }

    public record AttendanceItem(long studentId, String label, String status, String firstSeenAt) {
    }

    public record ReviewRequest(String status) {
    }

    public record ReviewResponse(long studentId, String status, String effectiveStatus) {
    }

    public record TimelineEvent(String at, int msgId, String stage) {
    }

    public record DeviceResponse(
            long cameraId,
            String label,
            boolean online,
            boolean edgeOnline,
            boolean serviceOnline,
            String lastHeartbeat,
            double fps,
            List<TimelineEvent> events
    ) {
    }

    public record LoginRequest(String username, String password) {
    }

    public record MeResponse(String username, String displayName, Long teacherId, String role) {
    }

    public record SampleIngestRequest(
            String sampledAt,
            Integer visible,
            Integer assessable,
            Integer headsUp,
            List<Box> boxes
    ) {
    }

    public record MediaUpdateRequest(Boolean online, Double fps, String previewUrl) {
    }

    public record SummaryResponse(long sessionId, String summary, String model, String generatedAt) {
    }
}
