package com.docuMind.backend.model;

import java.time.Instant;
import java.util.List;

import com.docuMind.backend.model.enums.Branch;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// Themes, courses and a test's themes (docs/DESIGN.md D-61, D-62)
public final class CourseForms {

    private CourseForms() {}

    // courses, exams: how many use it (for the suggestions, most used first is the client's choice)
    public record ThemeView(String id, Branch branch, String name) {
        public static ThemeView of(Theme t) {
            return new ThemeView(t.getId(), t.getBranch(), t.getName());
        }
    }

    public record ThemeUse(String id, Branch branch, String name, int courses, int exams) {}

    // a theme named by the trainer: an existing one of that branch (whatever the case) or a new one
    public record ThemeInput(
        @NotNull(message = "La branche est obligatoire.") Branch branch,
        @NotBlank(message = "Le thème est obligatoire.") @Size(max = 80, message = "Le thème fait au plus 80 caractères.") String name) {}

    public record ThemesInput(@NotNull @Valid List<ThemeInput> themes) {}

    public record CourseView(String id, String title, ThemeView theme, String fileName, long size, Instant createdAt) {}
}
