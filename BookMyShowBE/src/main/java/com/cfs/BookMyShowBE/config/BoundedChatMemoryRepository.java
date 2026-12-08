package com.cfs.BookMyShowBE.config;

import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.messages.Message;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

public class BoundedChatMemoryRepository implements ChatMemoryRepository {

    private final int maxConversations;
    private final long ttlMinutes;
    private final Map<String, ConversationRecord> store;

    public static class ConversationRecord {
        private final List<Message> messages;
        private Instant lastAccessedAt;

        public ConversationRecord(List<Message> messages, Instant lastAccessedAt) {
            this.messages = new ArrayList<>(messages);
            this.lastAccessedAt = lastAccessedAt;
        }

        public List<Message> getMessages() {
            return messages;
        }

        public Instant getLastAccessedAt() {
            return lastAccessedAt;
        }

        public void setLastAccessedAt(Instant lastAccessedAt) {
            this.lastAccessedAt = lastAccessedAt;
        }
    }

    public BoundedChatMemoryRepository(int maxConversations, long ttlMinutes) {
        this.maxConversations = Math.max(1, maxConversations);
        this.ttlMinutes = Math.max(1, ttlMinutes);
        // access-order LinkedHashMap: eldest entries are at the beginning
        this.store = new LinkedHashMap<>(16, 0.75f, true);
    }

    @Override
    public synchronized List<String> findConversationIds() {
        evictExpired();
        return new ArrayList<>(store.keySet());
    }

    @Override
    public synchronized List<Message> findByConversationId(String conversationId) {
        if (conversationId == null) {
            return List.of();
        }
        ConversationRecord record = store.get(conversationId);
        if (record == null) {
            return List.of();
        }
        Instant now = Instant.now();
        if (Duration.between(record.getLastAccessedAt(), now).toMinutes() >= ttlMinutes) {
            store.remove(conversationId);
            return List.of();
        }
        record.setLastAccessedAt(now);
        return new ArrayList<>(record.getMessages());
    }

    @Override
    public synchronized void saveAll(String conversationId, List<Message> messages) {
        if (conversationId == null || messages == null) {
            return;
        }
        Instant now = Instant.now();
        evictExpired();

        if (store.size() >= maxConversations && !store.containsKey(conversationId)) {
            // Evict oldest (eldest) conversation
            Iterator<String> it = store.keySet().iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            }
        }

        store.put(conversationId, new ConversationRecord(messages, now));
    }

    @Override
    public synchronized void deleteByConversationId(String conversationId) {
        if (conversationId != null) {
            store.remove(conversationId);
        }
    }

    public synchronized void evictExpired() {
        Instant now = Instant.now();
        Iterator<Map.Entry<String, ConversationRecord>> it = store.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, ConversationRecord> entry = it.next();
            if (Duration.between(entry.getValue().getLastAccessedAt(), now).toMinutes() >= ttlMinutes) {
                it.remove();
            }
        }
    }

    public synchronized int size() {
        evictExpired();
        return store.size();
    }

    public synchronized void clear() {
        store.clear();
    }

    public synchronized Map<String, ConversationRecord> getRawStore() {
        return Collections.unmodifiableMap(store);
    }
}

