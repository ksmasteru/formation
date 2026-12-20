package com.docuMind.backend.controller;

import java.io.IOException;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.docuMind.backend.model.ExamForms.ExamDetail;
import com.docuMind.backend.model.ExamForms.PhotoExamInput;
import com.docuMind.backend.services.DocumentService.StoredFile;
import com.docuMind.backend.services.ExamImageService;

import jakarta.validation.Valid;

// A test from photos of its pages (docs/DESIGN.md D-70), staff only: create it, send the photos one at
// a time until "Terminer", then it is read and reviewed like any other test (ExamController).
@RestController
@RequestMapping("/api/v1/exams")
@PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
public class ExamImageController {

    private final ExamImageService imageService;

    public ExamImageController(ExamImageService imageService) {
        this.imageService = imageService;
    }

    // POST /api/v1/exams/photos {title?, branch?, theme?}: a test waiting for its photos (COLLECTING); no
    // title: named after the time it was created until "Publier le test" (D-72)
    @PostMapping("/photos")
    public ResponseEntity<ExamDetail> create(@Valid @RequestBody PhotoExamInput input) {
        return ResponseEntity.status(HttpStatus.CREATED).body(imageService.create(input.title(), input.branch(), input.theme()));
    }

    // POST /api/v1/exams/{id}/photos (multipart: file): the next page
    @PostMapping(value = "/{id}/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ExamDetail add(@PathVariable String id, @RequestParam MultipartFile file) throws IOException {
        return imageService.add(id, file);
    }

    // DELETE /api/v1/exams/{id}/photos/{page}: the next pages move up
    @DeleteMapping("/{id}/photos/{page}")
    public ExamDetail remove(@PathVariable String id, @PathVariable int page) {
        return imageService.remove(id, page);
    }

    // POST /api/v1/exams/{id}/photos/finish: EXTRACTING; the questions are read, the answers proposed
    @PostMapping("/{id}/photos/finish")
    public ExamDetail finish(@PathVariable String id) {
        return imageService.finish(id);
    }

    // POST /api/v1/exams/{id}/photos/verify-google: the same as "finish", read and answered by Gemini with
    // the Google Drive documents (D-73); 409 when Gemini isn't configured
    @PostMapping("/{id}/photos/verify-google")
    public ExamDetail verifyWithGoogle(@PathVariable String id) {
        return imageService.finishWithGoogle(id);
    }

    // POST /api/v1/exams/{id}/photos/verify-neon: the same, read and answered by Gemini's Neon model (D-75)
    @PostMapping("/{id}/photos/verify-neon")
    public ExamDetail verifyWithNeon(@PathVariable String id) {
        return imageService.finishWithNeon(id);
    }

    // GET /api/v1/exams/{id}/photos/{page}: the photo, to show next to the cards
    @GetMapping("/{id}/photos/{page}")
    public ResponseEntity<ByteArrayResource> image(@PathVariable String id, @PathVariable int page) {
        StoredFile stored = imageService.image(id, page);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(stored.file().getContentType()))
            .cacheControl(CacheControl.noStore()).contentLength(stored.data().length)
            .body(new ByteArrayResource(stored.data()));
    }
}
