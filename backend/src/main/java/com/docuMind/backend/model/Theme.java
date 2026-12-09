package com.docuMind.backend.model;

import java.time.Instant;
import java.util.UUID;

import com.docuMind.backend.model.enums.Branch;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// A theme of the formation's courses and tests ("Pharmacologie"), in one of the two branches
// (docs/DESIGN.md D-62). Created the first time a trainer types it, suggested afterwards; unique per
// branch whatever the case.
@Entity
@Table(name = "theme")
public class Theme extends TenantOwned {

    @Id
    private String id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Branch branch;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Theme() {} // for JPA

    public Theme(String tenantId, Branch branch, String name) {
        this.id = UUID.randomUUID().toString();
        setTenantId(tenantId);
        this.branch = branch;
        this.name = name;
        this.createdAt = Instant.now();
    }

    public String getId()         { return id; }
    public Branch getBranch()     { return branch; }
    public String getName()       { return name; }
    public Instant getCreatedAt() { return createdAt; }
}
