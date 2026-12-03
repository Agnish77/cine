package com.cfs.BookMyShowBE.config;

import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.InMemoryChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;

import java.time.Duration;

@Configuration
public class AiConfig {

    @Bean
    public BoundedChatMemoryRepository boundedChatMemoryRepository(
            @Value("${ai.assistant.memory.max-conversations:1000}") int maxConversations,
            @Value("${ai.assistant.memory.ttl-minutes:30}") long ttlMinutes) {
        return new BoundedChatMemoryRepository(maxConversations, ttlMinutes);
    }

    @Bean
    public ChatMemory chatMemory(BoundedChatMemoryRepository memoryRepository) {
        return MessageWindowChatMemory.builder()
                .chatMemoryRepository(memoryRepository)
                .maxMessages(20)
                .build();
    }

    @Bean
    public RestClientCustomizer aiRestClientCustomizer(
            @Value("${ai.assistant.timeout-seconds:15}") long timeoutSeconds) {
        return restClientBuilder -> {
            SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
            requestFactory.setConnectTimeout(Duration.ofSeconds(Math.min(5, timeoutSeconds)));
            requestFactory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));
            restClientBuilder.requestFactory(requestFactory);
        };
    }
}

