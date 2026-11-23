package com.docuMind.backend.services;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.exception.ConflictException;
import com.docuMind.backend.exception.NotFoundException;
import com.docuMind.backend.model.AnswerKey;
import com.docuMind.backend.model.Exam;
import com.docuMind.backend.model.ExamForms.KeyRow;
import com.docuMind.backend.model.ExamForms.KeyView;
import com.docuMind.backend.model.ExamQuestion;
import com.docuMind.backend.repository.AnswerKeyRepository;
import com.docuMind.backend.repository.ExamQuestionRepository;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.SubmissionRepository;
import com.docuMind.backend.security.CurrentUser;

// The answer key of an exam (docs/DESIGN.md §3 rules 3, 6, 7). Staff enter it (or, slice 4, check the
// draft read from the answer PDF) and publish it; once published, every change re-grades the graded
// attempts. A student sees it only once it is published AND their own submission is GRADED.
@Service
public class AnswerKeyService {

    private final ExamRepository examRepository;
    private final ExamQuestionRepository questionRepository;
    private final AnswerKeyRepository answerKeyRepository;
    private final SubmissionRepository submissionRepository;
    private final RegradeService regradeService;
    private final ExamService examService;
    private final CurrentUser currentUser;

    public AnswerKeyService(ExamRepository examRepository, ExamQuestionRepository questionRepository,
                            AnswerKeyRepository answerKeyRepository, SubmissionRepository submissionRepository,
                            RegradeService regradeService, ExamService examService, CurrentUser currentUser) {
        this.examRepository = examRepository;
        this.questionRepository = questionRepository;
        this.answerKeyRepository = answerKeyRepository;
        this.submissionRepository = submissionRepository;
        this.regradeService = regradeService;
        this.examService = examService;
        this.currentUser = currentUser;
    }

    @Transactional(readOnly = true)
    public KeyView get(String examId) {
        Exam exam = examService.visibleExam(examId);
        if (!examService.isStaff()) {
            boolean graded = submissionRepository.findByExamIdAndStudentId(examId, currentUser.userId())
                .filter(s -> s.isGraded()).isPresent();
            if (!exam.isKeyPublished() || !graded)
                throw new AccessDeniedException("Le corrigé sera visible après votre correction.");
        }
        return view(exam, answerKeyRepository.findByExamIdOrderByQuestionNo(examId));
    }

    // The whole key (rows absent = not entered yet). A cancelled question may keep its letters.
    // Once the key is published, every question needs a row and the graded attempts are re-graded.
    @Transactional
    public KeyView replace(String examId, List<KeyRow> rows) {
        Exam exam = examRepository.lockForWrite(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        Map<Integer, ExamQuestion> questions = questionRepository.findByExamIdOrderByQuestionNo(examId).stream()
            .collect(Collectors.toMap(ExamQuestion::getQuestionNo, Function.identity()));
        List<AnswerKey> key = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (KeyRow row : rows) {
            ExamQuestion q = questions.get(row.questionNo());
            if (q == null)
                throw new IllegalArgumentException("La question n° " + row.questionNo() + " n'existe pas dans ce test.");
            if (!seen.add(row.questionNo()))
                throw new IllegalArgumentException("La question n° " + row.questionNo() + " apparaît deux fois.");
            String letters = AnswerNormaliser.normalise(row.correctOptions(), q.getOptions().size());
            if (!row.cancelled() && letters.isEmpty())
                throw new IllegalArgumentException("Question n° " + row.questionNo()
                    + " : cochez au moins une bonne réponse, ou annulez la question.");
            key.add(new AnswerKey(examId, row.questionNo(), letters, row.cancelled()));
        }
        if (exam.isKeyPublished() && seen.size() != questions.size())
            throw new IllegalArgumentException("Le corrigé est publié : chaque question doit avoir sa réponse "
                + "(ou être annulée). Manquantes : " + missing(questions.keySet(), seen) + ".");
        answerKeyRepository.deleteAllOfExam(examId);
        answerKeyRepository.saveAll(key);
        if (exam.isKeyPublished()) {
            answerKeyRepository.flush();
            regradeService.regradeExam(examId);
        }
        return view(exam, key);
    }

    // students can be graded from now on (one-way). Needs the exam published and every question answered
    @Transactional
    public KeyView publish(String examId) {
        Exam exam = examRepository.lockForWrite(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        List<AnswerKey> key = answerKeyRepository.findByExamIdOrderByQuestionNo(examId);
        if (exam.isKeyPublished())
            return view(exam, key);
        if (!exam.isPublished())
            throw new ConflictException("Publiez d'abord le test.");
        Set<Integer> all = questionRepository.findByExamIdOrderByQuestionNo(examId).stream()
            .map(ExamQuestion::getQuestionNo).collect(Collectors.toSet());
        Set<Integer> answered = key.stream().map(AnswerKey::getQuestionNo).collect(Collectors.toSet());
        if (!answered.containsAll(all))
            throw new IllegalArgumentException("Il manque la réponse des questions " + missing(all, answered) + ".");
        exam.setKeyPublishedAt(Instant.now());
        return view(examRepository.save(exam), key);
    }

    private static KeyView view(Exam exam, List<AnswerKey> key) {
        return new KeyView(exam.isKeyPublished(), exam.getKeyPublishedAt(), key.stream().map(KeyRow::of).toList());
    }

    private static String missing(Set<Integer> all, Set<Integer> present) {
        return all.stream().filter(n -> !present.contains(n)).sorted().map(String::valueOf).collect(Collectors.joining(", "));
    }
}
