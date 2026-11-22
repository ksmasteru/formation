package com.docuMind.backend.model;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;

// The tenant-isolation pattern (docs/DESIGN.md §5.1): every tenant-owned entity extends this.
// tenant_id is set once, on creation, from CurrentUser.tenantId() (never from the request), and
// every lookup of the entity filters on it (findByIdAndTenantId, native queries by hand).
@MappedSuperclass
public abstract class TenantOwned {

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private String tenantId;

    public String getTenantId() {
        return tenantId;
    }

    protected void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }
}
