package com.cfs.BookMyShowBE.dto;

public record AiChatResponse(
        String reply,
        String sessionId,
        boolean fallback
) {
    public static AiChatResponse success(String reply, String sessionId) {
        return new AiChatResponse(reply, sessionId, false);
    }

    public static AiChatResponse fallback(String reply, String sessionId) {
        return new AiChatResponse(reply, sessionId, true);
    }
}
