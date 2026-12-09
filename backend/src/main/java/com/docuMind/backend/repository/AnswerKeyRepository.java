package com.docuMind.backend.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.docuMind.backend.model.AnswerKey;

// Reached only through an Exam already found within the caller's tenant.
@Repository
public interface AnswerKeyRepository extends JpaRepository<AnswerKey, AnswerKey.Key> {

    List<AnswerKey> findByExamIdOrderByQuestionNo(String examId);

    // the question bank's answers (exam ids from tenant-scoped exams)
    List<AnswerKey> findByExamIdIn(java.util.Collection<String> examIds);

    // the key is replaced as a whole
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AnswerKey k where k.examId = :examId")
    int deleteAllOfExam(@Param("examId") String examId);
}
