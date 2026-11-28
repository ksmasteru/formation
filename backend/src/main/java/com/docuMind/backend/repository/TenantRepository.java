package com.docuMind.backend.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.docuMind.backend.model.Tenant;

@Repository
public interface TenantRepository extends JpaRepository<Tenant, String> {
    List<Tenant> findAllByOrderByCreatedAtDesc();

    // the dev seed only (seed/DevSeed): it runs outside a request, so it finds its formation by name
    List<Tenant> findByName(String name);
}
