package com.docuMind.backend.model.enums;

// docs/DESIGN.md §3 rule 1: (COLLECTING →) EXTRACTING → DRAFT (or EXTRACTION_FAILED) → PUBLISHED. Students see PUBLISHED only.
public enum ExamStatus {
    COLLECTING,          // a test from photos: the trainer is still sending its pages (D-70)
    EXTRACTING,          // the questions are being read from the test PDF (slice 2)
    DRAFT,               // to review before publishing
    EXTRACTION_FAILED,   // extraction_error says why
    PUBLISHED            // students can take it; one-way
}
