package com.docuMind.backend.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.docuMind.backend.model.enums.AttemptStatus;

import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;

// What a Submission and a PracticeAttempt share (DESIGN §4): a student's answers to one exam,
// {"1":"AC", "2":"B"} (sorted letters, blank questions left out), graded once with GradingService.
// IN_PROGRESS → GRADED (a submission goes through SUBMITTED, sent by the student), frozen once sent.
@MappedSuperclass
public abstract class BaseAttempt extends TenantOwned {

    @Id
    private String id;

    @Column(name = "exam_id", nullable = false)
    private String examId;

    // users.id
    @Column(name = "student_id", nullable = false)
    private String studentId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, String> answers = new HashMap<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AttemptStatus status;

    // null while IN_PROGRESS
    @Column
    private Integer score;

    @Column
    private Integer total;

    // "Corriger" (D-69): the questions whose answer the student has seen before the end; their answers
    // are frozen
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "corrected_nos", nullable = false)
    private List<Integer> correctedNos = new ArrayList<>();

    @Column(nullable = false)
    private Instant startedAt;

    @Column
    private Instant gradedAt;

    protected BaseAttempt() {} // for JPA

    protected BaseAttempt(String tenantId, String examId, String studentId) {
        this.id = UUID.randomUUID().toString();
        setTenantId(tenantId);
        this.examId = examId;
        this.studentId = studentId;
        this.status = AttemptStatus.IN_PROGRESS;
        this.startedAt = Instant.now();
    }

    public String getId()                   { return id; }
    public String getExamId()               { return examId; }
    public String getStudentId()            { return studentId; }
    public Map<String, String> getAnswers() { return answers; }
    public AttemptStatus getStatus()        { return status; }
    public Integer getScore()               { return score; }
    public Integer getTotal()               { return total; }
    public Instant getStartedAt()           { return startedAt; }
    public Instant getGradedAt()            { return gradedAt; }
    public boolean isGraded()               { return status == AttemptStatus.GRADED; }
    public List<Integer> getCorrectedNos()  { return correctedNos == null ? List.of() : correctedNos; }
    public boolean isCorrected(int no)      { return getCorrectedNos().contains(no); }

    // a new list each time, so Hibernate sees the change
    public void markCorrected(int no) {
        if (isCorrected(no))
            return;
        List<Integer> next = new ArrayList<>(getCorrectedNos());
        next.add(no);
        next.sort(null);
        this.correctedNos = next;
    }

    // whether this attempt is on question n: every question, except a practice attempt on my
    // mistakes (D-68), which grading, the report and the saved answers keep to its own questions
    public boolean covers(int questionNo)   { return true; }

    // a new map each time, so Hibernate sees the change
    public void setAnswers(Map<String, String> answers) {
        this.answers = new HashMap<>(answers);
    }

    // a submission sent by the student (Submission.submit)
    protected void markSubmitted() {
        this.status = AttemptStatus.SUBMITTED;
    }

    public void grade(int score, int total) {
        this.status = AttemptStatus.GRADED;
        this.score = score;
        this.total = total;
        this.gradedAt = Instant.now();
    }

    // the key changed after publication (rule 7): the score follows, the grading time stays
    public void regrade(int score, int total) {
        this.score = score;
        this.total = total;
    }
}
