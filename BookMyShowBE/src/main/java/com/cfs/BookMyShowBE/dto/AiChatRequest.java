package com.cfs.BookMyShowBE.dto;

import jakarta.validation.constraints.NotBlank;

public record AiChatRequest(
        @NotBlank(message = "Message cannot be empty")
        String message,

        @NotBlank(message = "Session ID cannot be empty")
        String sessionId
) {
}
