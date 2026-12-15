package com.docuMind.backend.services;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.model.AnswerKey;
import com.docuMind.backend.model.BaseAttempt;
import com.docuMind.backend.model.Submission;
import com.docuMind.backend.model.enums.AttemptStatus;
import com.docuMind.backend.repository.AnswerKeyRepository;
import com.docuMind.backend.repository.PracticeAttemptRepository;
import com.docuMind.backend.repository.SubmissionRepository;
import com.docuMind.backend.services.NotificationService.ScoreChange;

// Rule 7: when a published key changes (a fix, a cancellation), every GRADED submission and practice
// attempt of the exam is graded again with it, in the same transaction as the change. IN_PROGRESS
// and SUBMITTED attempts are not touched: they are graded with the current key when sent, or when the
// key is published (gradeSubmitted).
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

    // Every graded attempt again; answers the submissions whose official score changed (their students
    // are told, D-60). The caller holds the exam's write lock
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ScoreChange> regradeExam(String examId) {
        List<AnswerKey> key = answerKeyRepository.findByExamIdOrderByQuestionNo(examId);
        List<ScoreChange> changed = new ArrayList<>();
        for (Submission s : submissionRepository.findByExamIdAndStatus(examId, AttemptStatus.GRADED)) {
            int oldScore = s.getScore(), oldTotal = s.getTotal();
            regrade(s, key);
            if (s.getScore() != oldScore || s.getTotal() != oldTotal)
                changed.add(new ScoreChange(s, oldScore, oldTotal));
        }
        for (BaseAttempt attempt : practiceAttemptRepository.findByExamIdAndStatus(examId, AttemptStatus.GRADED))
            regrade(attempt, key);
        return changed;
    }

    // The key was just published: every sent submission is graded with it (D-57), so the students who
    // sent theirs see their report. The caller holds the exam's write lock
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Submission> gradeSubmitted(String examId) {
        List<AnswerKey> key = answerKeyRepository.findByExamIdOrderByQuestionNo(examId);
        List<Submission> graded = submissionRepository.findByExamIdAndStatus(examId, AttemptStatus.SUBMITTED);
        for (Submission s : graded) {
            GradingService.Grade grade = gradingService.grade(s.getAnswers(), key);
            s.grade(grade.score(), grade.total());
        }
        return graded;
    }

    // an attempt on my mistakes (D-68) stays scored out of its own questions
    private int regrade(BaseAttempt attempt, List<AnswerKey> key) {
        GradingService.Grade grade = gradingService.grade(attempt.getAnswers(), AttemptService.covered(key, attempt));
        attempt.regrade(grade.score(), grade.total());
        return 1;
    }
}
