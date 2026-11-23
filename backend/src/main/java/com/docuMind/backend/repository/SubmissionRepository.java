package com.docuMind.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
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
}
