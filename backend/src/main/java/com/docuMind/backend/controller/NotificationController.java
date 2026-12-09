package com.docuMind.backend.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.docuMind.backend.model.NotificationForms.NotificationList;
import com.docuMind.backend.model.NotificationForms.UnreadCount;
import com.docuMind.backend.services.NotificationService;

// The caller's own in-app notifications (docs/DESIGN.md D-60): every member of a formation; the
// SUPER_ADMIN, outside any formation, has none.
@RestController
@RequestMapping("/api/v1/notifications")
@PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT', 'STUDENT')")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    // GET /api/v1/notifications: {unread, items: [{id, type, title, body, link, count, createdAt, read}]}
    @GetMapping
    public NotificationList list() {
        return notificationService.list();
    }

    // GET /api/v1/notifications/unread: {unread}, polled by the bell
    @GetMapping("/unread")
    public UnreadCount unread() {
        return new UnreadCount(notificationService.unread());
    }

    // POST /api/v1/notifications/{id}/read: opened (another user's: 404)
    @PostMapping("/{id}/read")
    public ResponseEntity<Void> read(@PathVariable String id) {
        notificationService.markRead(id);
        return ResponseEntity.noContent().build();
    }

    // POST /api/v1/notifications/read-all
    @PostMapping("/read-all")
    public ResponseEntity<Void> readAll() {
        notificationService.markAllRead();
        return ResponseEntity.noContent().build();
    }
}
