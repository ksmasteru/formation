package com.docuMind.backend.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.docuMind.backend.model.ExamQuestion;

// Reached only through an Exam already found within the caller's tenant.
@Repository
public interface ExamQuestionRepository extends JpaRepository<ExamQuestion, ExamQuestion.Key> {

    List<ExamQuestion> findByExamIdOrderByQuestionNo(String examId);

    // the questions are replaced as a whole (their number is part of the key)
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from ExamQuestion q where q.examId = :examId")
    int deleteAllOfExam(@Param("examId") String examId);
}
