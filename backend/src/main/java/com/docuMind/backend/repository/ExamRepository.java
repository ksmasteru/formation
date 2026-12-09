package com.docuMind.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.docuMind.backend.model.Exam;
import com.docuMind.backend.model.enums.ExamStatus;

import jakarta.persistence.LockModeType;

// Every lookup is scoped by tenant (docs/DESIGN.md §5.1); the tenant id comes from CurrentUser.
@Repository
public interface ExamRepository extends JpaRepository<Exam, String> {

    Optional<Exam> findByIdAndTenantId(String id, String tenantId);

    List<Exam> findByTenantIdOrderByCreatedAtDesc(String tenantId);

    List<Exam> findByTenantIdAndStatusOrderByPublishedAtDesc(String tenantId, ExamStatus status);

    // the releases that are due (ResultsReleaseJob, D-64): every formation, each then handled in its own
    List<Exam> findByStatusAndKeyPublishedAtIsNullAndKeyReleaseAtLessThanEqual(ExamStatus status, java.time.Instant now);

    // the dev seed's idempotence check (seed/DevSeed)
    Optional<Exam> findFirstByTenantIdAndTitle(String tenantId, String title);

    // The exam row locked until the transaction ends. A key change (rule 7) takes it for writing and
    // grading takes it for reading, so a submission graded during a key change is graded with the new
    // key or re-graded by it, never left with the old one.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Exam e where e.id = :id and e.tenantId = :tenantId")
    Optional<Exam> lockForWrite(@Param("id") String id, @Param("tenantId") String tenantId);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select e from Exam e where e.id = :id and e.tenantId = :tenantId")
    Optional<Exam> lockForRead(@Param("id") String id, @Param("tenantId") String tenantId);
}
