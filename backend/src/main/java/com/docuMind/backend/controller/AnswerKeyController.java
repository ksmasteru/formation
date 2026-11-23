package com.docuMind.backend.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.docuMind.backend.model.ExamForms.KeyInput;
import com.docuMind.backend.model.ExamForms.KeyView;
import com.docuMind.backend.services.AnswerKeyService;

import jakarta.validation.Valid;

// An exam's answer key (docs/DESIGN.md §3 rules 3, 6, 7). Staff enter and publish it; a student reads
// it once it is published and their own submission is graded (403 before).
@RestController
@RequestMapping("/api/v1/exams/{id}/key")
public class AnswerKeyController {

    private final AnswerKeyService answerKeyService;

    public AnswerKeyController(AnswerKeyService answerKeyService) {
        this.answerKeyService = answerKeyService;
    }

    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT', 'STUDENT')")
    @GetMapping
    public KeyView get(@PathVariable String id) {
        return answerKeyService.get(id);
    }

    // PUT /api/v1/exams/{id}/key: the whole key; once published, every graded attempt is re-graded
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PutMapping
    public KeyView replace(@PathVariable String id, @Valid @RequestBody KeyInput body) {
        return answerKeyService.replace(id, body.rows());
    }

    // POST /api/v1/exams/{id}/key/publish: students can be graded from now on
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PostMapping("/publish")
    public KeyView publish(@PathVariable String id) {
        return answerKeyService.publish(id);
    }
}
