package com.docuMind.backend.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.docuMind.backend.config.RateLimiter;
import com.docuMind.backend.model.AiResponse;
import com.docuMind.backend.model.AskRequest;
import com.docuMind.backend.services.AskService;

// POST /api/v1/ask {question, fileId?}: a question about the course documents, answered from them
// only (AskService). The answer is one element keyed "-"; "null" when the documents don't cover it.
// OWNER and ASSISTANT only: the assistant is hidden from students (DESIGN D-55).
@RestController
@RequestMapping("/api/v1/ask")
@PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
public class AskController {

    private final AskService askService;
    private final RateLimiter rateLimiter;
    // questions per user and minute: each one is an embedding and a chat completion (OpenAI cost)
    private final int askPerMinute;

    public AskController(AskService askService, RateLimiter rateLimiter,
        @Value("${app.rate-limit.ask-per-minute:20}") int askPerMinute)
    {
        this.askService = askService;
        this.rateLimiter = rateLimiter;
        this.askPerMinute = askPerMinute;
    }

    @PostMapping
    public ResponseEntity<AiResponse> ask(@RequestBody AskRequest request, Authentication authentication)
    {
        rateLimiter.check("ask:user:" + authentication.getName(), askPerMinute);
        return ResponseEntity.ok(askService.answerWithAiRag(request));
    }
}
