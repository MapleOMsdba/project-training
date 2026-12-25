package com.classlens.service;

import com.classlens.common.TimeUtil;
import com.classlens.config.AppProperties;
import com.classlens.dto.Dtos;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

/**
 * Short-lived device health/timeline state. This is intentionally in-memory:
 * a restart loses transient heartbeat/fps/timeline data, never persisted attendance.
 */
@Service
public class DeviceHealthService {

    private static final int MAX_EVENTS = 200;

    public record StoredEvent(Instant at, int msgId, String stage) {
    }

    private static final class State {
        private volatile boolean online;
        private volatile double fps;
        private volatile String previewUrl;
        private volatile Instant lastHeartbeat;
        private final Deque<StoredEvent> events = new ArrayDeque<>();
    }

    private final ConcurrentHashMap<Long, State> states = new ConcurrentHashMap<>();
    private final AppProperties properties;
    private final Clock clock;

    public DeviceHealthService(AppProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    private State state(long cameraId) {
        return states.computeIfAbsent(cameraId, ignored -> new State());
    }

    public void updateMedia(long cameraId, boolean online, double fps, String previewUrl) {
        State state = state(cameraId);
        synchronized (state) {
            state.online = online;
            state.fps = fps;
            state.previewUrl = online ? previewUrl : null;
        }
    }

    public void recordHeartbeat(long cameraId, Instant at) {
        State state = state(cameraId);
        synchronized (state) {
            state.lastHeartbeat = at;
            append(state, at, 775, "heartbeat");
        }
    }

    public void recordEvent(long cameraId, int msgId, String stage) {
        recordEvent(cameraId, msgId, stage, clock.instant());
    }

    public void recordEvent(long cameraId, int msgId, String stage, Instant at) {
        State state = state(cameraId);
        synchronized (state) {
            append(state, at, msgId, stage);
        }
    }

    private void append(State state, Instant at, int msgId, String stage) {
        if (state.events.size() >= MAX_EVENTS) {
            state.events.removeFirst();
        }
        state.events.addLast(new StoredEvent(at, msgId, stage));
    }

    public boolean isOnline(long cameraId) {
        State state = states.get(cameraId);
        return state != null && state.online;
    }

    /**
     * Clears transient health state. Used by tests and by explicit demo resets;
     * no persisted attendance is affected.
     */
    public void resetAll() {
        states.clear();
    }

    public boolean isEdgeOnline(long cameraId) {
        State state = states.get(cameraId);
        if (state == null || state.lastHeartbeat == null) {
            return false;
        }
        Instant cutoff = clock.instant().minus(Duration.ofSeconds(properties.getHeartbeatTtlSeconds()));
        return !state.lastHeartbeat.isBefore(cutoff);
    }

    public String previewUrl(long cameraId) {
        State state = states.get(cameraId);
        if (state == null || !state.online) {
            return null;
        }
        return state.previewUrl;
    }

    public Dtos.DeviceResponse toResponse(CameraService.CameraRow camera) {
        State state = state(camera.id());
        boolean online;
        double fps;
        Instant lastHeartbeat;
        List<StoredEvent> events;
        synchronized (state) {
            online = state.online;
            fps = state.fps;
            lastHeartbeat = state.lastHeartbeat;
            events = new ArrayList<>(state.events);
        }
        ZoneId zone = ZoneId.of(camera.zone());
        String heartbeat = lastHeartbeat == null ? null : TimeUtil.iso(lastHeartbeat, zone);
        List<Dtos.TimelineEvent> timeline = events.stream()
                .map(event -> new Dtos.TimelineEvent(TimeUtil.iso(event.at(), zone), event.msgId(), event.stage()))
                .toList();
        return new Dtos.DeviceResponse(
                camera.id(),
                camera.cameraName(),
                online,
                isEdgeOnline(camera.id()),
                true,
                heartbeat,
                fps,
                timeline
        );
    }
}
