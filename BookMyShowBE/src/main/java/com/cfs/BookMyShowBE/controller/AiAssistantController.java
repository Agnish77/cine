package com.cfs.BookMyShowBE.controller;

import com.cfs.BookMyShowBE.dto.AiChatRequest;
import com.cfs.BookMyShowBE.dto.AiChatResponse;
import com.cfs.BookMyShowBE.entity.Customer;
import com.cfs.BookMyShowBE.service.AiAssistantService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/v1/ai")
public class AiAssistantController {

    private final AiAssistantService aiAssistantService;

    public AiAssistantController(AiAssistantService aiAssistantService) {
        this.aiAssistantService = aiAssistantService;
    }

    /**
     * Authenticated conversational AI assistant endpoint with per-session memory,
     * per-user rate limiting, request timeout, and read-only catalog tools.
     */
    @PostMapping("/chat")
    public AiChatResponse chat(
            @Valid @RequestBody AiChatRequest request,
            @AuthenticationPrincipal Customer currentUser) {
        if (currentUser == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return aiAssistantService.chat(request, currentUser);
    }

    /**
     * Returns curated prompt suggestions for authenticated client UI buttons.
     */
    @GetMapping("/suggestions")
    public List<String> getSuggestions(@AuthenticationPrincipal Customer currentUser) {
        if (currentUser == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return List.of(
                "What Sci-Fi movies are playing in Bangalore?",
                "What shows are scheduled in Bangalore today?",
                "Check seat availability for Show #1"
        );
    }
}
