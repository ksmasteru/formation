package com.docuMind.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.docuMind.backend.model.FileEntity;
import com.docuMind.backend.model.enums.FileKind;

// Every lookup is scoped by tenant (docs/DESIGN.md §5.1); the tenant id comes from CurrentUser.
@Repository
public interface DocumentRepository extends JpaRepository<FileEntity, String> {

    Optional<FileEntity> findByIdAndTenantId(String id, String tenantId);

    List<FileEntity> findByTenantIdAndKindOrderByCreatedAtDesc(String tenantId, FileKind kind);

    List<FileEntity> findByTenantIdAndKindAndNameContainingIgnoreCaseOrderByCreatedAtDesc(String tenantId, FileKind kind, String name);
}
