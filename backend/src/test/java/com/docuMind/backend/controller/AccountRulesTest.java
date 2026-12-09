package com.docuMind.backend.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.docuMind.backend.config.RateLimiter;
import com.docuMind.backend.config.SecurityConfig;
import com.docuMind.backend.model.Tenant;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.repository.SubmissionRepository;
import com.docuMind.backend.repository.TenantRepository;
import com.docuMind.backend.repository.UserRepository;
import com.docuMind.backend.security.CurrentUser;
import com.docuMind.backend.security.JwtAuthenticationFilter;
import com.docuMind.backend.security.JwtService;
import com.docuMind.backend.security.LoginLinkRepository;
import com.docuMind.backend.security.LoginLinkService;
import com.docuMind.backend.security.RefreshTokenRepository;
import com.docuMind.backend.services.AskService;
import com.docuMind.backend.services.FormationService;
import com.docuMind.backend.services.MemberService;
import com.docuMind.backend.services.UserService;

// Who creates which account, and who may use the assistant (DESIGN D-54, D-55), through the real
// security chain: the SUPER_ADMIN creates the students, each in a formation; an OWNER creates
// assistants only; the assistant (the Q&A) answers staff, never students.
@WebMvcTest(controllers = { MemberController.class, FormationController.class, AskController.class }, properties = {
    "app.jwt.secret=dGVzdC1vbmx5LXNlY3JldC1mb3ItdGhlLXdlYi1sYXllci10ZXN0cyEh",
    "app.jwt.expiration=60000"
})
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class, JwtService.class, CurrentUser.class, MemberService.class,
    FormationService.class })
class AccountRulesTest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwtService;

    @MockitoBean UserRepository userRepository;
    @MockitoBean TenantRepository tenantRepository;
    @MockitoBean RefreshTokenRepository refreshTokenRepository;
    @MockitoBean LoginLinkRepository loginLinkRepository;
    @MockitoBean UserService userService;
    @MockitoBean LoginLinkService loginLinkService;
    @MockitoBean SubmissionRepository submissionRepository;
    @MockitoBean AskService askService;
    @MockitoBean RateLimiter rateLimiter;

    static final String PERSON = "{\"firstName\": \"Sara\", \"lastName\": \"Alaoui\", \"email\": \"sara@test.ma\", \"password\": \"12345678\"";

    static User account(String id, String email, UserRole role, String tenantId) {
        User user = new User(null, email, "hash", role);
        user.setId(id);
        user.setNames("Prénom", "Nom");
        user.setTenantId(tenantId);
        return user;
    }

    ResultActions postAs(User who, String url, String json) throws Exception {
        return mvc.perform(post(url).header("Authorization", "Bearer " + jwtService.generateToken(who))
            .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    final User admin = account("sa", "admin@test.ma", UserRole.SUPER_ADMIN, null);
    final User owner = account("o1", "o@a.ma", UserRole.OWNER, "A");
    final User student = account("s1", "s@a.ma", UserRole.STUDENT, "A");

    @Test
    void anOwnerCreatesAssistantsButNoStudent() throws Exception {
        postAs(owner, "/api/v1/members", PERSON + ", \"role\": \"STUDENT\"}").andExpect(status().isForbidden());
        verify(userService, never()).createAccount(anyString(), anyString(), anyString(), anyString(), any(), any(), any());

        when(userService.createAccount(anyString(), anyString(), anyString(), anyString(), eq(UserRole.ASSISTANT), eq("A"), anyString()))
            .thenReturn(account("a1", "sara@test.ma", UserRole.ASSISTANT, "A"));
        postAs(owner, "/api/v1/members", PERSON + ", \"role\": \"ASSISTANT\"}").andExpect(status().isCreated())
            .andExpect(jsonPath("$.role").value("ASSISTANT"));
    }

    @Test
    void theAdminCreatesAStudentInAFormation() throws Exception {
        Tenant formation = org.mockito.Mockito.mock(Tenant.class);
        when(formation.getId()).thenReturn("A");
        when(tenantRepository.findById("A")).thenReturn(Optional.of(formation));
        when(tenantRepository.findById("nope")).thenReturn(Optional.empty());
        when(userService.createAccount(eq("Sara"), eq("Alaoui"), eq("sara@test.ma"), eq("12345678"), eq(UserRole.STUDENT), eq("A"),
            eq("admin@test.ma"))).thenReturn(account("s2", "sara@test.ma", UserRole.STUDENT, "A"));

        postAs(admin, "/api/admin/formations/A/students", PERSON + "}").andExpect(status().isCreated())
            .andExpect(jsonPath("$.role").value("STUDENT")).andExpect(jsonPath("$.email").value("sara@test.ma"));
        postAs(admin, "/api/admin/formations/nope/students", PERSON + "}").andExpect(status().isNotFound());
        postAs(admin, "/api/admin/formations/A/students", "{\"firstName\": \"\"}").andExpect(status().isBadRequest());
        // nobody else
        postAs(owner, "/api/admin/formations/A/students", PERSON + "}").andExpect(status().isForbidden());
        postAs(student, "/api/admin/formations/A/students", PERSON + "}").andExpect(status().isForbidden());
    }

    @Test
    void theAssistantAnswersStaffOnly() throws Exception {
        postAs(student, "/api/v1/ask", "{\"question\": \"Qu'est-ce que l'AMO ?\"}").andExpect(status().isForbidden());
        verify(askService, never()).answerWithAiRag(any());
        postAs(owner, "/api/v1/ask", "{\"question\": \"Qu'est-ce que l'AMO ?\"}").andExpect(status().isOk());
        postAs(account("a1", "a@a.ma", UserRole.ASSISTANT, "A"), "/api/v1/ask", "{\"question\": \"AMO ?\"}")
            .andExpect(status().isOk());
    }
}
