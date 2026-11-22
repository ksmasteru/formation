package com.docuMind.backend.model.enums;

// docs/DESIGN.md §3 rule 1: EXTRACTING → DRAFT (or EXTRACTION_FAILED) → PUBLISHED. Students see PUBLISHED only.
public enum ExamStatus {
    EXTRACTING,          // the questions are being read from the test PDF (slice 2)
    DRAFT,               // to review before publishing
    EXTRACTION_FAILED,   // extraction_error says why
    PUBLISHED            // students can take it; one-way
}
