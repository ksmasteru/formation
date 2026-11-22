package com.docuMind.backend.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

// A retake after the student's submission is GRADED (DESIGN §3 rule 5): unlimited, starts blank,
// only ever seen by the student. At most one IN_PROGRESS per student and exam: a partial unique index
// in V2__exams.sql (JPA cannot express it).
@Entity
@Table(name = "practice_attempt",
    indexes = @Index(name = "idx_practice_exam_student", columnList = "exam_id, student_id"))
public class PracticeAttempt extends BaseAttempt {

    protected PracticeAttempt() {} // for JPA

    public PracticeAttempt(String tenantId, String examId, String studentId) {
        super(tenantId, examId, studentId);
    }
}
