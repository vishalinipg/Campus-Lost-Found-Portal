package com.example.campus_lost_and_found_backend.security;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class LoginRateLimiter {

    private static final int MAX_ATTEMPTS = 12;
    private static final long WINDOW_SECONDS = 300;
    private static final int MAX_TRACKED_KEYS = 5000;

    private final ConcurrentHashMap<String, Deque<Long>> attempts = new ConcurrentHashMap<>();

    public boolean isBlocked(String key) {
        return isBlocked(key, MAX_ATTEMPTS, WINDOW_SECONDS);
    }

    public boolean isBlocked(String key, int maxAttempts, long windowSeconds) {
        if (key == null || key.isBlank()) return false;
        Deque<Long> q = attempts.get(key.toLowerCase());
        if (q == null) return false;
        long cutoff = Instant.now().getEpochSecond() - windowSeconds;
        synchronized (q) {
            while (!q.isEmpty() && q.peekFirst() < cutoff) {
                q.pollFirst();
            }
            return q.size() >= maxAttempts;
        }
    }

    public void recordFailure(String key) {
        recordAttempt(key, WINDOW_SECONDS);
    }

    public void recordAttempt(String key, long windowSeconds) {
        if (key == null || key.isBlank()) return;
        long now = Instant.now().getEpochSecond();
        if (attempts.size() > MAX_TRACKED_KEYS) {
            long staleCutoff = now - Math.max(windowSeconds, WINDOW_SECONDS);
            attempts.entrySet().removeIf(e -> {
                Deque<Long> dq = e.getValue();
                synchronized (dq) {
                    return dq.isEmpty() || dq.peekLast() < staleCutoff;
                }
            });
        }
        Deque<Long> q = attempts.computeIfAbsent(key.toLowerCase(), k -> new ArrayDeque<>());
        synchronized (q) {
            long cutoff = now - windowSeconds;
            while (!q.isEmpty() && q.peekFirst() < cutoff) {
                q.pollFirst();
            }
            q.addLast(now);
        }
    }

    public void reset(String key) {
        if (key != null) attempts.remove(key.toLowerCase());
    }
}
