package com.docuMind.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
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
import com.docuMind.backend.services.QcmText;
import com.docuMind.backend.support.TestPdfs;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.TenantRepository;
import com.docuMind.backend.repository.UserRepository;
import com.docuMind.backend.security.JwtService;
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
            jdbc.update("delete from exam where tenant_id = ?", t);   // its questions and key cascade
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
        as(studentA1, get("/api/v1/exams/" + exam + "/test-pdf")).andExpect(status().isNotFound());
        as(studentA1, get("/api/v1/exams/" + exam + "/key")).andExpect(status().isNotFound());
        answers(studentA1, "/api/v1/exams/" + exam + "/submission/answers", "{\"1\": \"A\"}").andExpect(status().isNotFound());
        as(studentA1, post("/api/v1/exams/" + exam + "/practice")).andExpect(status().isNotFound());
        as(ownerA, get("/api/v1/exams")).andExpect(jsonPath("$[0].status").value("DRAFT"));

        as(ownerA, post("/api/v1/exams/" + exam + "/publish")).andExpect(status().isOk());
        as(studentA1, get("/api/v1/exams/" + exam)).andExpect(status().isOk())
            .andExpect(jsonPath("$.locked").value(false))
            .andExpect(jsonPath("$.extractionError").value(nullValue()));
        as(studentA1, get("/api/v1/exams/" + exam + "/test-pdf")).andExpect(status().isOk())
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
    void theKeyAndTheAnswerPdfOpenOnlyAfterTheStudentsOwnGrading() throws Exception {
        String exam = publishedExamWithPublishedKey();
        as(ownerA, get("/api/v1/exams/" + exam + "/answer-pdf")).andExpect(status().isNotFound());   // not uploaded yet
        as(ownerA, multipart(HttpMethod.PUT, "/api/v1/exams/" + exam + "/answer-pdf").file(pdf("Corrigé.pdf")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.exam.hasAnswerPdf").value(true));

        as(studentA1, get("/api/v1/exams/" + exam + "/answer-pdf")).andExpect(status().isForbidden());
        as(studentA1, get("/api/v1/exams/" + exam + "/key")).andExpect(status().isForbidden());
        answers(studentA1, "/api/v1/exams/" + exam + "/submission/answers", "{\"1\": \"A\"}").andExpect(status().isOk());
        as(studentA1, get("/api/v1/exams/" + exam + "/answer-pdf")).andExpect(status().isForbidden());   // not graded yet

        as(studentA1, post("/api/v1/exams/" + exam + "/submission/grade")).andExpect(status().isOk());
        as(studentA1, get("/api/v1/exams/" + exam + "/answer-pdf")).andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.APPLICATION_PDF));
        as(studentA1, get("/api/v1/exams/" + exam + "/key")).andExpect(status().isOk());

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

        // "Au hasard" picks the only graded exam; its report after grading
        String practice = body(as(studentA1, post("/api/v1/practice/random")).andExpect(status().isOk())
            .andExpect(jsonPath("$.examId").value(exam))).get("attempt").get("id").asText();
        as(studentA1, get("/api/v1/practice/" + practice + "/report")).andExpect(status().isConflict());
        answers(studentA1, "/api/v1/practice/" + practice + "/answers", "{\"1\": \"A\", \"2\": \"AB\", \"3\": \"C\"}");
        as(studentA1, post("/api/v1/practice/" + practice + "/grade"));
        as(studentA1, get("/api/v1/practice/" + practice + "/report")).andExpect(jsonPath("$.right").value(3));
        as(studentA2, get("/api/v1/practice/" + practice + "/report")).andExpect(status().isNotFound());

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
        as(ownerA, multipart("/api/v1/exams").file(pdf("qcm.pdf")).param("title", "  ")).andExpect(status().isBadRequest());
        as(ownerA, multipart("/api/v1/exams").param("title", "Sans fichier")).andExpect(status().isBadRequest());
        as(ownerA, multipart("/api/v1/exams").file(pdf("qcm.pdf"))).andExpect(status().isBadRequest());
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
            .andExpect(jsonPath("$.warnings[0]").value("Ligne de réponse retirée du sujet : « Réponse : b »."));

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
