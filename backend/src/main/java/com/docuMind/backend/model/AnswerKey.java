package com.docuMind.backend.model;

import java.io.Serializable;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

// The correct options of one question (DESIGN §4): sorted letters ("AC"), '' only when cancelled.
// Shares (exam_id, question_no) with ExamQuestion; visible to a student only once the key is
// published AND their own submission is GRADED (rule 3).
@Entity
@Table(name = "answer_key")
@IdClass(AnswerKey.Key.class)
public class AnswerKey {

    @Id
    @Column(name = "exam_id")
    private String examId;

    @Id
    @Column(name = "question_no")
    private int questionNo;

    @Column(nullable = false, length = 6)
    private String correctOptions;

    // a cancelled question is left out of every score (rule 6)
    @Column(nullable = false)
    private boolean cancelled;

    protected AnswerKey() {} // for JPA

    public AnswerKey(String examId, int questionNo, String correctOptions, boolean cancelled) {
        this.examId = examId;
        this.questionNo = questionNo;
        this.correctOptions = correctOptions;
        this.cancelled = cancelled;
    }

    public String getExamId()         { return examId; }
    public int getQuestionNo()        { return questionNo; }
    public String getCorrectOptions() { return correctOptions; }
    public boolean isCancelled()      { return cancelled; }

    public static class Key implements Serializable {
        private String examId;
        private int questionNo;

        public Key() {}

        public Key(String examId, int questionNo) {
            this.examId = examId;
            this.questionNo = questionNo;
        }

        @Override public boolean equals(Object o) {
            return o instanceof Key k && k.questionNo == questionNo && Objects.equals(k.examId, examId);
        }

        @Override public int hashCode() {
            return Objects.hash(examId, questionNo);
        }
    }
}
