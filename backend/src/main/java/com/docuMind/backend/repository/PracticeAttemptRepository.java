package com.docuMind.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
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

    // A new open attempt, unless one is already open (the partial unique index ux_practice_one_open):
    // then nothing happens and the open one is used.
    @Modifying
    @Query(nativeQuery = true, value = """
        insert into practice_attempt (id, tenant_id, exam_id, student_id, answers, status, started_at)
        values (:id, :tenantId, :examId, :studentId, cast('{}' as jsonb), 'IN_PROGRESS', now())
        on conflict (exam_id, student_id) where status = 'IN_PROGRESS' do nothing""")
    int openIfNone(@Param("id") String id, @Param("tenantId") String tenantId,
                   @Param("examId") String examId, @Param("studentId") String studentId);

    // the student's progress, oldest first
    List<PracticeAttempt> findByStudentIdAndTenantIdOrderByStartedAtAsc(String studentId, String tenantId);
}
