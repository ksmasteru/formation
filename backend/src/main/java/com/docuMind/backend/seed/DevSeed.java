package com.docuMind.backend.seed;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.docuMind.backend.model.AnswerKey;
import com.docuMind.backend.model.Exam;
import com.docuMind.backend.model.ExamQuestion;
import com.docuMind.backend.model.FileContent;
import com.docuMind.backend.model.FileEntity;
import com.docuMind.backend.model.Submission;
import com.docuMind.backend.model.Tenant;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.ExamStatus;
import com.docuMind.backend.model.enums.FileKind;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.repository.AnswerKeyRepository;
import com.docuMind.backend.repository.DocumentRepository;
import com.docuMind.backend.repository.ExamQuestionRepository;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.FileContentRepository;
import com.docuMind.backend.repository.SubmissionRepository;
import com.docuMind.backend.repository.TenantRepository;
import com.docuMind.backend.repository.UserRepository;
import com.docuMind.backend.services.AnswerNormaliser;
import com.docuMind.backend.services.GradingService;

// Dev seed (docs/EXAM_PLAN.md slice 5), only with the "dev-seed" profile (SPRING_PROFILES_ACTIVE=
// dev-seed), never by default. At startup it puts the invented DemoExam into the formation named
// app.dev-seed.formation: published, its key published with one question cancelled, its test PDF,
// and a graded submission for app.dev-seed.student. No OpenAI call (no extraction runs).
//
// It runs outside any request, so there is no CurrentUser: the formation is found by its name and
// every other row hangs off it. Idempotent: if the formation already has an exam with this title,
// it does nothing. The formation, its owner and the student must exist (they are not created here,
// so no account or password comes from the seed); if one is missing it logs why and does nothing.
@Component
@Profile("dev-seed")
public class DevSeed implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DevSeed.class);

    // examId: the seeded exam (new or already there), null when nothing could be seeded
    public record Result(boolean created, String examId, String message) {}

    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final ExamRepository examRepository;
    private final ExamQuestionRepository questionRepository;
    private final AnswerKeyRepository answerKeyRepository;
    private final SubmissionRepository submissionRepository;
    private final DocumentRepository documentRepository;
    private final FileContentRepository fileContentRepository;
    private final GradingService gradingService;
    private final TransactionTemplate tx;
    private final String formationName;
    private final String studentEmail;

    public DevSeed(TenantRepository tenantRepository, UserRepository userRepository, ExamRepository examRepository,
                   ExamQuestionRepository questionRepository, AnswerKeyRepository answerKeyRepository,
                   SubmissionRepository submissionRepository, DocumentRepository documentRepository,
                   FileContentRepository fileContentRepository, GradingService gradingService, TransactionTemplate tx,
                   @Value("${app.dev-seed.formation:Formation de test}") String formationName,
                   @Value("${app.dev-seed.student:student@gmail.com}") String studentEmail) {
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.examRepository = examRepository;
        this.questionRepository = questionRepository;
        this.answerKeyRepository = answerKeyRepository;
        this.submissionRepository = submissionRepository;
        this.documentRepository = documentRepository;
        this.fileContentRepository = fileContentRepository;
        this.gradingService = gradingService;
        this.tx = tx;
        this.formationName = formationName;
        this.studentEmail = studentEmail;
    }

    @Override
    public void run(String... args) {
        Result result = seed(formationName, studentEmail);
        if (result.examId() == null)
            log.warn("dev-seed: nothing seeded. {}", result.message());
        else
            log.info("dev-seed: {} (exam {})", result.message(), result.examId());
    }

    public Result seed(String formation, String studentEmail) {
        return tx.execute(status -> {
            List<Tenant> tenants = tenantRepository.findByName(formation);
            if (tenants.size() != 1)
                return skipped(tenants.isEmpty() ? "No formation named \"" + formation + "\"."
                    : tenants.size() + " formations are named \"" + formation + "\".");
            String tenantId = tenants.get(0).getId();

            Optional<Exam> existing = examRepository.findFirstByTenantIdAndTitle(tenantId, DemoExam.TITLE);
            if (existing.isPresent())
                return new Result(false, existing.get().getId(), "\"" + DemoExam.TITLE + "\" is already there");

            Optional<User> owner = userRepository.findFirstByTenantIdAndRole(tenantId, UserRole.OWNER);
            if (owner.isEmpty())
                return skipped("The formation \"" + formation + "\" has no owner.");
            Optional<User> student = userRepository.findByEmailAndTenantId(studentEmail, tenantId)
                .filter(u -> u.getRole() == UserRole.STUDENT);
            if (student.isEmpty())
                return skipped("No student " + studentEmail + " in \"" + formation + "\".");

            String examId = insert(tenantId, owner.get().getId(), student.get().getId());
            return new Result(true, examId, "\"" + DemoExam.TITLE + "\" added to \"" + formation + "\"");
        });
    }

    private static Result skipped(String why) {
        return new Result(false, null, why);
    }

    private String insert(String tenantId, String ownerId, String studentId) {
        byte[] pdf = DemoExam.pdf();
        FileEntity file = documentRepository.save(new FileEntity(DemoExam.FILE_NAME, "application/pdf", pdf.length,
            FileKind.QCM, tenantId, ownerId));
        fileContentRepository.save(new FileContent(file.getId(), pdf));

        Instant now = Instant.now();
        Exam exam = new Exam(tenantId, DemoExam.TITLE, file.getId(), ExamStatus.PUBLISHED, ownerId);
        exam.setExtractionWarnings(List.of());
        exam.setPublishedAt(now);
        exam.setKeyPublishedAt(now);
        examRepository.save(exam);

        List<ExamQuestion> questions = questionRepository.saveAll(DemoExam.questions(exam.getId()));
        List<AnswerKey> key = answerKeyRepository.saveAll(DemoExam.key(exam.getId()));

        Submission submission = new Submission(tenantId, exam.getId(), studentId);
        submission.setAnswers(AnswerNormaliser.normaliseAll(DemoExam.answers(), questions));
        submission.submit();
        GradingService.Grade grade = gradingService.grade(submission.getAnswers(), key);
        submission.grade(grade.score(), grade.total());
        submissionRepository.save(submission);
        return exam.getId();
    }
}
