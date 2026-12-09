package com.docuMind.backend.model.enums;

// an attempt's status, one way only. A submission: IN_PROGRESS → SUBMITTED (sent by the student: the
// trainer sees it, the answers are frozen) → GRADED (when the key is published). A practice attempt:
// IN_PROGRESS → GRADED. Ordered from the least to the most advanced.
public enum AttemptStatus {
    IN_PROGRESS,
    SUBMITTED,
    GRADED
}
