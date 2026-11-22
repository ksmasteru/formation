package com.docuMind.backend.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.docuMind.backend.config.SecurityConfig;
import com.docuMind.backend.model.FileContent;
import com.docuMind.backend.model.FileEntity;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.FileKind;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.repository.ChunkRepository;
import com.docuMind.backend.repository.DocumentRepository;
import com.docuMind.backend.repository.FileContentRepository;
import com.docuMind.backend.security.CurrentUser;
import com.docuMind.backend.security.JwtAuthenticationFilter;
import com.docuMind.backend.security.JwtService;
import com.docuMind.backend.services.DocumentService;
import com.docuMind.backend.services.IngestionService;

// The documents through the real security chain and the real DocumentService (repositories mocked):
// roles (only OWNER / ASSISTANT upload or delete), tenant isolation (another formation's file is a
// 404), correction files hidden from students, and only COURSE files ingested.
@WebMvcTest(controllers = DocumentController.class, properties = {
    "app.jwt.secret=dGVzdC1vbmx5LXNlY3JldC1mb3ItdGhlLXdlYi1sYXllci10ZXN0cyEh",
    "app.jwt.expiration=60000"
})
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class, JwtService.class, CurrentUser.class, DocumentService.class })
class DocumentAccessTest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwtService;

    @MockitoBean DocumentRepository documentRepository;
    @MockitoBean FileContentRepository fileContentRepository;
    @MockitoBean ChunkRepository chunkRepository;
    @MockitoBean IngestionService ingestionService;

    private static final MockMultipartFile PDF =
        new MockMultipartFile("file", "cours.pdf", "application/pdf", "%PDF-1.4 test".getBytes());

    String bearer(String id, UserRole role, String tenantId) {
        User user = new User(null, id + "@test.ma", "hash", role);
        user.setId(id);
        user.setTenantId(tenantId);
        return "Bearer " + jwtService.generateToken(user);
    }

    static FileEntity file(FileKind kind, String tenantId) {
        return new FileEntity("cours.pdf", "application/pdf", 13, kind, tenantId, "o1");
    }

    @Test
    void aStudentCannotUploadDocuments() throws Exception {
        mvc.perform(multipart("/api/v1/files/upload").file(PDF).header("Authorization", bearer("s1", UserRole.STUDENT, "A")))
            .andExpect(status().isForbidden());
        verify(documentRepository, never()).save(any());
    }

    @Test
    void aStudentCannotDeleteDocuments() throws Exception {
        mvc.perform(delete("/api/v1/files/delete/id/f1").header("Authorization", bearer("s1", UserRole.STUDENT, "A")))
            .andExpect(status().isForbidden());
    }

    @Test
    void anAssistantUploadsACourseDocumentWhichIsIngestedInTheirFormation() throws Exception {
        when(documentRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        mvc.perform(multipart("/api/v1/files/upload").file(PDF).header("Authorization", bearer("a1", UserRole.ASSISTANT, "A")))
            .andExpect(status().isOk());
        verify(ingestionService).ingest(anyString(), eq("A"), any(), eq("pdf"));
    }

    @Test
    void aUserOfFormationAGets404OnADocumentOfFormationB() throws Exception {
        FileEntity ofB = file(FileKind.COURSE, "B");
        when(documentRepository.findByIdAndTenantId(ofB.getId(), "B")).thenReturn(Optional.of(ofB));
        when(documentRepository.findByIdAndTenantId(ofB.getId(), "A")).thenReturn(Optional.empty());
        mvc.perform(get("/api/v1/files/id/" + ofB.getId()).header("Authorization", bearer("o1", UserRole.OWNER, "A")))
            .andExpect(status().isNotFound());
    }

    @Test
    void aStudentOpensACourseDocumentOfTheirFormation() throws Exception {
        FileEntity course = file(FileKind.COURSE, "A");
        when(documentRepository.findByIdAndTenantId(course.getId(), "A")).thenReturn(Optional.of(course));
        when(fileContentRepository.findById(course.getId())).thenReturn(Optional.of(new FileContent(course.getId(), "%PDF-1.4 test".getBytes())));
        mvc.perform(get("/api/v1/files/id/" + course.getId()).header("Authorization", bearer("s1", UserRole.STUDENT, "A")))
            .andExpect(status().isOk())
            .andExpect(content().bytes("%PDF-1.4 test".getBytes()));
    }

    @Test
    void aStudentCannotOpenACorrectionDocument() throws Exception {
        FileEntity correction = file(FileKind.CORRECTION, "A");
        when(documentRepository.findByIdAndTenantId(correction.getId(), "A")).thenReturn(Optional.of(correction));
        mvc.perform(get("/api/v1/files/id/" + correction.getId()).header("Authorization", bearer("s1", UserRole.STUDENT, "A")))
            .andExpect(status().isNotFound());
    }

    @Test
    void aStudentWhoSignedInWithALinkMustChooseAPasswordFirst() throws Exception {
        User student = new User(null, "s1@test.ma", "hash", UserRole.STUDENT);
        student.setId("s1");
        student.setTenantId("A");
        student.setMustChangePassword(true);
        mvc.perform(get("/api/v1/files").header("Authorization", "Bearer " + jwtService.generateToken(student)))
            .andExpect(status().isForbidden())
            .andExpect(content().string(org.hamcrest.Matchers.containsString("PASSWORD_CHANGE_REQUIRED")));
    }

    @Test
    void aSuperAdminHasNoFormationAndNoDocuments() throws Exception {
        mvc.perform(get("/api/v1/files").header("Authorization", bearer("root", UserRole.SUPER_ADMIN, null)))
            .andExpect(status().isForbidden());
    }
}
