package com.docuMind.backend.model.enums;

// The four roles of docs/DESIGN.md §2. Each account has one role; every role but SUPER_ADMIN acts in
// one formation (tenant). Hibernate's check constraint on users.role is built from these values.
public enum UserRole {
    SUPER_ADMIN, // the platform owner: creates formations and assigns their owner
    OWNER,       // the trainer: members, assistants, documents, exams, answer keys
    ASSISTANT,   // helps the trainer: documents, exams, corrections, keys, results
    STUDENT      // reads documents, takes exams, practices, sees only their own results
}
