package com.docuMind.backend.controller;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.docuMind.backend.config.SecurityConfig;
import com.docuMind.backend.exception.ConflictException;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.rag.DriveRagIngestionService;
import com.docuMind.backend.rag.DriveRagIngestionService.SyncResult;
import com.docuMind.backend.security.CurrentUser;
import com.docuMind.backend.security.JwtAuthenticationFilter;
import com.docuMind.backend.security.JwtService;
import com.docuMind.backend.services.ExamImageService;

// Who may use Google (DESIGN D-73), through the real security chain: the Drive sync is for the SUPER_ADMIN
// and the owners (the platform's documents), "Vérifier avec Google" for the staff of a formation; a
// server without Gemini answers 409 with what to do.
@WebMvcTest(controllers = { RagController.class, ExamImageController.class }, properties = {
    "app.jwt.secret=dGVzdC1vbmx5LXNlY3JldC1mb3ItdGhlLXdlYi1sYXllci10ZXN0cyEh",
    "app.jwt.expiration=60000"
})
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class, JwtService.class, CurrentUser.class })
class GoogleAccessTest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwtService;

    @MockitoBean DriveRagIngestionService ingestion;
    @MockitoBean ExamImageService imageService;

    final User admin = AccountRulesTest.account("sa", "admin@test.ma", UserRole.SUPER_ADMIN, null);
    final User owner = AccountRulesTest.account("o1", "o@a.ma", UserRole.OWNER, "A");
    final User assistant = AccountRulesTest.account("a1", "a@a.ma", UserRole.ASSISTANT, "A");
    final User student = AccountRulesTest.account("s1", "s@a.ma", UserRole.STUDENT, "A");

    ResultActions postAs(User who, String url) throws Exception {
        return mvc.perform(post(url).header("Authorization", "Bearer " + jwtService.generateToken(who)));
    }

    @Test
    void theDriveSyncIsForTheAdminAndTheOwners() throws Exception {
        when(ingestion.sync()).thenReturn(new SyncResult(3, 2, 0, 1, 0, 7, List.of("scan.jpg : type non pris en charge")));

        postAs(admin, "/api/rag/sync-drive").andExpect(status().isOk()).andExpect(jsonPath("$.added").value(2))
            .andExpect(jsonPath("$.chunks").value(7)).andExpect(jsonPath("$.skipped[0]").value("scan.jpg : type non pris en charge"));
        postAs(owner, "/api/rag/sync-drive").andExpect(status().isOk());
        postAs(assistant, "/api/rag/sync-drive").andExpect(status().isForbidden());
        postAs(student, "/api/rag/sync-drive").andExpect(status().isForbidden());
        mvc.perform(post("/api/rag/sync-drive")).andExpect(status().isForbidden());
        verify(ingestion, org.mockito.Mockito.times(2)).sync();
    }

    @Test
    void verifyingWithGoogleIsForTheStaff() throws Exception {
        when(imageService.finishWithGoogle("e1")).thenThrow(
            new ConflictException("Gemini n'est pas configuré sur le serveur (GEMINI_API_KEY) : utilisez « Terminer et lire le sujet »."));

        postAs(owner, "/api/v1/exams/e1/photos/verify-google").andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Terminer et lire le sujet")));
        postAs(assistant, "/api/v1/exams/e1/photos/verify-google").andExpect(status().isConflict());
        postAs(student, "/api/v1/exams/e1/photos/verify-google").andExpect(status().isForbidden());
        postAs(admin, "/api/v1/exams/e1/photos/verify-google").andExpect(status().isForbidden());
        verify(imageService, org.mockito.Mockito.times(2)).finishWithGoogle("e1");
        verify(imageService, never()).finish("e1");
    }

    @Test
    void verifyingWithGeminiNeonIsForTheStaff() throws Exception {
        when(imageService.finishWithNeon("e1")).thenThrow(
            new ConflictException("Gemini n'est pas configuré sur le serveur (GEMINI_API_KEY) : utilisez « Terminer et lire le sujet »."));

        postAs(owner, "/api/v1/exams/e1/photos/verify-neon").andExpect(status().isConflict());
        postAs(assistant, "/api/v1/exams/e1/photos/verify-neon").andExpect(status().isConflict());
        postAs(student, "/api/v1/exams/e1/photos/verify-neon").andExpect(status().isForbidden());
        postAs(admin, "/api/v1/exams/e1/photos/verify-neon").andExpect(status().isForbidden());
        verify(imageService, org.mockito.Mockito.times(2)).finishWithNeon("e1");
        verify(imageService, never()).finishWithGoogle("e1");
        verify(imageService, never()).finish("e1");
    }
}
