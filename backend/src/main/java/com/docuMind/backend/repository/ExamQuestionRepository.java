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

    // the question bank (D-65): every question of the formation's tests in these statuses
    @Query("select q from ExamQuestion q, Exam e where e.id = q.examId and e.tenantId = :tenantId and e.status in :statuses")
    List<ExamQuestion> findInTenant(@Param("tenantId") String tenantId,
                                    @Param("statuses") java.util.Collection<com.docuMind.backend.model.enums.ExamStatus> statuses);

    // the answers a formation gave, in its tests' keys, to questions drawn from the platform's bank (D-66):
    // [platformQuestionId, correctOptions, the test's createdAt]
    @Query("select q.platformQuestionId, k.correctOptions, e.createdAt from ExamQuestion q, Exam e, AnswerKey k "
        + "where e.id = q.examId and e.tenantId = :tenantId and e.status in :statuses and q.platformQuestionId is not null "
        + "and k.examId = q.examId and k.questionNo = q.questionNo and k.cancelled = false")
    List<Object[]> findPlatformAnswers(@Param("tenantId") String tenantId,
                                       @Param("statuses") java.util.Collection<com.docuMind.backend.model.enums.ExamStatus> statuses);

    // the topics already used in a formation, for the extraction to reuse (D-46)
    @Query("select distinct q.topic from ExamQuestion q, Exam e where e.id = q.examId and e.tenantId = :tenantId "
        + "and q.topic is not null order by q.topic")
    List<String> findTopicsOfTenant(@Param("tenantId") String tenantId);
}
