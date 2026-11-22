package com.docuMind.backend.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.UserRole;

@Repository
public interface UserRepository extends JpaRepository<User, String> {

    Optional<User> findByEmail(String email);

    // tenant-scoped lookups (docs/DESIGN.md §5.1): the tenant id always comes from CurrentUser
    Optional<User> findByIdAndTenantId(String id, String tenantId);

    Optional<User> findByEmailAndTenantId(String email, String tenantId);

    List<User> findByTenantIdAndRoleInOrderByNameAsc(String tenantId, Collection<UserRole> roles);

    Optional<User> findFirstByTenantIdAndRole(String tenantId, UserRole role);

    long countByTenantIdAndRole(String tenantId, UserRole role);

    List<User> findAllByOrderByNameAsc();
}
