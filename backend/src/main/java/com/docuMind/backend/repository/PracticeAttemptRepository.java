package com.docuMind.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.docuMind.backend.model.PracticeAttempt;
import com.docuMind.backend.model.enums.AttemptStatus;

// Only the student's own attempts are ever read for a student; no staff query reads this table (rule 5).
@Repository
public interface PracticeAttemptRepository extends JpaRepository<PracticeAttempt, String> {

    List<PracticeAttempt> findByExamIdAndStudentIdOrderByStartedAtDesc(String examId, String studentId);

    Optional<PracticeAttempt> findFirstByExamIdAndStudentIdAndStatus(String examId, String studentId, AttemptStatus status);

    Optional<PracticeAttempt> findByIdAndStudentIdAndTenantId(String id, String studentId, String tenantId);

    List<PracticeAttempt> findByExamIdAndStatus(String examId, AttemptStatus status);
}
