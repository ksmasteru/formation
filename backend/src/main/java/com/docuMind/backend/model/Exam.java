package com.docuMind.backend.model;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Formula;
import org.hibernate.type.SqlTypes;
import org.hibernate.annotations.JdbcTypeCode;

import com.docuMind.backend.model.enums.ExamStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

// A test of a formation (docs/DESIGN.md §4): its test PDF (kind QCM), the questions read from it
// (ExamQuestion), later its answer PDF (kind CORRECTION) and its key (AnswerKey).
@Entity
@Table(name = "exam", indexes = @Index(name = "idx_exam_tenant_status", columnList = "tenant_id, status"))
public class Exam extends TenantOwned {

    @Id
    private String id;

    @Column(nullable = false)
    private String title;

    // the test PDF students may open (files, kind QCM)
    @Column(name = "qcm_file_id", nullable = false)
    private String qcmFileId;

    // the answer PDF (files, kind CORRECTION): the key's source and the correction document
    @Column(name = "correction_file_id")
    private String correctionFileId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ExamStatus status;

    // why the extraction failed, for the trainer (French)
    @Column(columnDefinition = "TEXT")
    private String extractionError;

    // what the trainer should check on the review screen (French sentences); null before extraction
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "extraction_warnings")
    private List<String> extractionWarnings;

    // the current extraction run: a result from an older run is ignored (slice 2)
    @Column
    private String extractionRun;

    @Column
    private Instant publishedAt;

    // null: the key is not published, students cannot be graded yet
    @Column
    private Instant keyPublishedAt;

    // users.id of who uploaded it
    @Column(nullable = false)
    private String createdBy;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    // the number of questions: computed, never stored (DESIGN D-34)
    @Formula("(select count(*) from exam_question q where q.exam_id = id)")
    private int questionCount;

    protected Exam() {} // for JPA

    public Exam(String tenantId, String title, String qcmFileId, ExamStatus status, String createdBy) {
        this.id = UUID.randomUUID().toString();
        setTenantId(tenantId);
        this.title = title;
        this.qcmFileId = qcmFileId;
        this.status = status;
        this.createdBy = createdBy;
    }

    public String getId()               { return id; }
    public String getTitle()            { return title; }
    public void setTitle(String t)      { this.title = t; }
    public String getQcmFileId()        { return qcmFileId; }
    public void setQcmFileId(String id) { this.qcmFileId = id; }
    public String getCorrectionFileId() { return correctionFileId; }
    public void setCorrectionFileId(String id) { this.correctionFileId = id; }
    public ExamStatus getStatus()       { return status; }
    public void setStatus(ExamStatus s) { this.status = s; }
    public String getExtractionError()  { return extractionError; }
    public void setExtractionError(String e) { this.extractionError = e; }
    public String getExtractionRun()    { return extractionRun; }
    public List<String> getExtractionWarnings() { return extractionWarnings == null ? List.of() : extractionWarnings; }
    public void setExtractionWarnings(List<String> w) { this.extractionWarnings = w == null ? null : new java.util.ArrayList<>(w); }
    public void setExtractionRun(String r) { this.extractionRun = r; }
    public Instant getPublishedAt()     { return publishedAt; }
    public void setPublishedAt(Instant t) { this.publishedAt = t; }
    public Instant getKeyPublishedAt()  { return keyPublishedAt; }
    public void setKeyPublishedAt(Instant t) { this.keyPublishedAt = t; }
    public String getCreatedBy()        { return createdBy; }
    public Instant getCreatedAt()       { return createdAt; }
    public int getQuestionCount()       { return questionCount; }
    public boolean isPublished()        { return status == ExamStatus.PUBLISHED; }
    public boolean isKeyPublished()     { return keyPublishedAt != null; }
}
