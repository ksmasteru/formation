package com.docuMind.backend.services;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.model.AnswerKey;
import com.docuMind.backend.model.BaseAttempt;
import com.docuMind.backend.model.enums.AttemptStatus;
import com.docuMind.backend.repository.AnswerKeyRepository;
import com.docuMind.backend.repository.PracticeAttemptRepository;
import com.docuMind.backend.repository.SubmissionRepository;

// Rule 7: when a published key changes (a fix, a cancellation), every GRADED submission and practice
// attempt of the exam is graded again with it, in the same transaction as the change. IN_PROGRESS
// attempts are not touched: they are graded with the current key when the student asks.
@Service
public class RegradeService {

    private final AnswerKeyRepository answerKeyRepository;
    private final SubmissionRepository submissionRepository;
    private final PracticeAttemptRepository practiceAttemptRepository;
    private final GradingService gradingService;

    public RegradeService(AnswerKeyRepository answerKeyRepository, SubmissionRepository submissionRepository,
                          PracticeAttemptRepository practiceAttemptRepository, GradingService gradingService) {
        this.answerKeyRepository = answerKeyRepository;
        this.submissionRepository = submissionRepository;
        this.practiceAttemptRepository = practiceAttemptRepository;
        this.gradingService = gradingService;
    }

    // the number of attempts re-graded; the caller holds the exam's write lock
    @Transactional(propagation = Propagation.MANDATORY)
    public int regradeExam(String examId) {
        List<AnswerKey> key = answerKeyRepository.findByExamIdOrderByQuestionNo(examId);
        int count = 0;
        for (BaseAttempt attempt : submissionRepository.findByExamIdAndStatus(examId, AttemptStatus.GRADED))
            count += regrade(attempt, key);
        for (BaseAttempt attempt : practiceAttemptRepository.findByExamIdAndStatus(examId, AttemptStatus.GRADED))
            count += regrade(attempt, key);
        return count;
    }

    private int regrade(BaseAttempt attempt, List<AnswerKey> key) {
        GradingService.Grade grade = gradingService.grade(attempt.getAnswers(), key);
        attempt.regrade(grade.score(), grade.total());
        return 1;
    }
}
