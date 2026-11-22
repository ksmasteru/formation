package com.docuMind.backend.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

// A student's FIRST attempt at an exam: exactly one per student and exam, and their official
// score (DESIGN §3 rules 2 and 4).
@Entity
@Table(name = "submission",
    uniqueConstraints = @UniqueConstraint(name = "ux_submission_exam_student", columnNames = { "exam_id", "student_id" }),
    indexes = @Index(name = "idx_submission_tenant_exam", columnList = "tenant_id, exam_id"))
public class Submission extends BaseAttempt {

    protected Submission() {} // for JPA

    public Submission(String tenantId, String examId, String studentId) {
        super(tenantId, examId, studentId);
    }
}
