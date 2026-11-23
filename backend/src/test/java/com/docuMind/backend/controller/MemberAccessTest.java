package com.docuMind.backend.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.docuMind.backend.config.SecurityConfig;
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
import com.docuMind.backend.services.MemberService;
import com.docuMind.backend.services.UserService;

// Member management through the real security chain (JWT filter, role rules, tenant scoping):
// only an OWNER may manage members, and only those of their own formation.
@WebMvcTest(controllers = MemberController.class, properties = {
    "app.jwt.secret=dGVzdC1vbmx5LXNlY3JldC1mb3ItdGhlLXdlYi1sYXllci10ZXN0cyEh",
    "app.jwt.expiration=60000"
})
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class, JwtService.class, CurrentUser.class, MemberService.class })
class MemberAccessTest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwtService;

    @MockitoBean UserRepository userRepository;
    @MockitoBean TenantRepository tenantRepository;
    @MockitoBean RefreshTokenRepository refreshTokenRepository;
    @MockitoBean LoginLinkRepository loginLinkRepository;
    @MockitoBean UserService userService;
    @MockitoBean LoginLinkService loginLinkService;
    @MockitoBean SubmissionRepository submissionRepository;

    static User account(String id, String email, UserRole role, String tenantId) {
        User user = new User(null, email, "hash", role);
        user.setId(id);
        user.setNames("Prénom", "Nom");
        user.setTenantId(tenantId);
        return user;
    }

    String bearer(User user) {
        return "Bearer " + jwtService.generateToken(user);
    }

    @Test
    void aStudentCannotManageMembers() throws Exception {
        mvc.perform(get("/api/v1/members").header("Authorization", bearer(account("s1", "s@a.ma", UserRole.STUDENT, "A"))))
            .andExpect(status().isForbidden());
    }

    @Test
    void anAssistantCannotManageMembers() throws Exception {
        mvc.perform(get("/api/v1/members").header("Authorization", bearer(account("a1", "a@a.ma", UserRole.ASSISTANT, "A"))))
            .andExpect(status().isForbidden());
    }

    @Test
    void anOwnerListsTheMembersOfTheirOwnFormation() throws Exception {
        when(userRepository.findByTenantIdAndRoleInOrderByNameAsc(eq("A"), any()))
            .thenReturn(List.of(account("s1", "s@a.ma", UserRole.STUDENT, "A")));
        mvc.perform(get("/api/v1/members").header("Authorization", bearer(account("o1", "o@a.ma", UserRole.OWNER, "A"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.members[0].email").value("s@a.ma"));
    }

    @Test
    void anOwnerGets404OnAMemberOfAnotherFormation() throws Exception {
        // s2 belongs to formation B: looked up within A, it is not found
        when(userRepository.findByIdAndTenantId("s2", "A")).thenReturn(Optional.empty());
        when(userRepository.findByIdAndTenantId("s2", "B")).thenReturn(Optional.of(account("s2", "s@b.ma", UserRole.STUDENT, "B")));
        mvc.perform(get("/api/v1/members/s2").header("Authorization", bearer(account("o1", "o@a.ma", UserRole.OWNER, "A"))))
            .andExpect(status().isNotFound());
    }
}
