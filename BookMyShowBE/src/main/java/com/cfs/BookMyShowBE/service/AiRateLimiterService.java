package com.cfs.BookMyShowBE.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
public class AiRateLimiterService {

    private final int maxRequests;
    private final long windowSeconds;
    private final SlidingWindowRateLimiter<Long> limiter;

    @Autowired
    public AiRateLimiterService(
            @Value("${ai.assistant.rate-limit.max-requests:10}") int maxRequests,
            @Value("${ai.assistant.rate-limit.window-seconds:60}") long windowSeconds,
            @Value("${ai.assistant.rate-limit.max-users:1000}") int maxUsers,
            @Value("${ai.assistant.rate-limit.ttl-minutes:30}") long ttlMinutes) {
        this.maxRequests = maxRequests;
        this.windowSeconds = windowSeconds;
        this.limiter = new SlidingWindowRateLimiter<>(maxRequests, windowSeconds, maxUsers, ttlMinutes);
    }

    // Overload for testing with custom parameters
    public AiRateLimiterService(int maxRequests, long windowSeconds, int maxUsers) {
        this(maxRequests, windowSeconds, maxUsers, 30);
    }

    public void checkAndRecord(Long userId) {
        if (userId == null) {
            throw new IllegalArgumentException("Authenticated user ID is required");
        }
        limiter.checkAndRecord(userId,
                "Rate limit exceeded: maximum " + maxRequests + " requests per " + windowSeconds + " seconds");
    }

    public void evictExpired(Instant now) {
        limiter.evictExpired(now);
    }

    public int getUserCount() {
        return limiter.size();
    }

    public boolean containsUser(Long userId) {
        return limiter.containsKey(userId);
    }

    public void resetUser(Long userId) {
        limiter.remove(userId);
    }

    public void clearAll() {
        limiter.clear();
    }

    // Direct mutator for tests to simulate passage of time
    public void simulateUserLastAccess(Long userId, Instant pastTime) {
        limiter.simulateLastAccess(userId, pastTime);
    }
}
