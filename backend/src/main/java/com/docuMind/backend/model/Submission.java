package com.docuMind.backend.model;

import java.time.Instant;

import com.docuMind.backend.model.enums.AttemptStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

// A student's FIRST attempt at an exam: exactly one per student and exam, and their official
// score (DESIGN §3 rules 2 and 4). The student sends it at the end ("Envoyer mes réponses", D-57):
// only then does the trainer see it, and it is graded then or when the key is published.
@Entity
@Table(name = "submission",
    uniqueConstraints = @UniqueConstraint(name = "ux_submission_exam_student", columnNames = { "exam_id", "student_id" }),
    indexes = @Index(name = "idx_submission_tenant_exam", columnList = "tenant_id, exam_id"))
public class Submission extends BaseAttempt {

    // when the student sent it; null while IN_PROGRESS
    @Column(name = "submitted_at")
    private Instant submittedAt;

    protected Submission() {} // for JPA

    public Submission(String tenantId, String examId, String studentId) {
        super(tenantId, examId, studentId);
    }

    public Instant getSubmittedAt() { return submittedAt; }

    // sent (SUBMITTED or GRADED): frozen, and visible to the trainer
    public boolean isSubmitted()    { return getStatus() != AttemptStatus.IN_PROGRESS; }

    // the student sends it; sending it again changes nothing
    public void submit() {
        if (getStatus() == AttemptStatus.IN_PROGRESS) {
            markSubmitted();
            submittedAt = Instant.now();
        }
    }
}
