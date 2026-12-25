package com.classlens.integration;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Function;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Component;

/**
 * One single-flight session per edge node/account. The vendor expires idle
 * sessions after 30 minutes and locks after repeated password failures, so
 * login errors are never retried here.
 */
@Component
public class EdgeSessionManager {

    private static final Duration SAFE_IDLE = Duration.ofMinutes(29);

    private record Session(String id, Instant lastUsed) {
    }

    private final SenseNebulaClient client;
    private final Clock clock;
    private final ReentrantLock lock = new ReentrantLock();
    private volatile Session session;

    public EdgeSessionManager(SenseNebulaClient client, Clock clock) {
        this.client = client;
        this.clock = clock;
    }

    public String sessionId() {
        lock.lock();
        try {
            Instant now = clock.instant();
            if (session == null || !now.isBefore(session.lastUsed().plus(SAFE_IDLE))) {
                session = new Session(client.login(), now);
            }
            return session.id();
        } finally {
            lock.unlock();
        }
    }

    private void touch(String sessionId) {
        lock.lock();
        try {
            if (session != null && session.id().equals(sessionId)) {
                session = new Session(sessionId, clock.instant());
            }
        } finally {
            lock.unlock();
        }
    }

    private void invalidateIfCurrent(String sessionId) {
        lock.lock();
        try {
            if (session != null && session.id().equals(sessionId)) {
                session = null;
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Retries at most once after an explicit session rejection. Concurrent
     * callers that saw the same old session cannot invalidate a newer session.
     */
    public <T> T executeWithSession(Function<String, T> operation) {
        String oldSession = sessionId();
        try {
            T result = operation.apply(oldSession);
            touch(oldSession);
            return result;
        } catch (SenseNebulaClient.EdgeUnauthorizedException rejected) {
            invalidateIfCurrent(oldSession);
            String newSession = sessionId();
            T result = operation.apply(newSession);
            touch(newSession);
            return result;
        }
    }
}
