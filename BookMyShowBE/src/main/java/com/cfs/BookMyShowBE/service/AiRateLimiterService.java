package com.cfs.BookMyShowBE.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class AiRateLimiterService {

    private final int maxRequests;
    private final long windowSeconds;
    private final int maxUsers;
    private final long ttlMinutes;

    private static class UserRecord {
        final Deque<Instant> timestamps = new ArrayDeque<>();
        Instant lastAccessedAt;

        UserRecord(Instant now) {
            this.lastAccessedAt = now;
        }
    }

    // Access-ordered LinkedHashMap: least recently accessed user is at the beginning
    private final Map<Long, UserRecord> userRecords = new LinkedHashMap<>(16, 0.75f, true);

    @org.springframework.beans.factory.annotation.Autowired
    public AiRateLimiterService(
            @Value("${ai.assistant.rate-limit.max-requests:10}") int maxRequests,
            @Value("${ai.assistant.rate-limit.window-seconds:60}") long windowSeconds,
            @Value("${ai.assistant.rate-limit.max-users:1000}") int maxUsers,
            @Value("${ai.assistant.rate-limit.ttl-minutes:30}") long ttlMinutes) {
        this.maxRequests = maxRequests;
        this.windowSeconds = windowSeconds;
        this.maxUsers = Math.max(1, maxUsers);
        this.ttlMinutes = Math.max(1, ttlMinutes);
    }

    // Overload for testing with custom parameters
    public AiRateLimiterService(int maxRequests, long windowSeconds, int maxUsers) {
        this(maxRequests, windowSeconds, maxUsers, 30);
    }

    public synchronized void checkAndRecord(Long userId) {
        if (userId == null) {
            throw new IllegalArgumentException("Authenticated user ID is required");
        }

        Instant now = Instant.now();
        evictExpired(now);

        UserRecord record = userRecords.get(userId);
        if (record == null) {
            if (userRecords.size() >= maxUsers) {
                // Evict the eldest (least recently active) user
                Iterator<Long> it = userRecords.keySet().iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                }
            }
            record = new UserRecord(now);
            userRecords.put(userId, record);
        } else {
            record.lastAccessedAt = now;
        }

        Instant windowStart = now.minusSeconds(windowSeconds);
        Deque<Instant> timestamps = record.timestamps;
        while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(windowStart)) {
            timestamps.pollFirst();
        }

        if (timestamps.size() >= maxRequests) {
            throw new RateLimitExceededException(
                    "Rate limit exceeded: maximum " + maxRequests + " requests per " + windowSeconds + " seconds");
        }

        timestamps.addLast(now);
    }

    public synchronized void evictExpired(Instant now) {
        Iterator<Map.Entry<Long, UserRecord>> it = userRecords.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Long, UserRecord> entry = it.next();
            if (Duration.between(entry.getValue().lastAccessedAt, now).toMinutes() >= ttlMinutes) {
                it.remove();
            }
        }
    }

    public synchronized int getUserCount() {
        evictExpired(Instant.now());
        return userRecords.size();
    }

    public synchronized boolean containsUser(Long userId) {
        evictExpired(Instant.now());
        return userRecords.containsKey(userId);
    }

    public synchronized void resetUser(Long userId) {
        if (userId != null) {
            userRecords.remove(userId);
        }
    }

    public synchronized void clearAll() {
        userRecords.clear();
    }

    // Direct mutator for tests to simulate passage of time
    public synchronized void simulateUserLastAccess(Long userId, Instant pastTime) {
        UserRecord record = userRecords.get(userId);
        if (record != null) {
            record.lastAccessedAt = pastTime;
        }
    }
}
