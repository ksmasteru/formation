package com.docuMind.backend.controller;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.docuMind.backend.model.CourseForms.CourseView;
import com.docuMind.backend.model.CourseForms.ThemeUse;
import com.docuMind.backend.model.enums.Branch;
import com.docuMind.backend.services.CourseService;
import com.docuMind.backend.services.DocumentService.StoredFile;
import com.docuMind.backend.services.ThemeService;

// The "Cours" tab (docs/DESIGN.md D-61) and the formation's themes (D-62). OWNER and ASSISTANT upload
// and delete; every member lists and downloads.
@RestController
@RequestMapping("/api/v1")
public class CourseController {

    private final CourseService courseService;
    private final ThemeService themeService;

    public CourseController(CourseService courseService, ThemeService themeService) {
        this.courseService = courseService;
        this.themeService = themeService;
    }

    // GET /api/v1/courses: [{id, title, theme: {id, branch, name}, fileName, size, createdAt}], newest first
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT', 'STUDENT')")
    @GetMapping("/courses")
    public List<CourseView> list() {
        return courseService.list();
    }

    // POST /api/v1/courses (multipart: title, branch COMMUN|SPECIALITE, theme (a name), file = the PDF)
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PostMapping(value = "/courses", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<CourseView> upload(@RequestParam String title, @RequestParam Branch branch,
                                             @RequestParam String theme, @RequestParam MultipartFile file) throws IOException {
        return ResponseEntity.status(HttpStatus.CREATED).body(courseService.upload(title, branch, theme, file));
    }

    // GET /api/v1/courses/{id}/file: the PDF, as a download
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT', 'STUDENT')")
    @GetMapping("/courses/{id}/file")
    public ResponseEntity<ByteArrayResource> file(@PathVariable String id) {
        StoredFile stored = courseService.file(id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment().filename(stored.file().getName(), StandardCharsets.UTF_8).build());
        headers.setContentLength(stored.data().length);
        return ResponseEntity.ok().headers(headers).contentType(MediaType.APPLICATION_PDF).body(new ByteArrayResource(stored.data()));
    }

    // DELETE /api/v1/courses/{id}: the course and its PDF
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @DeleteMapping("/courses/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        courseService.delete(id);
        return ResponseEntity.noContent().build();
    }

    // GET /api/v1/themes: [{id, branch, name, courses, exams}], by branch then name: the suggestions
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @GetMapping("/themes")
    public List<ThemeUse> themes() {
        return themeService.list();
    }
}
