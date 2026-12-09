package com.docuMind.backend.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.docuMind.backend.model.AnnouncementForms.AnnouncementView;
import com.docuMind.backend.model.AnnouncementForms.NewAnnouncement;
import com.docuMind.backend.services.AnnouncementService;

import jakarta.validation.Valid;

// Announcements to the whole formation (docs/DESIGN.md D-63): OWNER and ASSISTANT write and delete,
// every member reads.
@RestController
@RequestMapping("/api/v1/announcements")
public class AnnouncementController {

    private final AnnouncementService announcementService;

    public AnnouncementController(AnnouncementService announcementService) {
        this.announcementService = announcementService;
    }

    // GET /api/v1/announcements: [{id, title, body, author, createdAt}], newest first
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT', 'STUDENT')")
    @GetMapping
    public List<AnnouncementView> list() {
        return announcementService.list();
    }

    // POST /api/v1/announcements {title, body}: every other member is told through the bell
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PostMapping
    public ResponseEntity<AnnouncementView> post(@Valid @RequestBody NewAnnouncement form) {
        return ResponseEntity.status(HttpStatus.CREATED).body(announcementService.post(form.title(), form.body()));
    }

    // DELETE /api/v1/announcements/{id}: with its notifications
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        announcementService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
