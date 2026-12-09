package com.docuMind.backend.services;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.docuMind.backend.model.Exam;
import com.docuMind.backend.model.enums.ExamStatus;
import com.docuMind.backend.repository.ExamRepository;

// Every minute: the tests whose results were set for a date now past get their key published, their
// sent copies graded and their students told (docs/DESIGN.md D-64). Each one in its own transaction,
// within its own formation; a failure leaves the others to go.
@Component
public class ResultsReleaseJob {

    private static final Logger log = LoggerFactory.getLogger(ResultsReleaseJob.class);

    private final ExamRepository examRepository;
    private final AnswerKeyService answerKeyService;

    public ResultsReleaseJob(ExamRepository examRepository, AnswerKeyService answerKeyService) {
        this.examRepository = examRepository;
        this.answerKeyService = answerKeyService;
    }

    @Scheduled(fixedDelayString = "${app.results.release-check-ms:60000}", initialDelayString = "${app.results.release-check-ms:60000}")
    public void run() {
        releaseDue(Instant.now());
    }

    // how many were released
    public int releaseDue(Instant now) {
        int released = 0;
        for (Exam exam : examRepository.findByStatusAndKeyPublishedAtIsNullAndKeyReleaseAtLessThanEqual(ExamStatus.PUBLISHED, now)) {
            try {
                if (answerKeyService.releaseScheduled(exam.getId(), now))
                    released++;
            } catch (RuntimeException e) {
                log.warn("results of exam {} not released", exam.getId(), e);
            }
        }
        if (released > 0)
            log.info("results released for {} test(s)", released);
        return released;
    }
}
