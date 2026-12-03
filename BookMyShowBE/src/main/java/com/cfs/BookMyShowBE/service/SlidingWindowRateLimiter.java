package com.cfs.BookMyShowBE.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bounded, TTL-evicting sliding-window rate limiter keyed by {@code K}.
 */
public class SlidingWindowRateLimiter<K> {

    private final int maxRequests;
    private final long windowSeconds;
    private final int maxKeys;
    private final long ttlMinutes;

    private static final class EntryRecord {
        final Deque<Instant> timestamps = new ArrayDeque<>();
        Instant lastAccessedAt;

        EntryRecord(Instant now) {
            this.lastAccessedAt = now;
        }
    }

    private final Map<K, EntryRecord> records = new LinkedHashMap<>(16, 0.75f, true);

    public SlidingWindowRateLimiter(int maxRequests, long windowSeconds, int maxKeys, long ttlMinutes) {
        this.maxRequests = maxRequests;
        this.windowSeconds = windowSeconds;
        this.maxKeys = Math.max(1, maxKeys);
        this.ttlMinutes = Math.max(1, ttlMinutes);
    }

    public synchronized void checkAndRecord(K key, String exceededMessage) {
        if (key == null) {
            throw new IllegalArgumentException("Rate limit key is required");
        }

        Instant now = Instant.now();
        evictExpired(now);

        EntryRecord record = records.get(key);
        if (record == null) {
            if (records.size() >= maxKeys) {
                Iterator<K> it = records.keySet().iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                }
            }
            record = new EntryRecord(now);
            records.put(key, record);
        } else {
            record.lastAccessedAt = now;
        }

        Instant windowStart = now.minusSeconds(windowSeconds);
        Deque<Instant> timestamps = record.timestamps;
        while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(windowStart)) {
            timestamps.pollFirst();
        }

        if (timestamps.size() >= maxRequests) {
            throw new RateLimitExceededException(exceededMessage);
        }

        timestamps.addLast(now);
    }

    public synchronized void evictExpired(Instant now) {
        Iterator<Map.Entry<K, EntryRecord>> it = records.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<K, EntryRecord> entry = it.next();
            if (Duration.between(entry.getValue().lastAccessedAt, now).toMinutes() >= ttlMinutes) {
                it.remove();
            }
        }
    }

    public synchronized int size() {
        evictExpired(Instant.now());
        return records.size();
    }

    public synchronized boolean containsKey(K key) {
        evictExpired(Instant.now());
        return records.containsKey(key);
    }

    public synchronized void remove(K key) {
        if (key != null) {
            records.remove(key);
        }
    }

    public synchronized void clear() {
        records.clear();
    }

    public synchronized void simulateLastAccess(K key, Instant pastTime) {
        EntryRecord record = records.get(key);
        if (record != null) {
            record.lastAccessedAt = pastTime;
        }
    }
}
