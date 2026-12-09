package com.docuMind.backend.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import com.docuMind.backend.model.PlatformQuestion;
import com.docuMind.backend.model.enums.Branch;

// The platform's bank (D-66): global, no tenant (read by every formation, written by the import only)
@Repository
public interface PlatformQuestionRepository extends JpaRepository<PlatformQuestion, String> {

    List<PlatformQuestion> findByBranch(Branch branch);

    // the import's view of what is there: [id, wording, correct_options]
    @Query("select p.id, p.wording, p.correctOptions from PlatformQuestion p")
    List<Object[]> findWordings();
}
