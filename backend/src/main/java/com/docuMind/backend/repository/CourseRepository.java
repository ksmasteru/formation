package com.docuMind.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.docuMind.backend.model.Course;

// The formation's courses; the tenant id comes from CurrentUser
@Repository
public interface CourseRepository extends JpaRepository<Course, String> {
    List<Course> findByTenantIdOrderByCreatedAtDesc(String tenantId);
    Optional<Course> findByIdAndTenantId(String id, String tenantId);
}
