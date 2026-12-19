package com.docuMind.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.docuMind.backend.model.Tenant;
import com.docuMind.backend.services.PlatformBankImport;
import com.docuMind.backend.services.ResultsReleaseJob;
import com.docuMind.backend.services.QcmText;
import com.docuMind.backend.support.TestPdfs;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.TenantRepository;
import com.docuMind.backend.repository.UserRepository;
import com.docuMind.backend.security.JwtService;
import com.docuMind.backend.seed.DemoExam;
import com.docuMind.backend.services.DocxText;
import com.docuMind.backend.support.TestDocx;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

// The exams through HTTP against the compose Postgres (database formation_test): the real security
// chain, services, row locks, native inserts and V2's constraints (docs/EXAM_PLAN.md slice 1d).
// Each test makes two formations of its own (A with an owner, an assistant and two students; B with
// an owner and a student) and deletes their rows afterwards.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dbtest")
@Tag("db")
class ExamFlowTest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwtService;
    @Autowired TenantRepository tenantRepository;
    @Autowired UserRepository userRepository;
    @Autowired ExamRepository examRepository;
    @Autowired JdbcTemplate jdbc;
    @Autowired ResultsReleaseJob releaseJob;
    @Autowired PlatformBankImport platformImport;
    @Autowired ObjectMapper json;
    @MockitoBean ChatModel chatModel;   // never a real OpenAI call from the tests

    record Member(String id, String bearer) {}

    String tenantA, tenantB;
    Member ownerA, assistantA, studentA1, studentA2, ownerB, studentB;

    // three questions with 4, 4 and 3 options
    static final String QUESTIONS = """
        {"questions": [
          {"sourceNo": 1, "context": "Un patient de 60 ans.", "stem": "Q1 ?", "options": ["a1", "b1", "c1", "d1"]},
          {"sourceNo": 2, "stem": "Q2 ?", "options": ["a2", "b2", "c2", "d2"]},
          {"sourceNo": 3, "stem": "Q3 ?", "options": ["a3", "b3", "c3"]}
        ]}""";

    @BeforeEach
    void formations() {
        tenantA = tenantRepository.save(new Tenant("Formation A (test)")).getId();
        tenantB = tenantRepository.save(new Tenant("Formation B (test)")).getId();
        ownerA = member(tenantA, UserRole.OWNER);
        assistantA = member(tenantA, UserRole.ASSISTANT);
        studentA1 = member(tenantA, UserRole.STUDENT);
        studentA2 = member(tenantA, UserRole.STUDENT);
        ownerB = member(tenantB, UserRole.OWNER);
        studentB = member(tenantB, UserRole.STUDENT);
    }

    @AfterEach
    void cleanUp() {
        for (String t : new String[] { tenantA, tenantB }) {
            jdbc.update("delete from practice_attempt where tenant_id = ?", t);
            jdbc.update("delete from submission where tenant_id = ?", t);
            jdbc.update("delete from exam where tenant_id = ?", t);   // its questions, key and themes cascade
            jdbc.update("delete from course where tenant_id = ?", t);
            jdbc.update("delete from theme where tenant_id = ?", t);
            jdbc.update("delete from announcement where tenant_id = ?", t);   // its notifications cascade
            jdbc.update("delete from file_contents where id in (select id from files where tenant_id = ?)", t);
            jdbc.update("delete from files where tenant_id = ?", t);
            jdbc.update("delete from users where tenant_id = ?", t);
            jdbc.update("delete from tenant where id = ?", t);
        }
    }

    // ---- the whole flow ----

    @Test
    void aStudentAnswersAPublishedExamAndIsGradedOnceTheKeyIsPublished() throws Exception {
        String exam = publishedExam();

        as(studentA1, get("/api/v1/exams")).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].id").value(exam))
            .andExpect(jsonPath("$[0].questionCount").value(3))
            .andExpect(jsonPath("$[0].mySubmission").value(nullValue()));
        as(studentA1, get("/api/v1/exams/" + exam)).andExpect(status().isOk())
            .andExpect(jsonPath("$.questions.length()").value(3))
            .andExpect(jsonPath("$.questions[0].context").value("Un patient de 60 ans."))
            .andExpect(jsonPath("$.questions[2].options.length()").value(3));
        as(studentA1, get("/api/v1/exams/" + exam + "/submission")).andExpect(status().isNotFound());

        // autosave: letters sorted and upper-cased, blanks left out
        answers(studentA1, "/api/v1/exams/" + exam + "/submission/answers", "{\"1\": \"a\", \"2\": \"ba\", \"3\": \"\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
            .andExpect(jsonPath("$.answers.1").value("A"))
            .andExpect(jsonPath("$.answers.2").value("AB"))
            .andExpect(jsonPath("$.answers.3").doesNotExist());
        as(studentA1, post("/api/v1/exams/" + exam + "/submission/grade")).andExpect(status().isConflict());

        key(ownerA, exam, "{\"questionNo\": 1, \"correctOptions\": \"A\"}, {\"questionNo\": 2, \"correctOptions\": \"BA\"},"
            + " {\"questionNo\": 3, \"correctOptions\": \"C\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.published").value(false))
            .andExpect(jsonPath("$.rows[1].correctOptions").value("AB"));
        as(studentA1, get("/api/v1/exams/" + exam + "/key")).andExpect(status().isForbidden());
        as(assistantA, post("/api/v1/exams/" + exam + "/key/publish")).andExpect(status().isOk())
            .andExpect(jsonPath("$.published").value(true));

        as(studentA1, post("/api/v1/exams/" + exam + "/submission/grade")).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("GRADED"))
            .andExpect(jsonPath("$.score").value(2))
            .andExpect(jsonPath("$.total").value(3));
        // grading again changes nothing; the answers are frozen
        as(studentA1, post("/api/v1/exams/" + exam + "/submission/grade")).andExpect(status().isOk())
            .andExpect(jsonPath("$.score").value(2));
        answers(studentA1, "/api/v1/exams/" + exam + "/submission/answers", "{\"3\": \"C\"}").andExpect(status().isConflict());

        as(studentA1, get("/api/v1/exams/" + exam + "/key")).andExpect(status().isOk())
            .andExpect(jsonPath("$.rows.length()").value(3));
        as(studentA1, get("/api/v1/exams")).andExpect(jsonPath("$[0].mySubmission.status").value("GRADED"))
            .andExpect(jsonPath("$[0].mySubmission.score").value(2));
    }

    @Test
    void answersAreCheckedAgainstTheQuestions() throws Exception {
        String exam = publishedExam();
        String url = "/api/v1/exams/" + exam + "/submission/answers";
        answers(studentA1, url, "{\"3\": \"D\"}").andExpect(status().isBadRequest());   // question 3 has A to C
        answers(studentA1, url, "{\"9\": \"A\"}").andExpect(status().isBadRequest());
        as(studentA1, put(url).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        // a refused save creates no submission
        assertThat(count("select count(*) from submission where exam_id = ?", exam)).isZero();
    }

    // ---- who sees what ----

    @Test
    void aStudentSeesOnlyPublishedExams() throws Exception {
        String exam = draftWithQuestions();

        as(studentA1, get("/api/v1/exams")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        as(studentA1, get("/api/v1/exams/" + exam)).andExpect(status().isNotFound());
        as(studentA1, get("/api/v1/exams/" + exam + "/test-pdf")).andExpect(status().isForbidden());   // never (D-51)
        as(studentA1, get("/api/v1/exams/" + exam + "/key")).andExpect(status().isNotFound());
        answers(studentA1, "/api/v1/exams/" + exam + "/submission/answers", "{\"1\": \"A\"}").andExpect(status().isNotFound());
        as(studentA1, post("/api/v1/exams/" + exam + "/practice")).andExpect(status().isNotFound());
        as(ownerA, get("/api/v1/exams")).andExpect(jsonPath("$[0].status").value("DRAFT"));

        as(ownerA, post("/api/v1/exams/" + exam + "/publish")).andExpect(status().isOk());
        as(studentA1, get("/api/v1/exams/" + exam)).andExpect(status().isOk())
            .andExpect(jsonPath("$.locked").value(false))
            .andExpect(jsonPath("$.extractionError").value(nullValue()));
        // students answer in the app: the PDF, which may hold the RÉPONSES section, stays with staff
        as(studentA1, get("/api/v1/exams/" + exam + "/test-pdf")).andExpect(status().isForbidden());
        as(assistantA, get("/api/v1/exams/" + exam + "/test-pdf")).andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.APPLICATION_PDF));
    }

    @Test
    void onlyTheOwnerAndAssistantsManageExams() throws Exception {
        String exam = publishedExam();
        as(studentA1, multipart("/api/v1/exams").file(pdf("test.pdf")).param("title", "Test")).andExpect(status().isForbidden());
        as(studentA1, put("/api/v1/exams/" + exam + "/questions").contentType(MediaType.APPLICATION_JSON).content(QUESTIONS))
            .andExpect(status().isForbidden());
        as(studentA1, post("/api/v1/exams/" + exam + "/publish")).andExpect(status().isForbidden());
        as(studentA1, delete("/api/v1/exams/" + exam)).andExpect(status().isForbidden());
        key(studentA1, exam, "{\"questionNo\": 1, \"correctOptions\": \"A\"}").andExpect(status().isForbidden());
        as(studentA1, post("/api/v1/exams/" + exam + "/key/publish")).andExpect(status().isForbidden());
        as(studentA1, multipart(HttpMethod.PUT, "/api/v1/exams/" + exam + "/answer-pdf").file(pdf("c.pdf")))
            .andExpect(status().isForbidden());
        as(studentA1, multipart(HttpMethod.PUT, "/api/v1/exams/" + exam + "/test-pdf").file(pdf("t.pdf")))
            .andExpect(status().isForbidden());

        // the attempts are the students' own: staff don't use these routes
        as(ownerA, get("/api/v1/exams/" + exam + "/submission")).andExpect(status().isForbidden());
        answers(assistantA, "/api/v1/exams/" + exam + "/submission/answers", "{\"1\": \"A\"}").andExpect(status().isForbidden());
        as(ownerA, get("/api/v1/exams/" + exam + "/practice")).andExpect(status().isForbidden());
        as(ownerA, post("/api/v1/exams/" + exam + "/practice")).andExpect(status().isForbidden());

        // an assistant creates and edits exams like the owner
        String byAssistant = createExam(assistantA);
        as(assistantA, put("/api/v1/exams/" + byAssistant + "/questions").contentType(MediaType.APPLICATION_JSON).content(QUESTIONS))
            .andExpect(status().isOk());
    }

    @Test
    void anotherFormationsExamIsA404() throws Exception {
        String exam = publishedExamWithPublishedKey();
        String practice = gradedThenPractice(studentA1, exam);

        as(ownerB, get("/api/v1/exams")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        as(ownerB, get("/api/v1/exams/" + exam)).andExpect(status().isNotFound());
        as(ownerB, put("/api/v1/exams/" + exam + "/questions").contentType(MediaType.APPLICATION_JSON).content(QUESTIONS))
            .andExpect(status().isNotFound());
        as(ownerB, post("/api/v1/exams/" + exam + "/publish")).andExpect(status().isNotFound());
        as(ownerB, delete("/api/v1/exams/" + exam)).andExpect(status().isNotFound());
        as(ownerB, get("/api/v1/exams/" + exam + "/test-pdf")).andExpect(status().isNotFound());
        as(ownerB, get("/api/v1/exams/" + exam + "/key")).andExpect(status().isNotFound());
        key(ownerB, exam, "{\"questionNo\": 1, \"correctOptions\": \"B\"}").andExpect(status().isNotFound());
        as(ownerB, multipart(HttpMethod.PUT, "/api/v1/exams/" + exam + "/answer-pdf").file(pdf("c.pdf")))
            .andExpect(status().isNotFound());

        as(studentB, get("/api/v1/exams/" + exam)).andExpect(status().isNotFound());
        answers(studentB, "/api/v1/exams/" + exam + "/submission/answers", "{\"1\": \"A\"}").andExpect(status().isNotFound());
        as(studentB, post("/api/v1/exams/" + exam + "/submission/grade")).andExpect(status().isNotFound());
        as(studentB, post("/api/v1/exams/" + exam + "/practice")).andExpect(status().isNotFound());
        answers(studentB, "/api/v1/practice/" + practice + "/answers", "{\"1\": \"A\"}").andExpect(status().isNotFound());
        as(studentB, post("/api/v1/practice/" + practice + "/grade")).andExpect(status().isNotFound());
        // nor another student's attempt in the same formation
        answers(studentA2, "/api/v1/practice/" + practice + "/answers", "{\"1\": \"A\"}").andExpect(status().isNotFound());

        assertThat(count("select count(*) from submission where exam_id = ?", exam)).isEqualTo(1);
    }

    @Test
    void theKeyOpensOnlyAfterTheStudentsOwnGradingAndTheAnswerPdfNever() throws Exception {
        String exam = publishedExamWithPublishedKey();
        as(ownerA, get("/api/v1/exams/" + exam + "/answer-pdf")).andExpect(status().isNotFound());   // not uploaded yet
        as(ownerA, multipart(HttpMethod.PUT, "/api/v1/exams/" + exam + "/answer-pdf").file(pdf("Corrigé.pdf")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.exam.hasAnswerPdf").value(true));

        as(studentA1, get("/api/v1/exams/" + exam + "/answer-pdf")).andExpect(status().isForbidden());
        as(studentA1, get("/api/v1/exams/" + exam + "/key")).andExpect(status().isForbidden());
        answers(studentA1, "/api/v1/exams/" + exam + "/submission/answers", "{\"1\": \"A\"}").andExpect(status().isOk());
        as(studentA1, get("/api/v1/exams/" + exam + "/answer-pdf")).andExpect(status().isForbidden());   // not graded yet

        as(studentA1, post("/api/v1/exams/" + exam + "/submission/grade")).andExpect(status().isOk());
        as(studentA1, get("/api/v1/exams/" + exam + "/key")).andExpect(status().isOk());
        // graded, the student has the key in the report, never the PDF (D-51)
        as(studentA1, get("/api/v1/exams/" + exam + "/answer-pdf")).andExpect(status().isForbidden());

        // the other student hasn't been graded
        as(studentA2, get("/api/v1/exams/" + exam + "/answer-pdf")).andExpect(status().isForbidden());
        as(studentA2, get("/api/v1/exams/" + exam + "/key")).andExpect(status().isForbidden());
        as(assistantA, get("/api/v1/exams/" + exam + "/answer-pdf")).andExpect(status().isOk());
    }

    @Test
    void anExamsPdfsStayOutOfTheGenericFileRoutes() throws Exception {
        String exam = publishedExam();
        as(ownerA, multipart(HttpMethod.PUT, "/api/v1/exams/" + exam + "/answer-pdf").file(pdf("c.pdf"))).andExpect(status().isOk());
        var stored = examRepository.findByIdAndTenantId(exam, tenantA).orElseThrow();

        for (String fileId : List.of(stored.getQcmFileId(), stored.getCorrectionFileId())) {
            as(studentA1, get("/api/v1/files/id/" + fileId)).andExpect(status().isNotFound());
            as(studentA1, get("/api/v1/files/preview/id/" + fileId)).andExpect(status().isNotFound());
            as(ownerA, delete("/api/v1/files/delete/id/" + fileId)).andExpect(status().isConflict());
        }
        as(ownerA, get("/api/v1/files")).andExpect(jsonPath("$.filesCount").value(0));
    }

    // ---- practice ----

    @Test
    void practiceOpensOnceTheSubmissionIsGradedOneAttemptAtATime() throws Exception {
        String exam = publishedExamWithPublishedKey();
        as(studentA1, post("/api/v1/exams/" + exam + "/practice")).andExpect(status().isConflict());
        answers(studentA1, "/api/v1/exams/" + exam + "/submission/answers", "{\"1\": \"A\", \"2\": \"AB\", \"3\": \"C\"}");
        as(studentA1, post("/api/v1/exams/" + exam + "/practice")).andExpect(status().isConflict());   // not graded yet
        as(studentA1, post("/api/v1/exams/" + exam + "/submission/grade")).andExpect(jsonPath("$.score").value(3));

        String first = id(as(studentA1, post("/api/v1/exams/" + exam + "/practice")).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("IN_PROGRESS")));
        // the open attempt is returned again
        as(studentA1, post("/api/v1/exams/" + exam + "/practice")).andExpect(jsonPath("$.id").value(first));
        answers(studentA1, "/api/v1/practice/" + first + "/answers", "{\"1\": \"A\"}").andExpect(status().isOk());
        as(studentA1, post("/api/v1/practice/" + first + "/grade")).andExpect(status().isOk())
            .andExpect(jsonPath("$.score").value(1)).andExpect(jsonPath("$.total").value(3));
        answers(studentA1, "/api/v1/practice/" + first + "/answers", "{\"2\": \"AB\"}").andExpect(status().isConflict());

        String second = id(as(studentA1, post("/api/v1/exams/" + exam + "/practice")));
        assertThat(second).isNotEqualTo(first);
        as(studentA1, get("/api/v1/exams/" + exam + "/practice")).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].id").value(second));
        // the official score stays the submission's
        as(studentA1, get("/api/v1/exams/" + exam + "/submission")).andExpect(jsonPath("$.score").value(3));
        as(studentA2, get("/api/v1/exams/" + exam + "/practice")).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void aPracticeQuestionIsCorrectedOnItsOwnThenLocked() throws Exception {
        String exam = publishedExamWithPublishedKey();   // 1: A, 2: AB, 3: C
        String practice = gradedThenPractice(studentA1, exam);
        String q = "/api/v1/practice/" + practice + "/questions/";

        answers(studentA1, "/api/v1/practice/" + practice + "/answers", "{\"2\": \"A\"}").andExpect(status().isOk());
        as(studentA1, post(q + "2/correction")).andExpect(status().isOk())
            .andExpect(jsonPath("$.no").value(2)).andExpect(jsonPath("$.correct").value("AB"))
            .andExpect(jsonPath("$.cancelled").value(false));
        as(studentA1, post(q + "9/correction")).andExpect(status().isNotFound());
        // nobody else's attempt, and no staff route
        as(studentA2, post(q + "2/correction")).andExpect(status().isNotFound());
        as(studentB, post(q + "2/correction")).andExpect(status().isNotFound());
        as(ownerA, post(q + "2/correction")).andExpect(status().isForbidden());

        // the corrected question keeps its answer; the others still change
        answers(studentA1, "/api/v1/practice/" + practice + "/answers", "{\"1\": \"A\", \"2\": \"AB\"}")
            .andExpect(jsonPath("$.answers.1").value("A")).andExpect(jsonPath("$.answers.2").value("A"))
            .andExpect(jsonPath("$.correctedNos[0]").value(2));
        as(studentA1, get("/api/v1/practice/" + practice + "/corrections"))
            .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].correct").value("AB"));

        // on my mistakes (here 2 and 3), only the questions of the attempt
        as(studentA1, post("/api/v1/practice/" + practice + "/grade")).andExpect(jsonPath("$.score").value(1));
        as(studentA1, post(q + "3/correction")).andExpect(status().isConflict());   // graded
        String mistakes = id(as(studentA1, post("/api/v1/exams/" + exam + "/practice/mistakes")));
        as(studentA1, post("/api/v1/practice/" + mistakes + "/questions/1/correction")).andExpect(status().isNotFound());
        as(studentA1, post("/api/v1/practice/" + mistakes + "/questions/3/correction"))
            .andExpect(jsonPath("$.correct").value("C"));
    }

    @Test
    void anExamQuestionIsCorrectedOnceTheKeyIsOutAndThenLocked() throws Exception {
        String hidden = publishedExam();   // no key published
        as(studentA1, post("/api/v1/exams/" + hidden + "/submission/questions/1/correction")).andExpect(status().isConflict());

        String exam = publishedExamWithPublishedKey();   // 1: A, 2: AB, 3: C
        String sub = "/api/v1/exams/" + exam + "/submission";
        // the first click creates the copy
        as(studentA1, post(sub + "/questions/1/correction")).andExpect(status().isOk())
            .andExpect(jsonPath("$.correct").value("A"));
        answers(studentA1, sub + "/answers", "{\"1\": \"A\", \"2\": \"AB\"}")
            .andExpect(jsonPath("$.answers.1").doesNotExist())   // blank when corrected: stays blank
            .andExpect(jsonPath("$.answers.2").value("AB"));
        as(studentA1, get(sub + "/corrections")).andExpect(jsonPath("$[0].no").value(1));
        as(studentA2, get(sub + "/corrections")).andExpect(jsonPath("$.length()").value(0));

        as(studentA1, post(sub + "/submit")).andExpect(jsonPath("$.score").value(1));
        as(studentA1, post(sub + "/questions/2/correction")).andExpect(status().isConflict());   // sent
    }

    @Test
    void practiceOnMyMistakesKeepsToTheQuestionsWrongOrBlankInTheLatestGradedAttempt() throws Exception {
        String exam = publishedExamWithPublishedKey();   // 1: A, 2: AB, 3: C
        as(studentA1, post("/api/v1/exams/" + exam + "/practice/mistakes")).andExpect(status().isConflict());   // not graded
        as(ownerA, post("/api/v1/exams/" + exam + "/practice/mistakes")).andExpect(status().isForbidden());
        answers(studentA1, "/api/v1/exams/" + exam + "/submission/answers", "{\"1\": \"A\", \"2\": \"B\"}");
        as(studentA1, post("/api/v1/exams/" + exam + "/submission/grade")).andExpect(jsonPath("$.score").value(1));
        as(studentA1, get("/api/v1/me/progress")).andExpect(jsonPath("$.rows[0].mistakesToReview").value(2));

        // 2 wrong, 3 blank; the open one is returned again, and a whole-exam attempt can be open beside it
        String first = id(as(studentA1, post("/api/v1/exams/" + exam + "/practice/mistakes")).andExpect(status().isOk())
            .andExpect(jsonPath("$.questionNos.length()").value(2))
            .andExpect(jsonPath("$.questionNos[0]").value(2)).andExpect(jsonPath("$.questionNos[1]").value(3)));
        as(studentA1, post("/api/v1/exams/" + exam + "/practice/mistakes")).andExpect(jsonPath("$.id").value(first));
        String whole = id(as(studentA1, post("/api/v1/exams/" + exam + "/practice"))
            .andExpect(jsonPath("$.questionNos").doesNotExist()));
        assertThat(whole).isNotEqualTo(first);

        // an answer to a question it is not on is refused; scored out of its own 2 questions
        answers(studentA1, "/api/v1/practice/" + first + "/answers", "{\"1\": \"B\", \"2\": \"AB\"}")
            .andExpect(status().isBadRequest());
        answers(studentA1, "/api/v1/practice/" + first + "/answers", "{\"2\": \"AB\", \"3\": \"B\"}")
            .andExpect(status().isOk());
        as(studentA1, post("/api/v1/practice/" + first + "/grade")).andExpect(jsonPath("$.score").value(1))
            .andExpect(jsonPath("$.total").value(2));
        as(studentA1, get("/api/v1/practice/" + first + "/report")).andExpect(jsonPath("$.rows.length()").value(2))
            .andExpect(jsonPath("$.wrong").value(1));
        // what is left: question 3; a mistakes session is not a "best" whole-exam score
        as(studentA1, get("/api/v1/me/progress")).andExpect(jsonPath("$.rows[0].mistakesToReview").value(1))
            .andExpect(jsonPath("$.rows[0].practiceLast.mistakes").value(true))
            .andExpect(jsonPath("$.rows[0].practiceBest").doesNotExist());

        String second = id(as(studentA1, post("/api/v1/exams/" + exam + "/practice/mistakes"))
            .andExpect(jsonPath("$.questionNos.length()").value(1)).andExpect(jsonPath("$.questionNos[0]").value(3)));
        answers(studentA1, "/api/v1/practice/" + second + "/answers", "{\"3\": \"C\"}");
        as(studentA1, post("/api/v1/practice/" + second + "/grade")).andExpect(jsonPath("$.score").value(1))
            .andExpect(jsonPath("$.total").value(1));
        as(studentA1, get("/api/v1/me/progress")).andExpect(jsonPath("$.rows[0].mistakesToReview").value(0));
        as(studentA1, post("/api/v1/exams/" + exam + "/practice/mistakes")).andExpect(status().isConflict());

        // a key change re-grades it out of its own questions still
        key(ownerA, exam, "{\"questionNo\": 1, \"correctOptions\": \"A\"}, {\"questionNo\": 2, \"correctOptions\": \"AB\"},"
            + " {\"questionNo\": 3, \"correctOptions\": \"B\"}").andExpect(status().isOk());
        as(studentA1, get("/api/v1/exams/" + exam + "/practice")).andExpect(jsonPath("$[?(@.id == '" + second + "')].score").value(0))
            .andExpect(jsonPath("$[?(@.id == '" + second + "')].total").value(1));
        // the official score is untouched by practice
        as(studentA1, get("/api/v1/exams/" + exam + "/submission")).andExpect(jsonPath("$.score").value(1));
    }

    @Test
    void theDatabaseKeepsOneOpenPracticeAttemptPerStudent() throws Exception {
        String exam = publishedExam();
        String insert = "insert into practice_attempt (id, tenant_id, exam_id, student_id, answers, status, started_at) "
            + "values (?, ?, ?, ?, cast('{}' as jsonb), ?, now())";
        jdbc.update(insert, UUID.randomUUID().toString(), tenantA, exam, studentA1.id(), "GRADED");
        jdbc.update(insert, UUID.randomUUID().toString(), tenantA, exam, studentA1.id(), "GRADED");
        jdbc.update(insert, UUID.randomUUID().toString(), tenantA, exam, studentA1.id(), "IN_PROGRESS");
        jdbc.update(insert, UUID.randomUUID().toString(), tenantA, exam, studentA2.id(), "IN_PROGRESS");
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID().toString(), tenantA, exam, studentA1.id(), "IN_PROGRESS"))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---- the key ----

    @Test
    void changingAPublishedKeyRegradesEveryGradedAttempt() throws Exception {
        String exam = publishedExamWithPublishedKey();   // 1: A, 2: AB, 3: C
        answers(studentA1, "/api/v1/exams/" + exam + "/submission/answers", "{\"1\": \"A\", \"2\": \"AB\", \"3\": \"B\"}");
        as(studentA1, post("/api/v1/exams/" + exam + "/submission/grade")).andExpect(jsonPath("$.score").value(2));
        String practice = id(as(studentA1, post("/api/v1/exams/" + exam + "/practice")));
        answers(studentA1, "/api/v1/practice/" + practice + "/answers", "{\"3\": \"C\"}");
        as(studentA1, post("/api/v1/practice/" + practice + "/grade")).andExpect(jsonPath("$.score").value(1));
        answers(studentA2, "/api/v1/exams/" + exam + "/submission/answers", "{\"3\": \"B\"}");   // not graded

        // question 3's answer was B
        key(ownerA, exam, "{\"questionNo\": 1, \"correctOptions\": \"A\"}, {\"questionNo\": 2, \"correctOptions\": \"AB\"},"
            + " {\"questionNo\": 3, \"correctOptions\": \"B\"}").andExpect(status().isOk());
        as(studentA1, get("/api/v1/exams/" + exam + "/submission")).andExpect(jsonPath("$.score").value(3))
            .andExpect(jsonPath("$.total").value(3));
        as(studentA1, get("/api/v1/exams/" + exam + "/practice")).andExpect(jsonPath("$[0].score").value(0));

        // question 3 cancelled: out of 2
        key(ownerA, exam, "{\"questionNo\": 1, \"correctOptions\": \"A\"}, {\"questionNo\": 2, \"correctOptions\": \"AB\"},"
            + " {\"questionNo\": 3, \"correctOptions\": \"\", \"cancelled\": true}").andExpect(status().isOk());
        as(studentA1, get("/api/v1/exams/" + exam + "/submission")).andExpect(jsonPath("$.score").value(2))
            .andExpect(jsonPath("$.total").value(2));
        as(studentA2, get("/api/v1/exams/" + exam + "/submission")).andExpect(jsonPath("$.status").value("IN_PROGRESS"))
            .andExpect(jsonPath("$.score").value(nullValue()));

        // once published, every question needs its row
        key(ownerA, exam, "{\"questionNo\": 1, \"correctOptions\": \"A\"}").andExpect(status().isBadRequest());
        as(studentA1, get("/api/v1/exams/" + exam + "/submission")).andExpect(jsonPath("$.score").value(2));
    }

    @Test
    void keyRowsAreChecked() throws Exception {
        String exam = draftWithQuestions();
        key(ownerA, exam, "{\"questionNo\": 3, \"correctOptions\": \"D\"}").andExpect(status().isBadRequest());   // A to C
        key(ownerA, exam, "{\"questionNo\": 9, \"correctOptions\": \"A\"}").andExpect(status().isBadRequest());
        key(ownerA, exam, "{\"questionNo\": 1, \"correctOptions\": \"\"}").andExpect(status().isBadRequest());
        key(ownerA, exam, "{\"questionNo\": 1, \"correctOptions\": \"A\"}, {\"questionNo\": 1, \"correctOptions\": \"B\"}")
            .andExpect(status().isBadRequest());
        // a partial key is fine before publishing; a cancelled question needs no letter
        key(ownerA, exam, "{\"questionNo\": 1, \"correctOptions\": \"a, c\"}, {\"questionNo\": 2, \"cancelled\": true}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rows.length()").value(2))
            .andExpect(jsonPath("$.rows[0].correctOptions").value("AC"));

        // publishing the key needs the exam published, then a row for every question
        as(ownerA, post("/api/v1/exams/" + exam + "/key/publish")).andExpect(status().isConflict());
        as(ownerA, post("/api/v1/exams/" + exam + "/publish")).andExpect(status().isOk());
        as(ownerA, post("/api/v1/exams/" + exam + "/key/publish")).andExpect(status().isBadRequest());
        key(ownerA, exam, "{\"questionNo\": 1, \"correctOptions\": \"AC\"}, {\"questionNo\": 2, \"cancelled\": true},"
            + " {\"questionNo\": 3, \"correctOptions\": \"B\"}").andExpect(status().isOk());
        as(ownerA, post("/api/v1/exams/" + exam + "/key/publish")).andExpect(status().isOk())
            .andExpect(jsonPath("$.published").value(true));
        as(ownerA, post("/api/v1/exams/" + exam + "/key/publish")).andExpect(status().isOk());   // already: no change
    }

    // ---- the questions ----

    @Test
    void keyRowsFollowTheirQuestionsWhenTheListChanges() throws Exception {
        String exam = draftWithQuestions();
        key(ownerA, exam, "{\"questionNo\": 1, \"correctOptions\": \"A\"}, {\"questionNo\": 2, \"correctOptions\": \"D\"},"
            + " {\"questionNo\": 3, \"correctOptions\": \"AC\"}").andExpect(status().isOk());

        // old 3 first, down to 2 options (keeps A of AC); old 2 down to 2 options (D is gone: row
        // dropped); old 1 third; a new question last
        as(ownerA, put("/api/v1/exams/" + exam + "/questions").contentType(MediaType.APPLICATION_JSON).content("""
            {"questions": [
              {"from": 3, "sourceNo": 3, "stem": "Q3 ?", "options": ["a3", "b3"]},
              {"from": 2, "sourceNo": 2, "stem": "Q2 ?", "options": ["a2", "b2"]},
              {"from": 1, "sourceNo": 1, "stem": "Q1 ?", "options": ["a1", "b1", "c1", "d1"]},
              {"stem": "  Q4 ?  ", "options": [" a4 ", "b4"]}
            ]}""")).andExpect(status().isOk())
            .andExpect(jsonPath("$.questions.length()").value(4))
            .andExpect(jsonPath("$.questions[2].stem").value("Q1 ?"))
            .andExpect(jsonPath("$.questions[3].stem").value("Q4 ?"))
            .andExpect(jsonPath("$.questions[3].options[0]").value("a4"));

        JsonNode rows = body(as(ownerA, get("/api/v1/exams/" + exam + "/key"))).get("rows");
        assertThat(rows.size()).isEqualTo(2);
        assertThat(rows.get(0).get("questionNo").asInt()).isEqualTo(1);
        assertThat(rows.get(0).get("correctOptions").asText()).isEqualTo("A");
        assertThat(rows.get(1).get("questionNo").asInt()).isEqualTo(3);
        assertThat(rows.get(1).get("correctOptions").asText()).isEqualTo("A");

        as(ownerA, put("/api/v1/exams/" + exam + "/questions").contentType(MediaType.APPLICATION_JSON)
            .content("{\"questions\": [{\"stem\": \"Q ?\", \"options\": [\"seule\"]}]}")).andExpect(status().isBadRequest());
        as(ownerA, put("/api/v1/exams/" + exam + "/questions").contentType(MediaType.APPLICATION_JSON)
            .content("{\"questions\": []}")).andExpect(status().isBadRequest());
    }

    @Test
    void onceTheKeyIsPublishedOnlyTheTextOfTheQuestionsChanges() throws Exception {
        String exam = publishedExamWithPublishedKey();
        String reordered = """
            {"questions": [
              {"from": 2, "stem": "Q2 ?", "options": ["a2", "b2", "c2", "d2"]},
              {"from": 1, "stem": "Q1 ?", "options": ["a1", "b1", "c1", "d1"]},
              {"from": 3, "stem": "Q3 ?", "options": ["a3", "b3", "c3"]}
            ]}""";
        String fewerOptions = """
            {"questions": [
              {"from": 1, "stem": "Q1 ?", "options": ["a1", "b1", "c1", "d1"]},
              {"from": 2, "stem": "Q2 ?", "options": ["a2", "b2", "c2", "d2"]},
              {"from": 3, "stem": "Q3 ?", "options": ["a3", "b3"]}
            ]}""";
        String typoFixed = """
            {"questions": [
              {"from": 1, "stem": "Q1 corrigée ?", "options": ["a1", "b1", "c1", "d1"]},
              {"from": 2, "stem": "Q2 ?", "options": ["a2", "b2", "c2", "d2"]},
              {"from": 3, "stem": "Q3 ?", "options": ["a3", "b3", "c3"]}
            ]}""";
        for (String body : List.of(reordered, fewerOptions))
            as(ownerA, put("/api/v1/exams/" + exam + "/questions").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
        as(ownerA, put("/api/v1/exams/" + exam + "/questions").contentType(MediaType.APPLICATION_JSON)
            .content(typoFixed.getBytes(StandardCharsets.UTF_8))).andExpect(status().isOk());
        assertThat(body(as(ownerA, get("/api/v1/exams/" + exam + "/key"))).get("rows").size()).isEqualTo(3);
    }

    @Test
    void theQuestionsAreLockedOnceAStudentHasStarted() throws Exception {
        String exam = publishedExam();
        answers(studentA1, "/api/v1/exams/" + exam + "/submission/answers", "{\"1\": \"B\"}").andExpect(status().isOk());

        as(ownerA, get("/api/v1/exams/" + exam)).andExpect(jsonPath("$.locked").value(true));
        as(ownerA, put("/api/v1/exams/" + exam + "/questions").contentType(MediaType.APPLICATION_JSON).content(QUESTIONS))
            .andExpect(status().isConflict());
        as(ownerA, multipart(HttpMethod.PUT, "/api/v1/exams/" + exam + "/test-pdf").file(pdf("t2.pdf")))
            .andExpect(status().isConflict());
        as(ownerA, delete("/api/v1/exams/" + exam)).andExpect(status().isConflict());
    }

    @Test
    void twoFirstSavesAtOnceMakeOneSubmission() throws Exception {
        String exam = publishedExam();
        String url = "/api/v1/exams/" + exam + "/submission/answers";
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> save = () -> answers(studentA1, url, "{\"1\": \"A\"}").andReturn().getResponse().getStatus();
            List<Future<Integer>> results = pool.invokeAll(List.of(save, save));
            for (Future<Integer> r : results)
                assertThat(r.get()).isEqualTo(200);
        } finally {
            pool.shutdown();
        }
        assertThat(count("select count(*) from submission where exam_id = ?", exam)).isEqualTo(1);
    }

    // ---- reports, progress, results, dashboard (D-42 to D-47) ----

    @Test
    void afterGradingTheStudentGetsAReportAndThePracticeTab() throws Exception {
        String exam = publishedExamWithPublishedKey();   // 1: A, 2: AB, 3: C
        as(studentA1, post("/api/v1/practice/random")).andExpect(status().isConflict());   // nothing graded yet
        answers(studentA1, "/api/v1/exams/" + exam + "/submission/answers", "{\"1\": \"A\", \"2\": \"B\"}");
        as(studentA1, get("/api/v1/exams/" + exam + "/submission/report")).andExpect(status().isConflict());
        as(studentA1, post("/api/v1/exams/" + exam + "/submission/grade"));

        as(studentA1, get("/api/v1/exams/" + exam + "/submission/report")).andExpect(status().isOk())
            .andExpect(jsonPath("$.right").value(1)).andExpect(jsonPath("$.wrong").value(1)).andExpect(jsonPath("$.blank").value(1))
            .andExpect(jsonPath("$.rows[1].given").value("B")).andExpect(jsonPath("$.rows[1].correct").value("AB"))
            .andExpect(jsonPath("$.rows[1].outcome").value("WRONG")).andExpect(jsonPath("$.rows[2].outcome").value("BLANK"));
        as(studentA2, get("/api/v1/exams/" + exam + "/submission/report")).andExpect(status().isNotFound());
        // the same report as a PDF to download (D-67): the student's own only, never staff's way in
        as(studentA1, get("/api/v1/exams/" + exam + "/submission/report.pdf")).andExpect(status().isOk())
            .andExpect(content().contentType("application/pdf"))
            .andExpect(header().string("Content-Disposition", startsWith("attachment;")));
        as(studentA2, get("/api/v1/exams/" + exam + "/submission/report.pdf")).andExpect(status().isNotFound());
        as(ownerA, get("/api/v1/exams/" + exam + "/submission/report.pdf")).andExpect(status().isForbidden());

        // "Au hasard" picks the only graded exam; its report after grading
        String practice = body(as(studentA1, post("/api/v1/practice/random")).andExpect(status().isOk())
            .andExpect(jsonPath("$.examId").value(exam))).get("attempt").get("id").asText();
        as(studentA1, get("/api/v1/practice/" + practice + "/report")).andExpect(status().isConflict());
        as(studentA1, get("/api/v1/practice/" + practice + "/report.pdf")).andExpect(status().isConflict());
        answers(studentA1, "/api/v1/practice/" + practice + "/answers", "{\"1\": \"A\", \"2\": \"AB\", \"3\": \"C\"}");
        as(studentA1, post("/api/v1/practice/" + practice + "/grade"));
        as(studentA1, get("/api/v1/practice/" + practice + "/report")).andExpect(jsonPath("$.right").value(3));
        as(studentA2, get("/api/v1/practice/" + practice + "/report")).andExpect(status().isNotFound());
        as(studentA1, get("/api/v1/practice/" + practice + "/report.pdf")).andExpect(status().isOk())
            .andExpect(content().contentType("application/pdf"));
        as(studentA2, get("/api/v1/practice/" + practice + "/report.pdf")).andExpect(status().isNotFound());

        // a second graded exam: "Au hasard" avoids the one just practised
        String second = publishedExamWithPublishedKey();
        answers(studentA1, "/api/v1/exams/" + second + "/submission/answers", "{\"1\": \"A\"}");
        as(studentA1, post("/api/v1/exams/" + second + "/submission/grade"));
        as(studentA1, post("/api/v1/practice/random")).andExpect(jsonPath("$.examId").value(second));

        as(studentA1, get("/api/v1/me/progress")).andExpect(status().isOk())
            .andExpect(jsonPath("$.exams").value(2)).andExpect(jsonPath("$.graded").value(2))
            .andExpect(jsonPath("$.averagePercent").value(33.3))   // 1/3 and 1/3
            .andExpect(jsonPath("$.rows[1].examId").value(exam))
            .andExpect(jsonPath("$.rows[1].practiceCount").value(1))
            .andExpect(jsonPath("$.rows[1].practiceBest.score").value(3))
            .andExpect(jsonPath("$.rows[0].practiceCount").value(0));
        as(ownerA, get("/api/v1/me/progress")).andExpect(status().isForbidden());
    }

    @Test
    void theTrainerSeesEachStudentsAnswersAndWhereTheyFail() throws Exception {
        String exam = publishedExamWithPublishedKey();   // 1: A, 2: AB, 3: C
        answers(studentA1, "/api/v1/exams/" + exam + "/submission/answers", "{\"1\": \"A\", \"2\": \"AB\", \"3\": \"B\"}");
        as(studentA1, post("/api/v1/exams/" + exam + "/submission/grade"));
        answers(studentA2, "/api/v1/exams/" + exam + "/submission/answers", "{\"1\": \"A\", \"3\": \"B\"}");
        as(studentA2, post("/api/v1/exams/" + exam + "/submission/grade"));
        Member studentA3 = member(tenantA, UserRole.STUDENT);
        answers(studentA3, "/api/v1/exams/" + exam + "/submission/answers", "{\"1\": \"B\"}");   // in progress: not counted
        // practice never counts
        String practice = id(as(studentA1, post("/api/v1/exams/" + exam + "/practice")));
        answers(studentA1, "/api/v1/practice/" + practice + "/answers", "{\"3\": \"A\"}");
        as(studentA1, post("/api/v1/practice/" + practice + "/grade"));

        as(assistantA, get("/api/v1/exams/" + exam + "/results")).andExpect(status().isOk())
            .andExpect(jsonPath("$.students").value(3)).andExpect(jsonPath("$.graded").value(2))
            .andExpect(jsonPath("$.inProgress").value(1))
            .andExpect(jsonPath("$.rows[0].studentId").value(studentA1.id())).andExpect(jsonPath("$.rows[0].score").value(2))
            .andExpect(jsonPath("$.rows[2].status").value("IN_PROGRESS"));
        as(ownerA, get("/api/v1/exams/" + exam + "/results/" + studentA2.id())).andExpect(status().isOk())
            .andExpect(jsonPath("$.rows[1].outcome").value("BLANK")).andExpect(jsonPath("$.rows[2].given").value("B"));
        as(ownerA, get("/api/v1/students/" + studentA1.id() + "/results")).andExpect(jsonPath("$.exams[0].score").value(2))
            .andExpect(jsonPath("$.averagePercent").value(66.7));

        JsonNode analytics = body(as(ownerA, get("/api/v1/exams/" + exam + "/analytics")).andExpect(status().isOk()));
        assertThat(analytics.get("graded").asInt()).isEqualTo(2);
        JsonNode worst = analytics.get("questions").get(0);   // Q3: both wrong, both answered B
        assertThat(worst.get("no").asInt()).isEqualTo(3);
        assertThat(worst.get("wrongRate").asDouble()).isEqualTo(1.0);
        assertThat(worst.get("topWrongAnswer").asText()).isEqualTo("B");
        assertThat(worst.get("choices").get("B").asInt()).isEqualTo(2);
        assertThat(analytics.get("questions").get(1).get("no").asInt()).isEqualTo(2);   // Q2: one blank of two
        assertThat(analytics.get("questions").get(1).get("wrongRate").asDouble()).isEqualTo(0.5);

        as(ownerA, get("/api/v1/analytics")).andExpect(status().isOk())
            .andExpect(jsonPath("$.students").value(3)).andExpect(jsonPath("$.exams[0].graded").value(2))
            .andExpect(jsonPath("$.worstQuestions[0].no").value(3))
            .andExpect(jsonPath("$.topics[0].topic").value("Sans thème"));

        String csv = as(ownerA, get("/api/v1/exams/" + exam + "/results.csv")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).startsWith("\uFEFFNom;E-mail;Statut;Score;Total;Corrigé le;Q1;Q2;Q3\r\n");
        assertThat(csv).contains(";corrigé;2;3;").contains(";juste;juste;faux\r\n").contains(";en cours;;;;;;\r\n");

        // staff only; another formation's student or exam is a 404
        as(studentA1, get("/api/v1/exams/" + exam + "/results")).andExpect(status().isForbidden());
        as(studentA1, get("/api/v1/analytics")).andExpect(status().isForbidden());
        as(ownerB, get("/api/v1/exams/" + exam + "/analytics")).andExpect(status().isNotFound());
        as(ownerB, get("/api/v1/students/" + studentA1.id() + "/results")).andExpect(status().isNotFound());
        as(ownerA, get("/api/v1/students/" + assistantA.id() + "/results")).andExpect(status().isNotFound());
        as(ownerB, get("/api/v1/analytics")).andExpect(jsonPath("$.exams.length()").value(0));
    }

    // ---- creating, publishing, deleting ----

    @Test
    void anExamStartsFromAPdf() throws Exception {
        as(ownerA, multipart("/api/v1/exams").file(new MockMultipartFile("file", "qcm.txt", "text/plain", "Q1".getBytes()))
            .param("title", "Test")).andExpect(status().isBadRequest());
        as(ownerA, multipart("/api/v1/exams").param("title", "Sans fichier")).andExpect(status().isBadRequest());
        as(ownerA, multipart("/api/v1/exams").file(pdf("qcm.pdf")).param("title", "a".repeat(201))).andExpect(status().isBadRequest());
        assertThat(count("select count(*) from exam where tenant_id = ?", tenantA)).isZero();

        // these tests' PDFs have almost no text: the reading fails, and the questions are entered by hand
        String exam = createExam(ownerA);
        as(ownerA, get("/api/v1/exams/" + exam)).andExpect(jsonPath("$.status").value("EXTRACTION_FAILED"))
            .andExpect(jsonPath("$.extractionError").value(QcmText.SCANNED))
            .andExpect(jsonPath("$.questions.length()").value(0));
        as(ownerA, post("/api/v1/exams/" + exam + "/publish")).andExpect(status().isConflict());   // no question
        as(ownerA, put("/api/v1/exams/" + exam + "/questions").contentType(MediaType.APPLICATION_JSON).content(QUESTIONS))
            .andExpect(jsonPath("$.status").value("DRAFT")).andExpect(jsonPath("$.extractionError").value(nullValue()));
    }

    @Test
    void theTitleIsGivenLastWhenPublishing() throws Exception {
        // no title at upload (D-72): the file's name stands in
        String exam = id(as(ownerA, multipart("/api/v1/exams").file(pdf("Concours_blanc 3.pdf")).param("title", "  "))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.title").value("Concours blanc 3")));
        String untitled = id(as(ownerA, multipart("/api/v1/exams").file(pdf("qcm.pdf"))).andExpect(status().isCreated())
            .andExpect(jsonPath("$.title").value("qcm")));
        waitForReading(exam);
        waitForReading(untitled);
        as(ownerA, put("/api/v1/exams/" + exam + "/questions").contentType(MediaType.APPLICATION_JSON).content(QUESTIONS))
            .andExpect(status().isOk());

        // "Publier le test" names it; a blank or too long title is refused, and nothing is published
        publish(ownerA, exam, "{\"title\": \"   \"}").andExpect(status().isBadRequest());
        publish(ownerA, exam, "{\"title\": \"" + "a".repeat(201) + "\"}").andExpect(status().isBadRequest());
        as(ownerA, get("/api/v1/exams/" + exam)).andExpect(jsonPath("$.status").value("DRAFT"));
        publish(ownerA, exam, "{\"title\": \" Concours blanc n°3 \"}").andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PUBLISHED")).andExpect(jsonPath("$.title").value("Concours blanc n°3"));
        as(studentA1, get("/api/v1/exams")).andExpect(jsonPath("$[0].title").value("Concours blanc n°3"));
        // once published, publishing again changes nothing, the title included
        publish(ownerA, exam, "{\"title\": \"Autre titre\"}").andExpect(status().isOk())
            .andExpect(jsonPath("$.title").value("Concours blanc n°3"));
    }

    ResultActions publish(Member who, String exam, String body) throws Exception {
        return as(who, post("/api/v1/exams/" + exam + "/publish").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void theQuestionsAreReadFromTheTestPdfAndTheKeyFromTheAnswerPdf() throws Exception {
        when(chatModel.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(
            new AssistantMessage(TestPdfs.text("qcm-invente-reply.json")), ChatGenerationMetadata.builder().finishReason("STOP").build()))));
        List<String> lines = TestPdfs.fixture("qcm-invente.txt");
        String exam = id(as(ownerA, multipart("/api/v1/exams").file(new MockMultipartFile("file", "Concours blanc.pdf",
            "application/pdf", TestPdfs.pdf(lines))).param("title", "Concours blanc n°1"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("EXTRACTING")));
        as(ownerA, put("/api/v1/exams/" + exam + "/questions").contentType(MediaType.APPLICATION_JSON).content(QUESTIONS))
            .andExpect(result -> assertThat(result.getResponse().getStatus()).isIn(409, 200));
        waitForReading(exam);

        as(ownerA, get("/api/v1/exams/" + exam)).andExpect(jsonPath("$.status").value("DRAFT"))
            .andExpect(jsonPath("$.questions.length()").value(5))
            .andExpect(jsonPath("$.questions[3].options[0]").value("une hypoxémie"))
            .andExpect(jsonPath("$.questions[0].topic").value("Hydratation"))
            .andExpect(jsonPath("$.warnings[0]").value(startsWith("Ce PDF ne suit pas le format standard")))
            .andExpect(jsonPath("$.warnings[1]").value("Ligne de réponse retirée du sujet : « Réponse : b »."))
            .andExpect(jsonPath("$.warnings[-1]").value(startsWith("Ce PDF n'a pas de section RÉPONSES")));

        // the answer PDF: Q1 A and D, Q2 b, Q5 B highlighted; Q3 and Q4 not
        Set<Integer> highlighted = Set.of(lines.indexOf("A) Soif intense"), lines.indexOf("D) Sécheresse des muqueuses"),
            lines.indexOf("b. 12 à 20 cycles par minute"), lines.indexOf("B. mmol/L"));
        as(ownerA, multipart(HttpMethod.PUT, "/api/v1/exams/" + exam + "/answer-pdf").file(new MockMultipartFile("file",
            "Corrigé.pdf", "application/pdf", TestPdfs.pdf(lines, highlighted, Set.of()))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.keyFilled").value(3))
            .andExpect(jsonPath("$.exam.hasAnswerPdf").value(true))
            .andExpect(jsonPath("$.warnings.length()").value(2));
        JsonNode rows = body(as(ownerA, get("/api/v1/exams/" + exam + "/key"))).get("rows");
        assertThat(rows.toString()).isEqualTo("[{\"questionNo\":1,\"correctOptions\":\"AD\",\"cancelled\":false},"
            + "{\"questionNo\":2,\"correctOptions\":\"B\",\"cancelled\":false},"
            + "{\"questionNo\":5,\"correctOptions\":\"B\",\"cancelled\":false}]");

        // reading again replaces the questions and refills the key from the answer PDF
        as(ownerA, post("/api/v1/exams/" + exam + "/extraction")).andExpect(jsonPath("$.status").value("EXTRACTING"));
        waitForReading(exam);
        as(ownerA, get("/api/v1/exams/" + exam)).andExpect(jsonPath("$.status").value("DRAFT"));
        assertThat(body(as(ownerA, get("/api/v1/exams/" + exam + "/key"))).get("rows").size()).isEqualTo(3);
        as(ownerA, post("/api/v1/exams/" + exam + "/publish")).andExpect(status().isOk());
        as(ownerA, post("/api/v1/exams/" + exam + "/extraction")).andExpect(status().isConflict());
        as(studentA1, get("/api/v1/exams/" + exam)).andExpect(jsonPath("$.warnings.length()").value(0));
    }

    // the dev seed's sample of the standard format (D-48), uploaded like a trainer would: questions and
    // draft key read by code, never the model; nothing published until the trainer does it
    @Test
    void aPdfInTheStandardFormatIsReadWithItsKeyAndNoModel() throws Exception {
        String exam = id(as(ownerA, multipart("/api/v1/exams").file(new MockMultipartFile("file", "Format standard.pdf",
            "application/pdf", DemoExam.pdf())).param("title", "Format standard"))
            .andExpect(status().isCreated()));
        waitForReading(exam);

        as(ownerA, get("/api/v1/exams/" + exam)).andExpect(jsonPath("$.status").value("DRAFT"))
            .andExpect(jsonPath("$.questions.length()").value(10))
            .andExpect(jsonPath("$.questions[4].context").value(startsWith("Cas clinique (questions 5 et 6)")))
            .andExpect(jsonPath("$.questions[0].topic").value("Hygiène"))
            .andExpect(jsonPath("$.warnings.length()").value(0));
        as(ownerA, get("/api/v1/exams/" + exam + "/key")).andExpect(jsonPath("$.published").value(false))
            .andExpect(jsonPath("$.rows.length()").value(10))
            .andExpect(jsonPath("$.rows[0].correctOptions").value("BC"))
            .andExpect(jsonPath("$.rows[6].cancelled").value(true));
        verify(chatModel, never()).call(any(Prompt.class));
    }

    // a Word file (D-53), uploaded like a trainer would: the same reading as a PDF, no model; staff get
    // the text it was read from and the file itself (downloaded, not shown)
    // "Envoyer mes réponses" (D-57): the trainer sees a copy only once the student sends it; a sent copy is
    // frozen and graded when the key is published; the Students tab (D-58) counts what each one sent
    @Test
    void theTrainerSeesACopyOnlyOnceSentAndTheKeyGradesTheSentOnes() throws Exception {
        String exam = publishedExam();
        String mine = "/api/v1/exams/" + exam + "/submission";
        answers(studentA1, mine + "/answers", "{\"1\": \"A\", \"2\": \"AB\"}").andExpect(status().isOk());

        // still being written: the trainer sees "en cours", not the answers
        as(ownerA, get("/api/v1/exams/" + exam + "/results")).andExpect(jsonPath("$.inProgress").value(1))
            .andExpect(jsonPath("$.submitted").value(0));
        as(ownerA, get("/api/v1/exams/" + exam + "/results/" + studentA1.id())).andExpect(status().isConflict());

        // sent before the key: frozen, visible to the trainer, not graded yet
        as(studentA1, post(mine + "/submit")).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("SUBMITTED")).andExpect(jsonPath("$.submittedAt").isNotEmpty())
            .andExpect(jsonPath("$.score").value(nullValue()));
        answers(studentA1, mine + "/answers", "{\"1\": \"B\"}").andExpect(status().isConflict());
        as(studentA1, post(mine + "/submit")).andExpect(jsonPath("$.status").value("SUBMITTED"));   // again: nothing changes
        as(studentA1, get(mine + "/report")).andExpect(status().isConflict());
        as(ownerA, get("/api/v1/exams/" + exam + "/results")).andExpect(jsonPath("$.submitted").value(1))
            .andExpect(jsonPath("$.inProgress").value(0)).andExpect(jsonPath("$.rows[0].status").value("SUBMITTED"));
        as(ownerA, get("/api/v1/exams/" + exam + "/results/" + studentA1.id())).andExpect(status().isOk())
            .andExpect(jsonPath("$.rows[1].given").value("AB")).andExpect(jsonPath("$.rows[1].outcome").value(nullValue()))
            .andExpect(jsonPath("$.attempt.status").value("SUBMITTED"));

        // the key is published: the sent copy is graded with it
        key(ownerA, exam, "{\"questionNo\": 1, \"correctOptions\": \"A\"}, {\"questionNo\": 2, \"correctOptions\": \"AB\"},"
            + " {\"questionNo\": 3, \"correctOptions\": \"C\"}").andExpect(status().isOk());
        as(ownerA, post("/api/v1/exams/" + exam + "/key/publish")).andExpect(status().isOk());
        as(studentA1, get(mine)).andExpect(jsonPath("$.status").value("GRADED"))
            .andExpect(jsonPath("$.score").value(2)).andExpect(jsonPath("$.total").value(3));
        as(studentA1, get(mine + "/report")).andExpect(status().isOk());

        // after the key, sending grades at once
        answers(studentA2, mine + "/answers", "{\"3\": \"C\"}").andExpect(status().isOk());
        as(studentA2, post(mine + "/submit")).andExpect(jsonPath("$.status").value("GRADED")).andExpect(jsonPath("$.score").value(1));

        // the Students tab, and one student across the exams
        as(ownerA, get("/api/v1/students")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[?(@.studentId == '" + studentA1.id() + "')].submitted").value(contains(1)))
            .andExpect(jsonPath("$[?(@.studentId == '" + studentA1.id() + "')].averagePercent").value(contains(66.7)))
            .andExpect(jsonPath("$[0].published").value(1));
        as(assistantA, get("/api/v1/students/" + studentA2.id() + "/results")).andExpect(status().isOk())
            .andExpect(jsonPath("$.submitted").value(1)).andExpect(jsonPath("$.exams[0].status").value("GRADED"))
            .andExpect(jsonPath("$.exams[0].submittedAt").isNotEmpty());
        as(studentA1, get("/api/v1/students")).andExpect(status().isForbidden());
        as(ownerB, get("/api/v1/students")).andExpect(jsonPath("$.length()").value(1));   // formation B's own
    }

    // in-app notifications (D-60): the students hear of a published test, the staff of the copies sent
    // (one notification per test, growing), each student of their grade and of a key fix that changed
    // it; everyone reads and marks their own only
    @Test
    void notificationsFollowTheExam() throws Exception {
        String exam = publishedExam();
        as(studentA1, get("/api/v1/notifications")).andExpect(jsonPath("$.unread").value(1))
            .andExpect(jsonPath("$.items[0].type").value("EXAM_PUBLISHED"))
            .andExpect(jsonPath("$.items[0].link").value("/examens/" + exam));
        as(studentB, get("/api/v1/notifications/unread")).andExpect(jsonPath("$.unread").value(0));
        as(ownerA, get("/api/v1/notifications/unread")).andExpect(jsonPath("$.unread").value(0));

        String mine = "/api/v1/exams/" + exam + "/submission";
        answers(studentA1, mine + "/answers", "{\"1\": \"A\", \"2\": \"AB\", \"3\": \"C\"}").andExpect(status().isOk());
        as(studentA1, post(mine + "/submit")).andExpect(status().isOk());
        as(studentA1, post(mine + "/submit")).andExpect(status().isOk());   // again: no second notification
        answers(studentA2, mine + "/answers", "{\"1\": \"B\"}").andExpect(status().isOk());
        as(studentA2, post(mine + "/submit")).andExpect(status().isOk());
        for (Member staff : List.of(ownerA, assistantA))
            as(staff, get("/api/v1/notifications")).andExpect(jsonPath("$.unread").value(1))
                .andExpect(jsonPath("$.items[0].type").value("COPIES_SENT"))
                .andExpect(jsonPath("$.items[0].count").value(2))
                .andExpect(jsonPath("$.items[0].title").value("2 copies envoyées"))
                .andExpect(jsonPath("$.items[0].link").value("/resultats/" + exam));

        key(ownerA, exam, "{\"questionNo\": 1, \"correctOptions\": \"A\"}, {\"questionNo\": 2, \"correctOptions\": \"AB\"},"
            + " {\"questionNo\": 3, \"correctOptions\": \"C\"}").andExpect(status().isOk());
        as(ownerA, post("/api/v1/exams/" + exam + "/key/publish")).andExpect(status().isOk());
        as(studentA1, get("/api/v1/notifications")).andExpect(jsonPath("$.unread").value(2))
            .andExpect(jsonPath("$.items[0].type").value("COPY_GRADED"))
            .andExpect(jsonPath("$.items[0].body").value("Votre note : 3/3 (100 %)."))
            .andExpect(jsonPath("$.items[0].link").value("/examens/" + exam + "/rapport"));

        // a key fix (question 3 cancelled) changes both official scores
        key(ownerA, exam, "{\"questionNo\": 1, \"correctOptions\": \"A\"}, {\"questionNo\": 2, \"correctOptions\": \"AB\"},"
            + " {\"questionNo\": 3, \"correctOptions\": \"C\", \"cancelled\": true}").andExpect(status().isOk());
        as(studentA1, get("/api/v1/notifications")).andExpect(jsonPath("$.items[0].type").value("SCORE_CHANGED"))
            .andExpect(jsonPath("$.items[0].body").value("Le corrigé a été modifié : votre note passe de 3/3 (100 %) à 2/2 (100 %)."));
        as(studentA2, get("/api/v1/notifications")).andExpect(jsonPath("$.items[0].type").value("SCORE_CHANGED"));

        // each one's own
        String id = body(as(studentA1, get("/api/v1/notifications"))).get("items").get(0).get("id").asText();
        as(studentA2, post("/api/v1/notifications/" + id + "/read")).andExpect(status().isNotFound());
        as(ownerB, post("/api/v1/notifications/" + id + "/read")).andExpect(status().isNotFound());
        as(studentA1, post("/api/v1/notifications/" + id + "/read")).andExpect(status().isNoContent());
        as(studentA1, get("/api/v1/notifications/unread")).andExpect(jsonPath("$.unread").value(2));
        as(studentA1, post("/api/v1/notifications/read-all")).andExpect(status().isNoContent());
        as(studentA1, get("/api/v1/notifications")).andExpect(jsonPath("$.unread").value(0))
            .andExpect(jsonPath("$.items.length()").value(3)).andExpect(jsonPath("$.items[0].read").value(true));
    }

    // the "Cours" tab (D-61) and the themes (D-62): a PDF under a branch's theme, never chunked; every
    // member lists and downloads it, the students hear of it; a theme is suggested again whatever the
    // case; a test takes any mix of the two branches' themes
    @Test
    void coursesUnderThemesAndTestsTaggedWithThem() throws Exception {
        MockMultipartFile avk = new MockMultipartFile("file", "AVK.pdf", "application/pdf",
            TestPdfs.pdf(List.of("Cours de pharmacologie : les antivitamines K.")));
        String course = id(as(ownerA, multipart("/api/v1/courses").file(avk)
                .param("title", "Les AVK").param("branch", "SPECIALITE").param("theme", "  pharmacologie "))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.theme.name").value("Pharmacologie")).andExpect(jsonPath("$.theme.branch").value("SPECIALITE"))
            .andExpect(jsonPath("$.fileName").value("AVK.pdf")));
        as(assistantA, multipart("/api/v1/courses").file(new MockMultipartFile("file", "Héparine.pdf", "application/pdf",
                TestPdfs.pdf(List.of("Les héparines.")))).param("title", "Les héparines").param("branch", "SPECIALITE")
                .param("theme", "PHARMACOLOGIE")).andExpect(status().isCreated());
        as(ownerA, get("/api/v1/themes")).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].courses").value(2));

        // never chunked, never in the Q&A's documents
        assertThat(count("select count(*) from document_chunks where file_id in (select id from files where tenant_id = ?)", tenantA)).isZero();
        as(studentA1, get("/api/v1/files")).andExpect(jsonPath("$.filesCount").value(0));

        // every member lists and downloads; the students are told
        as(studentA1, get("/api/v1/courses")).andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[1].title").value("Les AVK"));
        as(studentA1, get("/api/v1/courses/" + course + "/file")).andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.APPLICATION_PDF))
            .andExpect(result -> assertThat(result.getResponse().getHeader("Content-Disposition")).startsWith("attachment"));
        as(studentA1, get("/api/v1/notifications")).andExpect(jsonPath("$.items[0].type").value("COURSE_ADDED"))
            .andExpect(jsonPath("$.items[0].body").value("Spécialité · Pharmacologie. À télécharger dans l'onglet Cours."));

        // staff only upload and delete; another formation sees nothing
        as(studentA1, multipart("/api/v1/courses").file(avk).param("title", "X").param("branch", "COMMUN").param("theme", "Y"))
            .andExpect(status().isForbidden());
        as(studentA1, delete("/api/v1/courses/" + course)).andExpect(status().isForbidden());
        as(studentA1, get("/api/v1/themes")).andExpect(status().isForbidden());
        as(studentB, get("/api/v1/courses")).andExpect(jsonPath("$.length()").value(0));
        as(studentB, get("/api/v1/courses/" + course + "/file")).andExpect(status().isNotFound());
        as(ownerB, delete("/api/v1/courses/" + course)).andExpect(status().isNotFound());
        as(ownerA, multipart("/api/v1/courses").file(new MockMultipartFile("file", "notes.txt", "text/plain", "notes".getBytes()))
            .param("title", "Notes").param("branch", "COMMUN").param("theme", "Législation")).andExpect(status().isBadRequest());

        // a test about a mix of the two branches
        String exam = draftWithQuestions();
        as(ownerA, put("/api/v1/exams/" + exam + "/themes").contentType(MediaType.APPLICATION_JSON)
                .content("{\"themes\": [{\"branch\": \"SPECIALITE\", \"name\": \"pharmacologie\"}, {\"branch\": \"COMMUN\", \"name\": \"Législation\"}]}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.themes.length()").value(2))
            .andExpect(jsonPath("$.themes[0].branch").value("COMMUN")).andExpect(jsonPath("$.themes[1].name").value("Pharmacologie"));
        as(ownerA, get("/api/v1/themes")).andExpect(jsonPath("$.length()").value(2));
        as(ownerA, get("/api/v1/exams")).andExpect(jsonPath("$[0].themes.length()").value(2));
        as(studentA1, put("/api/v1/exams/" + exam + "/themes").contentType(MediaType.APPLICATION_JSON).content("{\"themes\": []}"))
            .andExpect(status().isForbidden());

        // a course deleted takes its PDF
        as(ownerA, delete("/api/v1/courses/" + course)).andExpect(status().isNoContent());
        assertThat(count("select count(*) from files where tenant_id = ? and kind = 'LESSON'", tenantA)).isEqualTo(1);
    }

    // announcements (D-63): written by staff, told to every other member of the formation, read by all on
    // the Annonces page; deleting one takes its notifications
    @Test
    void anAnnouncementReachesTheWholeFormation() throws Exception {
        String body = "{\"title\": \"Séance de révision\", \"body\": \"Samedi 9h, salle 3.\\nApportez vos copies.\"}";
        String id = id(as(ownerA, post("/api/v1/announcements").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.author").value("Test OWNER")));

        for (Member member : List.of(studentA1, studentA2, assistantA))
            as(member, get("/api/v1/notifications")).andExpect(jsonPath("$.unread").value(1))
                .andExpect(jsonPath("$.items[0].type").value("ANNOUNCEMENT"))
                .andExpect(jsonPath("$.items[0].title").value("Annonce : Séance de révision"))
                .andExpect(jsonPath("$.items[0].body").value("Samedi 9h, salle 3. Apportez vos copies."))
                .andExpect(jsonPath("$.items[0].link").value("/annonces"));
        as(ownerA, get("/api/v1/notifications/unread")).andExpect(jsonPath("$.unread").value(0));   // its author
        as(studentB, get("/api/v1/notifications/unread")).andExpect(jsonPath("$.unread").value(0));

        as(studentA1, get("/api/v1/announcements")).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].body").value("Samedi 9h, salle 3.\nApportez vos copies."));
        as(studentB, get("/api/v1/announcements")).andExpect(jsonPath("$.length()").value(0));

        // staff only write and delete; another formation's is a 404; a title and a message are needed
        as(studentA1, post("/api/v1/announcements").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        as(studentA1, delete("/api/v1/announcements/" + id)).andExpect(status().isForbidden());
        as(ownerB, delete("/api/v1/announcements/" + id)).andExpect(status().isNotFound());
        as(assistantA, post("/api/v1/announcements").contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"\", \"body\": \"x\"}"))
            .andExpect(status().isBadRequest());

        as(assistantA, delete("/api/v1/announcements/" + id)).andExpect(status().isNoContent());
        as(studentA1, get("/api/v1/notifications")).andExpect(jsonPath("$.items.length()").value(0));
        as(studentA1, get("/api/v1/announcements")).andExpect(jsonPath("$.length()").value(0));
    }

    // when the results go out (D-64): required when publishing a test whose key is complete (now, or a date
    // to come); chosen later otherwise. While scheduled the key stays complete and the copies sent wait;
    // at the date the job publishes the key, grades them and tells their students, once
    @Test
    void theResultsGoOutWhenTheTrainerChose() throws Exception {
        String full = "{\"questionNo\": 1, \"correctOptions\": \"A\"}, {\"questionNo\": 2, \"correctOptions\": \"AB\"},"
            + " {\"questionNo\": 3, \"correctOptions\": \"C\"}";
        String exam = draftWithQuestions();
        key(ownerA, exam, full).andExpect(status().isOk());
        String publish = "/api/v1/exams/" + exam + "/publish", results = "/api/v1/exams/" + exam + "/results";
        as(ownerA, post(publish)).andExpect(status().isBadRequest());   // no choice
        as(ownerA, post(publish).contentType(MediaType.APPLICATION_JSON).content("{\"at\": \"2020-01-01T08:00:00Z\"}"))
            .andExpect(status().isBadRequest());   // in the past
        as(ownerA, get("/api/v1/exams/" + exam)).andExpect(jsonPath("$.status").value("DRAFT"));

        Instant at = Instant.now().plus(Duration.ofDays(2)).truncatedTo(ChronoUnit.SECONDS);
        as(ownerA, post(publish).contentType(MediaType.APPLICATION_JSON).content("{\"at\": \"" + at + "\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PUBLISHED"))
            .andExpect(jsonPath("$.keyPublished").value(false)).andExpect(jsonPath("$.resultsAt").value(at.toString()));
        as(studentA1, get("/api/v1/exams")).andExpect(jsonPath("$[0].resultsAt").value(at.toString()));
        key(ownerA, exam, "{\"questionNo\": 1, \"correctOptions\": \"A\"}").andExpect(status().isBadRequest());   // stays complete

        String mine = "/api/v1/exams/" + exam + "/submission";
        answers(studentA1, mine + "/answers", "{\"1\": \"A\", \"2\": \"AB\"}").andExpect(status().isOk());
        as(studentA1, post(mine + "/submit")).andExpect(jsonPath("$.status").value("SUBMITTED"));

        // the date moved, then reached: released once
        Instant later = at.plus(Duration.ofHours(3));
        as(ownerA, put(results).contentType(MediaType.APPLICATION_JSON).content("{\"at\": \"" + later + "\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.resultsAt").value(later.toString()));
        assertThat(releaseJob.releaseDue(at.plus(Duration.ofHours(1)))).isZero();
        assertThat(releaseJob.releaseDue(later.plusSeconds(1))).isEqualTo(1);
        as(studentA1, get(mine)).andExpect(jsonPath("$.status").value("GRADED")).andExpect(jsonPath("$.score").value(2));
        as(studentA1, get("/api/v1/notifications")).andExpect(jsonPath("$.items[0].type").value("COPY_GRADED"));
        assertThat(releaseJob.releaseDue(later.plusSeconds(60))).isZero();
        as(ownerA, put(results).contentType(MediaType.APPLICATION_JSON).content("{\"now\": true}")).andExpect(status().isConflict());

        // a key completed after publishing: the choice comes then; "Dès maintenant"
        String second = publishedExam();
        String secondResults = "/api/v1/exams/" + second + "/results";
        as(ownerA, put(secondResults).contentType(MediaType.APPLICATION_JSON).content("{\"now\": true}")).andExpect(status().isBadRequest());
        key(ownerA, second, full).andExpect(status().isOk());
        as(studentA1, put(secondResults).contentType(MediaType.APPLICATION_JSON).content("{\"now\": true}")).andExpect(status().isForbidden());
        as(assistantA, put(secondResults).contentType(MediaType.APPLICATION_JSON).content("{\"now\": true}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.keyPublished").value(true));
    }

    // the question bank (D-65): a test uploaded in a branch puts each question in its theme (its "Thème :"
    // line, else the upload's theme); the bank counts the distinct questions per theme with the answered
    // ones; a generated test draws them at random, with their answers, as a new draft
    @Test
    void questionsGoToTheBankAndTestsAreGeneratedFromIt() throws Exception {
        String demo = id(as(ownerA, multipart("/api/v1/exams").file(new MockMultipartFile("file", "demo.pdf", "application/pdf",
            DemoExam.pdf())).param("title", "Démo").param("branch", "SPECIALITE")).andExpect(status().isCreated()));
        waitForReading(demo);
        as(ownerA, get("/api/v1/exams/" + demo)).andExpect(jsonPath("$.questions[0].theme.name").value("Hygiène"))
            .andExpect(jsonPath("$.questions[0].theme.branch").value("SPECIALITE")).andExpect(jsonPath("$.themes.length()").value(6));
        byte[] docx = TestDocx.create().numbered(0, "Qui promulgue les lois ?").numbered(1, "le Roi").numbered(1, "le Ministre")
            .numbered(0, "Le B.O. publie :").numbered(1, "les lois").numbered(1, "les romans").p("RÉPONSES").p("1 : a").bytes();
        String law = id(as(ownerA, multipart("/api/v1/exams").file(new MockMultipartFile("file", "loi.docx", "application/octet-stream", docx))
            .param("title", "Loi").param("branch", "COMMUN").param("theme", "législation")).andExpect(status().isCreated()));
        waitForReading(law);
        as(ownerA, get("/api/v1/exams/" + law)).andExpect(jsonPath("$.questions[1].theme.name").value("Législation"))
            .andExpect(jsonPath("$.questions[1].theme.branch").value("COMMUN"));
        // the same questions again: one copy in the bank
        String again = id(as(assistantA, multipart("/api/v1/exams").file(new MockMultipartFile("file", "demo2.pdf", "application/pdf",
            DemoExam.pdf())).param("title", "Démo bis").param("branch", "SPECIALITE")).andExpect(status().isCreated()));
        waitForReading(again);

        // 12 distinct questions; 10 answered (demo's 7th is cancelled, the law's 2nd has no answer)
        as(ownerA, get("/api/v1/bank")).andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(12)).andExpect(jsonPath("$.answered").value(10)).andExpect(jsonPath("$.unclassified").value(0))
            .andExpect(jsonPath("$.themes[0].name").value("Législation"))
            .andExpect(jsonPath("$.themes[?(@.name == 'Constantes')].questions").value(contains(2)))
            .andExpect(jsonPath("$.themes[?(@.name == 'Constantes')].answered").value(contains(1)));
        JsonNode themes = body(as(ownerA, get("/api/v1/themes")));
        String hygiene = null, constantes = null, legislation = null;
        for (JsonNode t : themes) {
            if (t.get("name").asText().equals("Hygiène")) hygiene = t.get("id").asText();
            if (t.get("name").asText().equals("Constantes")) constantes = t.get("id").asText();
            if (t.get("name").asText().equals("Législation")) legislation = t.get("id").asText();
        }
        as(ownerA, get("/api/v1/bank/themes/" + constantes)).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].correct").value("B")).andExpect(jsonPath("$[0].copies").value(2))
            .andExpect(jsonPath("$[1].cancelled").value(true));

        // a generated test: questions drawn from each theme, with their answers, as a draft to check
        String generate = "/api/v1/bank/generate";
        String gen = id(as(ownerA, post(generate).contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"Révision\", "
                + "\"answeredOnly\": true, \"picks\": [{\"themeId\": \"" + hygiene + "\", \"count\": 2}, {\"themeId\": \"" + legislation
                + "\", \"count\": 1}]}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("DRAFT")).andExpect(jsonPath("$.questions.length()").value(3))
            .andExpect(jsonPath("$.questions[0].theme.name").value("Hygiène")).andExpect(jsonPath("$.questions[2].theme.name").value("Législation"))
            .andExpect(jsonPath("$.themes.length()").value(2)));
        as(ownerA, get("/api/v1/exams/" + gen + "/key")).andExpect(jsonPath("$.rows.length()").value(3));
        as(ownerA, get("/api/v1/exams/" + gen + "/test-text")).andExpect(jsonPath("$.text").value(org.hamcrest.Matchers.containsString("RÉPONSES")));
        as(ownerA, post(generate).contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"X\", \"answeredOnly\": true, "
                + "\"picks\": [{\"themeId\": \"" + legislation + "\", \"count\": 2}]}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Le thème « Législation » n'a que 1 question avec sa réponse."));
        as(ownerA, post(generate).contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"Y\", \"answeredOnly\": false, "
                + "\"picks\": [{\"themeId\": \"" + legislation + "\", \"count\": 2}]}")).andExpect(status().isCreated());

        // staff only; another formation's theme is a 404
        as(studentA1, get("/api/v1/bank")).andExpect(status().isForbidden());
        as(ownerB, get("/api/v1/bank/themes/" + hygiene)).andExpect(status().isNotFound());
        as(ownerB, get("/api/v1/bank")).andExpect(jsonPath("$.total").value(0));
    }

    // a test uploaded without a branch, classified in one go (D-65), then a mixed test drawn from several
    // themes together
    @Test
    void aWholeTestIsClassifiedThenMixedTestsAreDrawn() throws Exception {
        String demo = id(as(ownerA, multipart("/api/v1/exams").file(new MockMultipartFile("file", "demo.pdf", "application/pdf",
            DemoExam.pdf())).param("title", "Démo")).andExpect(status().isCreated()));
        waitForReading(demo);
        as(ownerA, get("/api/v1/bank")).andExpect(jsonPath("$.unclassified").value(10)).andExpect(jsonPath("$.themes.length()").value(0));

        String classify = "/api/v1/exams/" + demo + "/classify";
        as(studentA1, post(classify).contentType(MediaType.APPLICATION_JSON).content("{\"branch\": \"SPECIALITE\"}")).andExpect(status().isForbidden());
        as(ownerA, post(classify).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        as(ownerA, post(classify).contentType(MediaType.APPLICATION_JSON).content("{\"branch\": \"SPECIALITE\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.questions[0].theme.name").value("Hygiène"))
            .andExpect(jsonPath("$.themes.length()").value(6));
        as(ownerA, get("/api/v1/bank")).andExpect(jsonPath("$.unclassified").value(0)).andExpect(jsonPath("$.themes.length()").value(6));

        String hygiene = null, constantes = null;
        for (JsonNode t : body(as(ownerA, get("/api/v1/themes")))) {
            if (t.get("name").asText().equals("Hygiène")) hygiene = t.get("id").asText();
            if (t.get("name").asText().equals("Constantes")) constantes = t.get("id").asText();
        }
        String generate = "/api/v1/bank/generate";
        String mixed = "\"mixed\": {\"branches\": [{\"branch\": \"SPECIALITE\", \"themeIds\": [\"" + hygiene + "\", \"" + constantes + "\"], \"count\": ";
        // Hygiène 2 answered, Constantes 1 (its other one is cancelled): 3 together
        as(ownerA, post(generate).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\": \"Mélange\", \"answeredOnly\": true, " + mixed + "3}]}}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.questions.length()").value(3))
            .andExpect(jsonPath("$.questions[*].theme.name").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.in(List.of("Hygiène", "Constantes")))));
        as(ownerA, post(generate).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\": \"Trop\", \"answeredOnly\": true, " + mixed + "4}]}}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Spécialité : ces thèmes n'ont que 3 questions avec leur réponse."));
        // one way or the other
        as(ownerA, post(generate).contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"Rien\", \"answeredOnly\": true}"))
            .andExpect(status().isBadRequest());
        as(ownerA, post(generate).contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"Les deux\", \"answeredOnly\": true, "
                + "\"picks\": [{\"themeId\": \"" + hygiene + "\", \"count\": 1}], " + mixed + "1}]}}"))
            .andExpect(status().isBadRequest());

        // a count per branch: question 10 moved by hand to Commun, then 1 of Commun and 2 of Spécialité,
        // each branch's questions together
        String secourisme = body(as(ownerA, post("/api/v1/bank/questions/classify").contentType(MediaType.APPLICATION_JSON)
            .content("{\"examId\": \"" + demo + "\", \"questionNo\": 10, \"branch\": \"COMMUN\", \"theme\": \"Secourisme\"}")))
            .get("theme").get("id").asText();
        String twoBranches = "{\"title\": \"Deux branches\", \"answeredOnly\": true, \"mixed\": {\"branches\": ["
            + "{\"branch\": \"COMMUN\", \"themeIds\": [\"" + secourisme + "\"], \"count\": 1}, "
            + "{\"branch\": \"SPECIALITE\", \"themeIds\": [\"" + hygiene + "\", \"" + constantes + "\"], \"count\": 2}]}}";
        as(ownerA, post(generate).contentType(MediaType.APPLICATION_JSON).content(twoBranches))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.questions.length()").value(3))
            .andExpect(jsonPath("$.questions[0].theme.name").value("Secourisme"))
            .andExpect(jsonPath("$.questions[1].theme.branch").value("SPECIALITE")).andExpect(jsonPath("$.questions[2].theme.branch").value("SPECIALITE"));
        // a theme under the wrong branch, a branch twice, a branch with nothing ticked
        as(ownerA, post(generate).contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"X\", \"answeredOnly\": true, "
                + "\"mixed\": {\"branches\": [{\"branch\": \"COMMUN\", \"themeIds\": [\"" + hygiene + "\"], \"count\": 1}]}}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Le thème « Hygiène » n'est pas en Commun."));
        as(ownerA, post(generate).contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"X\", \"answeredOnly\": true, "
                + "\"mixed\": {\"branches\": [{\"branch\": \"COMMUN\", \"themeIds\": [\"" + secourisme + "\"], \"count\": 1}, "
                + "{\"branch\": \"COMMUN\", \"themeIds\": [\"" + secourisme + "\"], \"count\": 1}]}}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Chaque branche une seule fois."));
        as(ownerA, post(generate).contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"X\", \"answeredOnly\": true, "
                + "\"mixed\": {\"branches\": [{\"branch\": \"COMMUN\", \"count\": 1}]}}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Choisissez au moins un thème en Commun."));
    }

    // the bank lists its unclassified questions one by one (D-65); one classified by hand takes its
    // copies in the other tests along, even once students started them
    @Test
    void unclassifiedQuestionsAreClassifiedOneByOneFromTheBank() throws Exception {
        String first = publishedExam();
        String second = draftWithQuestions();   // the same three questions
        answers(studentA1, "/api/v1/exams/" + first + "/submission/answers", "{\"1\": \"A\"}").andExpect(status().isOk());

        as(ownerA, get("/api/v1/bank")).andExpect(jsonPath("$.unclassified").value(3));
        as(ownerA, get("/api/v1/bank/unclassified")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
            .andExpect(jsonPath("$[0].questionNo").value(1)).andExpect(jsonPath("$[0].context").value("Un patient de 60 ans."))
            .andExpect(jsonPath("$[1].stem").value("Q2 ?")).andExpect(jsonPath("$[1].copies").value(2));
        as(studentA1, get("/api/v1/bank/unclassified")).andExpect(status().isForbidden());

        String classify = "/api/v1/bank/questions/classify";
        as(ownerA, post(classify).contentType(MediaType.APPLICATION_JSON)
                .content("{\"examId\": \"" + first + "\", \"questionNo\": 2, \"branch\": \"COMMUN\", \"theme\": \" législation \"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.questions").value(2))
            .andExpect(jsonPath("$.theme.name").value("Législation")).andExpect(jsonPath("$.theme.branch").value("COMMUN"));
        as(ownerA, get("/api/v1/bank/unclassified")).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[*].stem").value(org.hamcrest.Matchers.containsInAnyOrder("Q1 ?", "Q3 ?")));
        as(ownerA, get("/api/v1/bank")).andExpect(jsonPath("$.unclassified").value(2))
            .andExpect(jsonPath("$.themes[0].name").value("Législation")).andExpect(jsonPath("$.themes[0].questions").value(1));
        // both tests: the question's theme, and the theme among the test's own
        for (String exam : List.of(first, second))
            as(ownerA, get("/api/v1/exams/" + exam)).andExpect(jsonPath("$.questions[1].theme.name").value("Législation"))
                .andExpect(jsonPath("$.questions[0].theme").value(nullValue()))
                .andExpect(jsonPath("$.themes[*].name").value(contains("Législation")));

        // a branch and a theme are needed; another formation's test is a 404; staff only
        as(ownerA, post(classify).contentType(MediaType.APPLICATION_JSON)
                .content("{\"examId\": \"" + first + "\", \"questionNo\": 1, \"branch\": \"COMMUN\", \"theme\": \" \"}"))
            .andExpect(status().isBadRequest());
        as(ownerA, post(classify).contentType(MediaType.APPLICATION_JSON)
                .content("{\"examId\": \"" + first + "\", \"questionNo\": 9, \"branch\": \"COMMUN\", \"theme\": \"X\"}"))
            .andExpect(status().isNotFound());
        as(ownerB, post(classify).contentType(MediaType.APPLICATION_JSON)
                .content("{\"examId\": \"" + first + "\", \"questionNo\": 1, \"branch\": \"COMMUN\", \"theme\": \"X\"}"))
            .andExpect(status().isNotFound());
        as(studentA1, post(classify).contentType(MediaType.APPLICATION_JSON)
                .content("{\"examId\": \"" + first + "\", \"questionNo\": 1, \"branch\": \"COMMUN\", \"theme\": \"X\"}"))
            .andExpect(status().isForbidden());
    }

    // the platform's bank (D-66): imported once, apart from the formation's own bank, drawn into a
    // generated test on request; the answer a trainer gives one of its questions is remembered
    @Test
    void thePlatformsBankStaysApartAndCanBeMixedIn() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        byte[] file = """
            [
              {"id": 1, "theme": "specialty", "source": "Test %1$s", "question": "Plateforme %1$s : question 1 ?", "options": {"A": "oui", "B": "non"}, "answer": "A"},
              {"id": 2, "theme": "specialty", "source": "Test %1$s", "question": "Plateforme %1$s : question 2 ?", "options": {"A": "oui", "B": "non", "C": "peut-être"}, "answer": "c, b"},
              {"id": 3, "theme": "commun", "source": "Test %1$s", "question": "Plateforme %1$s : question 3 ?", "options": {"A": "oui", "B": "non"}}
            ]""".formatted(tag).getBytes(StandardCharsets.UTF_8);
        try {
            PlatformBankImport.Result imported = platformImport.importJson(file);
            assertThat(imported.added()).isEqualTo(3);
            assertThat(platformImport.importJson(file).added()).isZero();   // once only

            JsonNode before = body(as(ownerA, get("/api/v1/bank")));
            assertThat(before.get("total").asInt()).isZero();
            int specialiteAnswered = platform(before, "SPECIALITE").get("answered").asInt();
            int commun = platform(before, "COMMUN").get("questions").asInt();
            assertThat(specialiteAnswered).isGreaterThanOrEqualTo(2);
            as(ownerA, get("/api/v1/bank/platform/SPECIALITE").param("q", "plateforme " + tag)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.questions[1].correct").value("BC"))
                .andExpect(jsonPath("$.questions[1].source").value("Test " + tag)).andExpect(jsonPath("$.questions[1].yours").value(false));
            as(studentA1, get("/api/v1/bank/platform/COMMUN")).andExpect(status().isForbidden());

            // drawn from the platform's bank, answered only: a draft with its key, its questions marked as the platform's
            String generate = "/api/v1/bank/generate";
            String gen = id(as(ownerA, post(generate).contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"Plateforme\", "
                    + "\"answeredOnly\": true, \"platformPicks\": [{\"branch\": \"SPECIALITE\", \"count\": 2}]}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.questions.length()").value(2))
                .andExpect(jsonPath("$.questions[0].platform").value(true)).andExpect(jsonPath("$.questions[0].topic").value("Spécialité")));
            as(ownerA, get("/api/v1/exams/" + gen + "/key")).andExpect(jsonPath("$.rows.length()").value(2));
            as(ownerA, post(generate).contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"Trop\", \"answeredOnly\": true, "
                    + "\"platformPicks\": [{\"branch\": \"SPECIALITE\", \"count\": " + (specialiteAnswered + 1) + "}]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message")
                    .value("La banque de la plateforme (Spécialité) n'a que " + specialiteAnswered + " questions avec leur réponse."));

            // a mix of the platform's Commun: its questions never join the formation's own bank, even corrected
            String mix = id(as(ownerA, post(generate).contentType(MediaType.APPLICATION_JSON).content("{\"title\": \"Mélange\", "
                    + "\"answeredOnly\": false, \"mixed\": {\"branches\": [{\"branch\": \"COMMUN\", \"platform\": true, \"count\": 1}]}}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.questions[0].platform").value(true)));
            JsonNode drawn = body(as(ownerA, get("/api/v1/exams/" + mix))).get("questions").get(0);
            boolean hadAnswer = body(as(ownerA, get("/api/v1/exams/" + mix + "/key"))).get("rows").size() == 1;
            String corrected = drawn.get("stem").asText() + " (corrigée)";
            as(ownerA, put("/api/v1/exams/" + mix + "/questions").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(
                    java.util.Map.of("questions", List.of(java.util.Map.of("from", 1, "stem", corrected, "options", drawn.get("options")))))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.questions[0].platform").value(true));
            key(ownerA, mix, "{\"questionNo\": 1, \"correctOptions\": \"A\"}").andExpect(status().isOk());
            JsonNode after = body(as(ownerA, get("/api/v1/bank")));
            assertThat(after.get("total").asInt()).isZero();
            assertThat(platform(after, "COMMUN").get("answered").asInt())
                .isEqualTo(platform(before, "COMMUN").get("answered").asInt() + (hadAnswer ? 0 : 1));
            // the answer is the formation's own, not another's
            as(ownerA, get("/api/v1/bank/platform/COMMUN").param("q", drawn.get("stem").asText()).param("size", "100"))
                .andExpect(jsonPath("$.questions[?(@.id && @.yours == true)].correct").value(contains("A")));
            as(ownerB, get("/api/v1/bank/platform/COMMUN").param("q", drawn.get("stem").asText()).param("size", "100"))
                .andExpect(jsonPath("$.questions[?(@.yours == true)]").isEmpty());

            // a question already in the formation's own tests is no longer offered from the platform's bank
            String own = createExam(ownerA);
            as(ownerA, put("/api/v1/exams/" + own + "/questions").contentType(MediaType.APPLICATION_JSON).content(
                    "{\"questions\": [{\"stem\": \"Plateforme " + tag + " : question 3 ?\", \"options\": [\"oui\", \"non\"]}]}"))
                .andExpect(status().isOk());
            JsonNode last = body(as(ownerA, get("/api/v1/bank")));
            assertThat(last.get("total").asInt()).isEqualTo(1);
            assertThat(platform(last, "COMMUN").get("questions").asInt()).isEqualTo(commun - 1);
        } finally {
            jdbc.update("delete from platform_question where source = ?", "Test " + tag);
        }
    }

    static JsonNode platform(JsonNode summary, String branch) {
        for (JsonNode b : summary.get("platform"))
            if (b.get("branch").asText().equals(branch))
                return b;
        throw new AssertionError("no branch " + branch);
    }

    @Test
    void aWordFileIsReadLikeAPdf() throws Exception {
        byte[] docx = TestDocx.create().p("Thème : Hydratation")
            .numbered(0, "Parmi les signes suivants, lesquels évoquent une déshydratation ?")
            .numbered(1, "Soif intense").numbered(1, "Polyurie claire")
            .numbered(0, "La fréquence respiratoire normale de l'adulte est de :")
            .numbered(1, "6 à 8 par minute").numbered(1, "12 à 20 par minute")
            .p("RÉPONSES").p("1 : a").p("2 : b").bytes();
        // a browser may send a Word file under a vague type: its bytes decide
        String exam = id(as(ownerA, multipart("/api/v1/exams").file(new MockMultipartFile("file", "Concours.docx",
            "application/octet-stream", docx)).param("title", "Concours Word")).andExpect(status().isCreated()));
        waitForReading(exam);

        as(ownerA, get("/api/v1/exams/" + exam)).andExpect(jsonPath("$.status").value("DRAFT"))
            .andExpect(jsonPath("$.testFile").value("WORD"))
            .andExpect(jsonPath("$.questions.length()").value(2))
            .andExpect(jsonPath("$.questions[1].options[1]").value("12 à 20 par minute"))
            .andExpect(jsonPath("$.warnings.length()").value(0));
        as(ownerA, get("/api/v1/exams/" + exam + "/key")).andExpect(jsonPath("$.rows.length()").value(2))
            .andExpect(jsonPath("$.rows[1].correctOptions").value("B"));
        as(ownerA, get("/api/v1/exams/" + exam + "/test-text")).andExpect(status().isOk())
            .andExpect(jsonPath("$.testFile").value("WORD"))
            .andExpect(jsonPath("$.text").value(startsWith("Thème : Hydratation\n1- Parmi les signes")));
        as(assistantA, get("/api/v1/exams/" + exam + "/test-pdf")).andExpect(status().isOk())
            .andExpect(content().contentType(DocxText.CONTENT_TYPE))
            .andExpect(result -> assertThat(result.getResponse().getHeader("Content-Disposition")).startsWith("attachment"));
        as(studentA1, get("/api/v1/exams/" + exam + "/test-text")).andExpect(status().isForbidden());
        verify(chatModel, never()).call(any(Prompt.class));

        // neither a PDF nor a Word file: refused with what to do
        as(ownerA, multipart("/api/v1/exams").file(new MockMultipartFile("file", "vieux.doc", "application/msword",
            "\u00d0\u00cf\u0011\u00e0 an old Word file".getBytes(StandardCharsets.ISO_8859_1))).param("title", "Vieux"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value(startsWith("Le fichier doit être un PDF ou un fichier Word (.docx).")));
    }

    @Test
    void aDraftIsDeletedWithItsQuestionsKeyAndFiles() throws Exception {
        String exam = draftWithQuestions();
        key(ownerA, exam, "{\"questionNo\": 1, \"correctOptions\": \"A\"}").andExpect(status().isOk());
        as(ownerA, multipart(HttpMethod.PUT, "/api/v1/exams/" + exam + "/test-pdf").file(pdf("v2.pdf")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("EXTRACTING"));
        waitForReading(exam);
        as(ownerA, multipart(HttpMethod.PUT, "/api/v1/exams/" + exam + "/answer-pdf").file(pdf("c.pdf"))).andExpect(status().isOk());
        as(ownerA, multipart(HttpMethod.PUT, "/api/v1/exams/" + exam + "/answer-pdf").file(pdf("c2.pdf"))).andExpect(status().isOk());
        // the replaced PDFs are gone: the test PDF and the answer PDF are left
        assertThat(count("select count(*) from files where tenant_id = ?", tenantA)).isEqualTo(2);

        as(assistantA, delete("/api/v1/exams/" + exam)).andExpect(status().isNoContent());
        as(ownerA, get("/api/v1/exams/" + exam)).andExpect(status().isNotFound());
        assertThat(count("select count(*) from files where tenant_id = ?", tenantA)).isZero();
        assertThat(count("select count(*) from exam_question where exam_id = ?", exam)).isZero();
        assertThat(count("select count(*) from answer_key where exam_id = ?", exam)).isZero();
    }

    // ---- a test from photos (D-70) ----

    static ChatResponse modelReply(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text),
            ChatGenerationMetadata.builder().finishReason("STOP").build())));
    }

    static MockMultipartFile photo(String name) {
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10, 'J', 'F', 'I', 'F'};
        return new MockMultipartFile("file", name, "image/jpeg", jpeg);
    }

    @Test
    void aTestIsMadeFromPhotosSentUntilFinishedWithTheAnswersProposedByTheAi() throws Exception {
        when(chatModel.call(any(Prompt.class))).thenReturn(
            modelReply("""
                {"questions": [
                  {"sourceNo": 1, "context": null, "stem": "Q1 ?", "options": ["a1", "b1", "c1"], "topic": "Hydratation", "unreadable": null},
                  {"sourceNo": 2, "context": null, "stem": "Q2 ?", "options": ["a2", "b2"], "topic": null, "unreadable": "option B floue"}]}"""),
            modelReply("""
                {"answers": [{"no": 1, "letters": ["C", "A"], "explanation": "Parce que."},
                             {"no": 2, "letters": ["B"], "explanation": "Évident."}]}"""));

        // no title (D-72): named after when it was created, until "Publier le test"
        String exam = id(as(ownerA, post("/api/v1/exams/photos").contentType(MediaType.APPLICATION_JSON)
            .content("{\"branch\": \"COMMUN\"}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("COLLECTING"))
            .andExpect(jsonPath("$.title").value(org.hamcrest.Matchers.startsWith("Photos du ")))
            .andExpect(jsonPath("$.testFile").value("IMAGES")).andExpect(jsonPath("$.images").value(0)));
        // students and other formations see nothing; "Terminer" needs a photo
        as(studentA1, post("/api/v1/exams/" + exam + "/photos/finish")).andExpect(status().isForbidden());
        as(ownerB, multipart("/api/v1/exams/" + exam + "/photos").file(photo("p.jpg"))).andExpect(status().isNotFound());
        as(ownerA, post("/api/v1/exams/" + exam + "/photos/finish")).andExpect(status().isBadRequest());

        // three photos, one removed: the next moves up; a PDF is not a photo
        for (String p : new String[] { "p1.jpg", "p2.jpg", "p3.jpg" })
            as(assistantA, multipart("/api/v1/exams/" + exam + "/photos").file(photo(p))).andExpect(status().isOk());
        as(ownerA, multipart("/api/v1/exams/" + exam + "/photos").file(pdf("x.pdf"))).andExpect(status().isBadRequest());
        as(ownerA, delete("/api/v1/exams/" + exam + "/photos/1")).andExpect(jsonPath("$.images").value(2));
        assertThat(count("select count(*) from files where tenant_id = ?", tenantA)).isEqualTo(2);
        as(ownerA, get("/api/v1/exams/" + exam + "/photos/2")).andExpect(status().isOk())
            .andExpect(content().contentType("image/jpeg"));
        as(ownerA, get("/api/v1/exams/" + exam + "/photos/3")).andExpect(status().isNotFound());
        as(ownerA, get("/api/v1/exams/" + exam + "/test-pdf")).andExpect(status().isNotFound());
        // the questions can't be edited, nor published, before the end
        as(ownerA, put("/api/v1/exams/" + exam + "/questions").contentType(MediaType.APPLICATION_JSON).content(QUESTIONS))
            .andExpect(status().isConflict());

        as(ownerA, post("/api/v1/exams/" + exam + "/photos/finish")).andExpect(jsonPath("$.status").value("EXTRACTING"));
        waitForReading(exam);
        as(ownerA, multipart("/api/v1/exams/" + exam + "/photos").file(photo("late.jpg"))).andExpect(status().isConflict());

        // the questions read, the AI's answers as the draft key and on each card, for the trainer to check
        as(ownerA, get("/api/v1/exams/" + exam)).andExpect(jsonPath("$.status").value("DRAFT"))
            .andExpect(jsonPath("$.questions.length()").value(2))
            .andExpect(jsonPath("$.questions[0].aiLetters").value("AC"))
            .andExpect(jsonPath("$.questions[0].aiExplanation").value("Parce que."))
            .andExpect(jsonPath("$.questions[0].theme.name").value("Hydratation"))
            .andExpect(jsonPath("$.warnings[?(@ =~ /Question 2 : difficile à lire.*/)]").exists())
            .andExpect(jsonPath("$.warnings[?(@ =~ /Réponses proposées par l'IA.*/)]").exists());
        as(ownerA, get("/api/v1/exams/" + exam + "/key")).andExpect(jsonPath("$.rows.length()").value(2))
            .andExpect(jsonPath("$.rows[0].correctOptions").value("AC"));

        // a text fix keeps the AI's hint on its question; the trainer's key is what counts
        as(ownerA, put("/api/v1/exams/" + exam + "/questions").contentType(MediaType.APPLICATION_JSON).content("""
            {"questions": [{"from": 2, "stem": "Q2 corrigée ?", "options": ["a2", "b2"]},
                           {"from": 1, "stem": "Q1 ?", "options": ["a1", "b1", "c1"]}]}""")).andExpect(status().isOk())
            .andExpect(jsonPath("$.questions[0].aiLetters").value("B"))
            .andExpect(jsonPath("$.questions[1].aiLetters").value("AC"));
        as(studentA1, get("/api/v1/exams/" + exam)).andExpect(status().isNotFound());

        // deleted with its photos
        as(ownerA, delete("/api/v1/exams/" + exam)).andExpect(status().isNoContent());
        assertThat(count("select count(*) from files where tenant_id = ?", tenantA)).isZero();
    }

    // ---- helpers ----

    Member member(String tenantId, UserRole role) {
        User user = new User("Test " + role, role.name().toLowerCase() + "-" + UUID.randomUUID() + "@exam-test.ma", "x", role);
        user.setTenantId(tenantId);
        User saved = userRepository.save(user);
        return new Member(saved.getId(), "Bearer " + jwtService.generateToken(saved));
    }

    ResultActions as(Member who, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", who.bearer()));
    }

    ResultActions answers(Member who, String url, String answers) throws Exception {
        return as(who, put(url).contentType(MediaType.APPLICATION_JSON).content("{\"answers\": " + answers + "}"));
    }

    ResultActions key(Member who, String exam, String rows) throws Exception {
        return as(who, put("/api/v1/exams/" + exam + "/key").contentType(MediaType.APPLICATION_JSON)
            .content("{\"rows\": [" + rows + "]}"));
    }

    // a real PDF with one line: too little text, so its reading fails as a scan
    static MockMultipartFile pdf(String name) throws java.io.IOException {
        return new MockMultipartFile("file", name, "application/pdf", TestPdfs.pdf(List.of("Document " + name)));
    }

    String createExam(Member who) throws Exception {
        String exam = id(as(who, multipart("/api/v1/exams").file(pdf("QCM 1.pdf")).param("title", "Examen blanc"))
            .andExpect(status().isCreated()));
        waitForReading(exam);
        return exam;
    }

    // the extraction runs in the background once the exam is committed
    void waitForReading(String exam) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            String status = jdbc.queryForObject("select status from exam where id = ?", String.class, exam);
            if (!"EXTRACTING".equals(status))
                return;
            Thread.sleep(100);
        }
        throw new AssertionError("the extraction of " + exam + " didn't end");
    }

    String draftWithQuestions() throws Exception {
        String exam = createExam(ownerA);
        as(ownerA, put("/api/v1/exams/" + exam + "/questions").contentType(MediaType.APPLICATION_JSON).content(QUESTIONS))
            .andExpect(status().isOk());
        return exam;
    }

    String publishedExam() throws Exception {
        String exam = draftWithQuestions();
        as(ownerA, post("/api/v1/exams/" + exam + "/publish")).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PUBLISHED"));
        return exam;
    }

    // key 1: A, 2: AB, 3: C
    String publishedExamWithPublishedKey() throws Exception {
        String exam = publishedExam();
        key(ownerA, exam, "{\"questionNo\": 1, \"correctOptions\": \"A\"}, {\"questionNo\": 2, \"correctOptions\": \"AB\"},"
            + " {\"questionNo\": 3, \"correctOptions\": \"C\"}").andExpect(status().isOk());
        as(ownerA, post("/api/v1/exams/" + exam + "/key/publish")).andExpect(status().isOk());
        return exam;
    }

    // the student's graded submission, then an open practice attempt (its id)
    String gradedThenPractice(Member student, String exam) throws Exception {
        answers(student, "/api/v1/exams/" + exam + "/submission/answers", "{\"1\": \"A\"}").andExpect(status().isOk());
        as(student, post("/api/v1/exams/" + exam + "/submission/grade")).andExpect(status().isOk());
        return id(as(student, post("/api/v1/exams/" + exam + "/practice")).andExpect(status().isOk()));
    }

    JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    String id(ResultActions result) throws Exception {
        return body(result).get("id").asText();
    }

    long count(String sql, String arg) {
        return jdbc.queryForObject(sql, Long.class, arg);
    }
}
