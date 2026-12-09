package com.docuMind.backend.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import com.docuMind.backend.model.enums.Branch;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

// A question of the platform's bank (docs/DESIGN.md D-66): given by the platform to every formation
// as a starting point, apart from the formation's own bank. NOT tenant-owned: one set for all
// formations, read-only to them (only the import at startup writes it). The options are lettered
// A, B, C… by their order; correctOptions: sorted letters ("AC"), null when the file gives no answer.
@Entity
@Table(name = "platform_question")
public class PlatformQuestion implements Persistable<String> {

    @Id
    private String id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Branch branch;

    // where it comes from ("EAP Grade principal – Infirmiers – Session du 14 décembre 2025 …")
    @Column(length = 300)
    private String source;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String stem;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<String> options = new ArrayList<>();

    @Column(name = "correct_options", length = 6)
    private String correctOptions;

    // a hash of the normalised wording: one row per question, so an import adds only new ones
    @Column(nullable = false, length = 64)
    private String wording;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    // a new row is inserted without being looked up first (the id is assigned here)
    @Transient
    private boolean fresh;

    protected PlatformQuestion() {} // for JPA

    public PlatformQuestion(Branch branch, String source, String stem, List<String> options, String correctOptions,
                            String wording) {
        this.id = UUID.randomUUID().toString();
        this.branch = branch;
        this.source = source;
        this.stem = stem;
        this.options = new ArrayList<>(options);
        this.correctOptions = correctOptions;
        this.wording = wording;
        this.createdAt = Instant.now();
        this.fresh = true;
    }

    @Override public String getId()   { return id; }
    @Override public boolean isNew()  { return fresh; }
    public Branch getBranch()         { return branch; }
    public String getSource()         { return source; }
    public String getStem()           { return stem; }
    public List<String> getOptions()  { return options; }
    public String getCorrectOptions() { return correctOptions; }
    public String getWording()        { return wording; }
    public Instant getCreatedAt()     { return createdAt; }
    public void setCorrectOptions(String c) { this.correctOptions = c; }

    @PostLoad
    @PostPersist
    void stored() {
        this.fresh = false;
    }
}
