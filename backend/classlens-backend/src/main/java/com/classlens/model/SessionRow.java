package com.classlens.model;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

public record SessionRow(
        long id,
        LocalDate day,
        LocalTime startTime,
        LocalTime stopTime,
        long courseId,
        long teacherId,
        long classId,
        long classroomId,
        String courseLabel,
        String roomLabel,
        String zone,
        Long cameraId,
        String mode
) {
    public Instant startsAtInstant() {
        return ZonedDateTime.of(day, startTime, ZoneId.of(zone)).toInstant();
    }

    public Instant endsAtInstant() {
        return ZonedDateTime.of(day, stopTime, ZoneId.of(zone)).toInstant();
    }

    public ZoneId zoneId() {
        return ZoneId.of(zone);
    }
}
