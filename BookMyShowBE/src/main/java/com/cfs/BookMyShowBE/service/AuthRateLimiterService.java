package com.cfs.BookMyShowBE.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Locale;

/**
 * Sliding-window rate limiter protecting authentication endpoints against brute-force attempts.
 */
@Service
public class AuthRateLimiterService {

    private final int maxRequests;
    private final long windowSeconds;
    private final SlidingWindowRateLimiter<String> limiter;

    @Autowired
    public AuthRateLimiterService(
            @Value("${auth.rate-limit.max-requests:10}") int maxRequests,
            @Value("${auth.rate-limit.window-seconds:60}") long windowSeconds,
            @Value("${auth.rate-limit.max-keys:5000}") int maxKeys,
            @Value("${auth.rate-limit.ttl-minutes:30}") long ttlMinutes) {
        this.maxRequests = maxRequests;
        this.windowSeconds = windowSeconds;
        this.limiter = new SlidingWindowRateLimiter<>(maxRequests, windowSeconds, maxKeys, ttlMinutes);
    }

    public void checkLogin(String clientIp, String email) {
        String msg = "Too many login attempts. Maximum " + maxRequests + " requests per " + windowSeconds + " seconds.";
        limiter.checkAndRecord("login:ip:" + normalizeIp(clientIp), msg);
        if (email != null && !email.isBlank()) {
            limiter.checkAndRecord("login:email:" + email.trim().toLowerCase(Locale.ROOT), msg);
        }
    }

    public void checkRegister(String clientIp) {
        String msg = "Too many registration attempts. Maximum " + maxRequests + " requests per " + windowSeconds + " seconds.";
        limiter.checkAndRecord("register:ip:" + normalizeIp(clientIp), msg);
    }

    public void clearAll() {
        limiter.clear();
    }

    private String normalizeIp(String clientIp) {
        return (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
    }
}
