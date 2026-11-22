package com.docuMind.backend.model;

import java.time.Instant;

import org.hibernate.annotations.CreationTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// A formation (UI: "Formation"): one trainer's training and its members. Every tenant-owned row
// carries its id as tenant_id (docs/DESIGN.md §5.1). Created by the SUPER_ADMIN with its owner.
@Entity
@Table(name = "tenant")
public class Tenant {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(nullable = false)
    private String name;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected Tenant() {} // for JPA

    public Tenant(String name) {
        this.name = name;
    }

    public String getId()         { return id; }
    public String getName()       { return name; }
    public void setName(String n) { this.name = n; }
    public Instant getCreatedAt() { return createdAt; }
}
