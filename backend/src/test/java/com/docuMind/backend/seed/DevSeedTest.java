package com.docuMind.backend.seed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.docuMind.backend.model.Tenant;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.repository.TenantRepository;
import com.docuMind.backend.repository.UserRepository;
import com.docuMind.backend.security.JwtService;

// The dev seed against the compose Postgres (formation_test), with the "dev-seed" profile on, then
// its exam through the app's own endpoints, as the student and the owner would see it. Each test
// makes a formation of its own and deletes its rows afterwards.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({ "dbtest", "dev-seed" })
@Tag("db")
class DevSeedTest {

    @Autowired DevSeed devSeed;
    @Autowired MockMvc mvc;
    @Autowired JwtService jwtService;
    @Autowired TenantRepository tenantRepository;
    @Autowired UserRepository userRepository;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean ChatModel chatModel;   // the seed never calls it; no real OpenAI call from the tests

    String formation, tenantId, studentEmail;
    User owner, student;

    @BeforeEach
    void formation() {
        formation = "Formation dev-seed " + UUID.randomUUID();
        tenantId = tenantRepository.save(new Tenant(formation)).getId();
        owner = member(UserRole.OWNER);
        student = member(UserRole.STUDENT);
        studentEmail = student.getEmail();
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from practice_attempt where tenant_id = ?", tenantId);
        jdbc.update("delete from submission where tenant_id = ?", tenantId);
        jdbc.update("delete from exam where tenant_id = ?", tenantId);   // its questions and key cascade
        jdbc.update("delete from file_contents where id in (select id from files where tenant_id = ?)", tenantId);
        jdbc.update("delete from files where tenant_id = ?", tenantId);
        jdbc.update("delete from users where tenant_id = ?", tenantId);
        jdbc.update("delete from tenant where id = ?", tenantId);
    }

    @Test
    void seedsAPublishedExamWithAGradedSubmission() throws Exception {
        DevSeed.Result result = devSeed.seed(formation, studentEmail);
        assertThat(result.created()).isTrue();
        String exam = result.examId();

        as(student, get("/api/v1/exams")).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(exam)).andExpect(jsonPath("$[0].questionCount").value(10));
        as(student, get("/api/v1/exams/" + exam + "/submission/report")).andExpect(status().isOk())
            .andExpect(jsonPath("$.attempt.status").value("GRADED"))
            .andExpect(jsonPath("$.attempt.score").value(6)).andExpect(jsonPath("$.attempt.total").value(9))
            .andExpect(jsonPath("$.right").value(6)).andExpect(jsonPath("$.wrong").value(2))
            .andExpect(jsonPath("$.blank").value(1)).andExpect(jsonPath("$.cancelled").value(1))
            .andExpect(jsonPath("$.rows[6].outcome").value("CANCELLED"))
            .andExpect(jsonPath("$.rows[4].context").value(DemoExam.QUESTIONS.get(4).context()));
        as(student, get("/api/v1/exams/" + exam + "/key")).andExpect(status().isOk())
            .andExpect(jsonPath("$.published").value(true));
        as(student, get("/api/v1/exams/" + exam + "/test-pdf")).andExpect(status().isForbidden());   // staff only (D-51)
        as(owner, get("/api/v1/exams/" + exam + "/test-pdf")).andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PDF));

        as(owner, get("/api/v1/exams/" + exam + "/results")).andExpect(status().isOk())
            .andExpect(jsonPath("$.graded").value(1)).andExpect(jsonPath("$.rows[0].score").value(6));
        as(owner, get("/api/v1/exams/" + exam + "/analytics")).andExpect(status().isOk());
    }

    @Test
    void runsOnceOnly() {
        String exam = devSeed.seed(formation, studentEmail).examId();
        DevSeed.Result again = devSeed.seed(formation, studentEmail);
        assertThat(again.created()).isFalse();
        assertThat(again.examId()).isEqualTo(exam);
        assertThat(count("select count(*) from exam where tenant_id = ?")).isEqualTo(1);
        assertThat(count("select count(*) from submission where tenant_id = ?")).isEqualTo(1);
    }

    @Test
    void doesNothingWithoutItsFormationOrStudent() {
        assertThat(devSeed.seed("Formation qui n'existe pas " + UUID.randomUUID(), studentEmail).examId()).isNull();
        assertThat(devSeed.seed(formation, "personne-" + UUID.randomUUID() + "@exam-test.ma").examId()).isNull();
        assertThat(devSeed.seed(formation, owner.getEmail()).examId()).isNull();   // not a student
        assertThat(count("select count(*) from exam where tenant_id = ?")).isZero();
        assertThat(count("select count(*) from files where tenant_id = ?")).isZero();
    }

    User member(UserRole role) {
        User user = new User("Test " + role, role.name().toLowerCase() + "-" + UUID.randomUUID() + "@exam-test.ma", "x", role);
        user.setTenantId(tenantId);
        return userRepository.save(user);
    }

    ResultActions as(User who, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + jwtService.generateToken(who)));
    }

    long count(String sql) {
        return jdbc.queryForObject(sql, Long.class, tenantId);
    }
}
