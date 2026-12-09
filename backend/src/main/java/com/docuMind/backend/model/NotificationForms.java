package com.docuMind.backend.model;

import java.time.Instant;
import java.util.List;

import com.docuMind.backend.model.enums.NotificationType;

// What the notification endpoints answer (docs/DESIGN.md D-60)
public final class NotificationForms {

    private NotificationForms() {}

    // count: how many events a grouped one stands for ("12 copies envoyées")
    public record NotificationView(String id, NotificationType type, String title, String body, String link, int count,
                                   Instant createdAt, boolean read) {
        public static NotificationView of(Notification n) {
            return new NotificationView(n.getId(), n.getType(), n.getTitle(), n.getBody(), n.getLink(), n.getItemCount(),
                n.getCreatedAt(), n.isRead());
        }
    }

    // the latest 50, newest first, and how many are unread
    public record NotificationList(long unread, List<NotificationView> items) {}

    public record UnreadCount(long unread) {}
}
