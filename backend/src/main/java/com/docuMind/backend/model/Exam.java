package com.docuMind.backend.model;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;
import org.hibernate.annotations.Formula;
import org.hibernate.type.SqlTypes;
import org.hibernate.annotations.JdbcTypeCode;

import com.docuMind.backend.model.enums.Branch;
import com.docuMind.backend.model.enums.ExamStatus;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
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

    // the test file (files, kind QCM); null for a test made from photos (exam_image, D-70)
    @Column(name = "qcm_file_id")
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

    // the branch its questions are in by default, and the theme of those without a label of their own,
    // chosen at upload (D-65); null for a test of mixed branches
    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private Branch branch;

    @Column(name = "default_theme_id")
    private String defaultThemeId;

    // when the key is published by itself, if the trainer chose a date (D-64); null: not chosen yet, or now
    @Column(name = "key_release_at")
    private Instant keyReleaseAt;

    // users.id of who uploaded it
    @Column(nullable = false)
    private String createdBy;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    // the themes it is about, of either branch (exam_theme, D-62). Loaded with the exam (a few ids):
    // some writes clear the persistence context midway and then read it detached. A separate select,
    // so the locking queries (FOR UPDATE / FOR SHARE) never join it
    @ElementCollection(fetch = FetchType.EAGER)
    @Fetch(FetchMode.SELECT)
    @CollectionTable(name = "exam_theme", joinColumns = @JoinColumn(name = "exam_id"))
    @Column(name = "theme_id", nullable = false)
    private Set<String> themeIds = new HashSet<>();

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
    public Instant getKeyReleaseAt()    { return keyReleaseAt; }
    public Branch getBranch()           { return branch; }
    public void setBranch(Branch b)     { this.branch = b; }
    public String getDefaultThemeId()   { return defaultThemeId; }
    public void setDefaultThemeId(String id) { this.defaultThemeId = id; }
    public void setKeyReleaseAt(Instant t) { this.keyReleaseAt = t; }
    // the results are promised: published, or a release time is set (the key must stay complete)
    public boolean isResultsSet()       { return keyPublishedAt != null || keyReleaseAt != null; }
    public Set<String> getThemeIds()    { return themeIds; }
    public void setThemeIds(Collection<String> ids) { this.themeIds = new HashSet<>(ids); }
}
