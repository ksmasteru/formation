package com.docuMind.backend.model;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// The announcement endpoints' bodies (docs/DESIGN.md D-63)
public final class AnnouncementForms {

    private AnnouncementForms() {}

    public record NewAnnouncement(
        @NotBlank(message = "Le titre est obligatoire.") @Size(max = 150, message = "Le titre fait au plus 150 caractères.") String title,
        @NotBlank(message = "Le message est obligatoire.") @Size(max = 4000, message = "Le message fait au plus 4 000 caractères.") String body) {}

    public record AnnouncementView(String id, String title, String body, String author, Instant createdAt) {}
}
