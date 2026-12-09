package com.docuMind.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.docuMind.backend.model.Submission;
import com.docuMind.backend.model.enums.AttemptStatus;

@Repository
public interface SubmissionRepository extends JpaRepository<Submission, String> {

    Optional<Submission> findByExamIdAndStudentId(String examId, String studentId);

    // once one exists, the exam's questions are locked (rule 10)
    boolean existsByExamId(String examId);

    List<Submission> findByExamIdAndStatus(String examId, AttemptStatus status);

    List<Submission> findByStudentId(String studentId);

    boolean existsByStudentId(String studentId);

    // The student's submission, created on their first save. Two saves at the same moment would both
    // try to create it: the second does nothing (the unique (exam_id, student_id) constraint).
    @Modifying
    @Query(nativeQuery = true, value = """
        insert into submission (id, tenant_id, exam_id, student_id, answers, status, started_at)
        values (:id, :tenantId, :examId, :studentId, cast('{}' as jsonb), 'IN_PROGRESS', now())
        on conflict (exam_id, student_id) do nothing""")
    int createIfAbsent(@Param("id") String id, @Param("tenantId") String tenantId,
                       @Param("examId") String examId, @Param("studentId") String studentId);

    // the trainer's results and dashboard (exam ids come from tenant-scoped exams)
    List<Submission> findByExamId(String examId);

    List<Submission> findByStudentIdAndTenantId(String studentId, String tenantId);
    // the Students tab: every submission of the formation, in one query
    List<Submission> findByTenantId(String tenantId);
}
