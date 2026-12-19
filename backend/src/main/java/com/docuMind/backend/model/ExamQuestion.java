package com.docuMind.backend.model;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

// One question of an exam, as read from the test PDF and reviewed by the trainer (DESIGN §4).
// question_no follows the PDF's order, 1..n; source_no is the number printed in the PDF (may skip
// or repeat). The options are lettered A, B, C… by their order. Reached only through an Exam
// loaded within the caller's tenant, so no tenant_id of its own.
@Entity
@Table(name = "exam_question")
@IdClass(ExamQuestion.Key.class)
public class ExamQuestion {

    @Id
    @Column(name = "exam_id")
    private String examId;

    @Id
    @Column(name = "question_no")
    private int questionNo;

    @Column(name = "source_no")
    private Integer sourceNo;

    // a case shared by several questions, copied into each one; null otherwise
    @Column(columnDefinition = "TEXT")
    private String context;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String stem;

    // the area it tests ("Cardiologie"), for the per-topic dashboard; optional (DESIGN D-46)
    @Column(length = 80)
    private String topic;

    // its theme, so its branch (D-65): the question bank is built from it; null: not classified
    @Column(name = "theme_id")
    private String themeId;

    // drawn from the platform's bank (D-66): kept out of the formation's own bank; null otherwise
    @Column(name = "platform_question_id")
    private String platformQuestionId;

    // the answer the AI proposed (sorted letters) and why, for a test read from photos (D-70); the key
    // is the trainer's, these stay as a hint on the card
    @Column(name = "ai_letters", length = 6)
    private String aiLetters;

    @Column(name = "ai_explanation", columnDefinition = "TEXT")
    private String aiExplanation;

    // ["texte A", "texte B", …]: 2 to 6
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<String> options = new ArrayList<>();

    protected ExamQuestion() {} // for JPA

    public ExamQuestion(String examId, int questionNo, Integer sourceNo, String context, String stem, List<String> options) {
        this(examId, questionNo, sourceNo, context, stem, options, null);
    }

    public ExamQuestion(String examId, int questionNo, Integer sourceNo, String context, String stem, List<String> options,
                        String topic) {
        this.topic = topic;
        this.examId = examId;
        this.questionNo = questionNo;
        this.sourceNo = sourceNo;
        this.context = context;
        this.stem = stem;
        this.options = new ArrayList<>(options);
    }

    public String getExamId()        { return examId; }
    public int getQuestionNo()       { return questionNo; }
    public Integer getSourceNo()     { return sourceNo; }
    public String getContext()       { return context; }
    public String getStem()          { return stem; }
    public List<String> getOptions() { return options; }
    public String getTopic()         { return topic; }
    public String getThemeId()       { return themeId; }
    public void setThemeId(String t) { this.themeId = t; }
    public String getPlatformQuestionId()        { return platformQuestionId; }
    public void setPlatformQuestionId(String id) { this.platformQuestionId = id; }
    public String getAiLetters()     { return aiLetters; }
    public String getAiExplanation() { return aiExplanation; }
    public void setAiSuggestion(String letters, String explanation) { this.aiLetters = letters; this.aiExplanation = explanation; }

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
