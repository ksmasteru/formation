package com.docuMind.backend.services;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.exception.ConflictException;
import com.docuMind.backend.exception.NotFoundException;
import com.docuMind.backend.model.AnswerKey;
import com.docuMind.backend.model.Exam;
import com.docuMind.backend.model.ExamForms.ExamDetail;
import com.docuMind.backend.model.ExamForms.ResultsInput;
import com.docuMind.backend.model.ExamForms.KeyRow;
import com.docuMind.backend.model.ExamForms.KeyView;
import com.docuMind.backend.model.ExamQuestion;
import com.docuMind.backend.model.enums.ExamStatus;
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

    private static final Logger log = LoggerFactory.getLogger(AnswerKeyService.class);

    private final ExamRepository examRepository;
    private final ExamQuestionRepository questionRepository;
    private final AnswerKeyRepository answerKeyRepository;
    private final SubmissionRepository submissionRepository;
    private final RegradeService regradeService;
    private final ExamService examService;
    private final CurrentUser currentUser;
    private final NotificationService notificationService;

    public AnswerKeyService(ExamRepository examRepository, ExamQuestionRepository questionRepository,
                            AnswerKeyRepository answerKeyRepository, SubmissionRepository submissionRepository,
                            RegradeService regradeService, ExamService examService, CurrentUser currentUser,
                            NotificationService notificationService) {
        this.notificationService = notificationService;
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
        if (exam.isResultsSet() && seen.size() != questions.size())
            throw new IllegalArgumentException((exam.isKeyPublished() ? "Le corrigé est publié" : "La publication des résultats est programmée")
                + " : chaque question doit avoir sa réponse (ou être annulée). Manquantes : " + missing(questions.keySet(), seen) + ".");
        answerKeyRepository.deleteAllOfExam(examId);
        answerKeyRepository.saveAll(key);
        if (exam.isKeyPublished()) {
            answerKeyRepository.flush();
            notificationService.scoresChanged(exam, regradeService.regradeExam(examId));
        }
        return view(exam, key);
    }

    // The results now (one-way): the key is published, students can be graded. Needs the exam published
    // and every question answered. Same as choosing "Dès maintenant" (D-64)
    @Transactional
    public KeyView publish(String examId) {
        Exam exam = examRepository.lockForWrite(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        List<AnswerKey> key = answerKeyRepository.findByExamIdOrderByQuestionNo(examId);
        if (exam.isKeyPublished())
            return view(exam, key);
        if (!exam.isPublished())
            throw new ConflictException("Publiez d'abord le test.");
        requireComplete(examId);
        release(exam);
        return view(exam, key);
    }

    // ---- when the results go out (D-64) ----

    // The test published under its title (D-72: given last; null keeps it), and, when its key is complete,
    // when its results go out: that choice is then required (now, or a date to come). With a key not
    // complete yet, it is made later (setResults).
    @Transactional
    public ExamDetail publishTest(String examId, String title, ResultsInput results) {
        Exam exam = examRepository.lockForWrite(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        // a draft ready to publish, with questions all answered: anything else gets ExamService's own answer
        boolean choose = exam.getStatus() == ExamStatus.DRAFT && !exam.isKeyPublished()
            && !questionRepository.findByExamIdOrderByQuestionNo(examId).isEmpty() && missingAnswers(examId).isEmpty();
        if (choose)
            validate(results);
        examService.publish(examId, title);
        if (choose)
            apply(exam, results);
        return examService.get(examId);
    }

    // the results' time chosen or changed, or released now; once the test is published, the key complete
    // and the results not out yet
    @Transactional
    public ExamDetail setResults(String examId, ResultsInput results) {
        Exam exam = examRepository.lockForWrite(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        if (!exam.isPublished())
            throw new ConflictException("Publiez d'abord le test : le choix des résultats se fait en même temps.");
        if (exam.isKeyPublished())
            throw new ConflictException("Les résultats sont déjà publiés.");
        requireComplete(examId);
        validate(results);
        apply(exam, results);
        return examService.get(examId);
    }

    // A release that is due (ResultsReleaseJob): outside any request, so within the exam's own formation.
    // False when there is nothing to do (released meanwhile, date moved, key incomplete).
    @Transactional
    public boolean releaseScheduled(String examId, Instant now) {
        Exam found = examRepository.findById(examId).orElse(null);
        if (found == null)
            return false;
        Exam exam = examRepository.lockForWrite(examId, found.getTenantId()).orElse(null);
        if (exam == null || !exam.isPublished() || exam.isKeyPublished() || exam.getKeyReleaseAt() == null
                || exam.getKeyReleaseAt().isAfter(now))
            return false;
        if (!missingAnswers(examId).isEmpty()) {   // the guards keep it complete; never published half
            log.warn("results of exam {} not released: the key is incomplete", examId);
            return false;
        }
        release(exam);
        return true;
    }

    private static void validate(ResultsInput results) {
        if (results == null || (!results.now() && results.at() == null))
            throw new IllegalArgumentException("Choisissez quand les étudiants verront leurs résultats : dès maintenant, "
                + "ou à une date et une heure.");
        if (!results.now() && !results.at().isAfter(Instant.now()))
            throw new IllegalArgumentException("Choisissez une date et une heure à venir pour les résultats.");
        if (!results.now() && results.at().isAfter(Instant.now().plus(Duration.ofDays(366))))
            throw new IllegalArgumentException("La date des résultats est à plus d'un an.");
    }

    private void apply(Exam exam, ResultsInput results) {
        if (results.now())
            release(exam);
        else {
            exam.setKeyReleaseAt(results.at());
            examRepository.save(exam);
        }
    }

    // the key published: the copies already sent are graded now (D-57), and their students told (D-60)
    private void release(Exam exam) {
        exam.setKeyPublishedAt(Instant.now());
        answerKeyRepository.flush();
        notificationService.copiesGraded(exam, regradeService.gradeSubmitted(exam.getId()));
        examRepository.save(exam);
    }

    private void requireComplete(String examId) {
        List<Integer> missing = missingAnswers(examId);
        if (!missing.isEmpty())
            throw new IllegalArgumentException("Il manque la réponse des questions "
                + missing.stream().map(String::valueOf).collect(Collectors.joining(", ")) + ".");
    }

    // the questions with no key row yet
    private List<Integer> missingAnswers(String examId) {
        Set<Integer> answered = answerKeyRepository.findByExamIdOrderByQuestionNo(examId).stream()
            .map(AnswerKey::getQuestionNo).collect(Collectors.toSet());
        return questionRepository.findByExamIdOrderByQuestionNo(examId).stream().map(ExamQuestion::getQuestionNo)
            .filter(n -> !answered.contains(n)).sorted().toList();
    }

    private static KeyView view(Exam exam, List<AnswerKey> key) {
        return new KeyView(exam.isKeyPublished(), exam.getKeyPublishedAt(), key.stream().map(KeyRow::of).toList());
    }

    private static String missing(Set<Integer> all, Set<Integer> present) {
        return all.stream().filter(n -> !present.contains(n)).sorted().map(String::valueOf).collect(Collectors.joining(", "));
    }
}
