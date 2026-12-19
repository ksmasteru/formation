package com.docuMind.backend.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.docuMind.backend.model.ExamImage;

// The photos of a test (D-70). Reached only through an Exam already found within the caller's tenant.
@Repository
public interface ExamImageRepository extends JpaRepository<ExamImage, ExamImage.Key> {

    List<ExamImage> findByExamIdOrderByPageNo(String examId);

    int countByExamId(String examId);

    // the pages are renumbered as a whole after a photo is removed
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from ExamImage i where i.examId = :examId")
    int deleteAllOfExam(@Param("examId") String examId);
}
