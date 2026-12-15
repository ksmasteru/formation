package com.docuMind.backend.model;

import java.util.List;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

// A retake after the student's submission is GRADED (DESIGN §3 rule 5): unlimited, starts blank,
// only ever seen by the student. At most one IN_PROGRESS per student, exam and kind (the whole exam,
// or my mistakes): a partial unique index in V11__practice_mistakes.sql (JPA cannot express it).
@Entity
@Table(name = "practice_attempt",
    indexes = @Index(name = "idx_practice_exam_student", columnList = "exam_id, student_id"))
public class PracticeAttempt extends BaseAttempt {

    // "S'entraîner sur mes erreurs" (D-68): the questions this attempt is on, null = the whole exam.
    // Set when the attempt is opened (PracticeAttemptRepository.openMistakesIfNone), never changed.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "question_nos")
    private List<Integer> questionNos;

    protected PracticeAttempt() {} // for JPA

    public PracticeAttempt(String tenantId, String examId, String studentId) {
        super(tenantId, examId, studentId);
    }

    public List<Integer> getQuestionNos() { return questionNos; }

    public boolean isMistakes() { return questionNos != null; }

    @Override
    public boolean covers(int questionNo) {
        return questionNos == null || questionNos.contains(questionNo);
    }
}
