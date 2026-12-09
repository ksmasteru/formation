package com.docuMind.backend.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.docuMind.backend.model.Theme;
import com.docuMind.backend.model.enums.Branch;

// The formation's themes; the tenant id comes from CurrentUser
@Repository
public interface ThemeRepository extends JpaRepository<Theme, String> {
    List<Theme> findByTenantIdOrderByBranchAscNameAsc(String tenantId);
    Optional<Theme> findFirstByTenantIdAndBranchAndNameIgnoreCase(String tenantId, Branch branch, String name);
    List<Theme> findByIdInAndTenantId(Collection<String> ids, String tenantId);
}
