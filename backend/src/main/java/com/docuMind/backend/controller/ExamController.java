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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.docuMind.backend.model.ExamForms.AnswerPdfResult;
import com.docuMind.backend.model.ExamForms.ExamDetail;
import com.docuMind.backend.model.ExamForms.ExamSummary;
import com.docuMind.backend.model.ExamForms.QuestionsInput;
import com.docuMind.backend.services.DocumentService.StoredFile;
import com.docuMind.backend.services.ExamService;

import jakarta.validation.Valid;

// The formation's exams (docs/DESIGN.md §3, docs/EXAM_PLAN.md). OWNER and ASSISTANT create them from
// a test PDF, check the questions, publish; students see the published ones. Another formation's
// exam, or an unpublished one for a student, answers 404.
@RestController
@RequestMapping("/api/v1/exams")
public class ExamController {

    private final ExamService examService;

    public ExamController(ExamService examService) {
        this.examService = examService;
    }

    // GET /api/v1/exams: staff every exam, a student the published ones with their own submission
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT', 'STUDENT')")
    @GetMapping
    public List<ExamSummary> list() {
        return examService.list();
    }

    // GET /api/v1/exams/{id}: the exam and its questions (never the key)
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT', 'STUDENT')")
    @GetMapping("/{id}")
    public ExamDetail get(@PathVariable String id) {
        return examService.get(id);
    }

    // POST /api/v1/exams (multipart: title, file = the test PDF): EXTRACTING, then DRAFT once its
    // questions are read (or EXTRACTION_FAILED with the reason)
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ExamDetail> create(@RequestParam String title, @RequestParam MultipartFile file) throws IOException {
        return ResponseEntity.status(HttpStatus.CREATED).body(examService.create(title, file));
    }

    // PUT /api/v1/exams/{id}/questions: the whole list, in order. 409 once a student has started it
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PutMapping("/{id}/questions")
    public ExamDetail replaceQuestions(@PathVariable String id, @Valid @RequestBody QuestionsInput body) {
        return examService.replaceQuestions(id, body.questions());
    }

    // POST /api/v1/exams/{id}/publish: DRAFT -> PUBLISHED, students see it
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PostMapping("/{id}/publish")
    public ExamDetail publish(@PathVariable String id) {
        return examService.publish(id);
    }

    // POST /api/v1/exams/{id}/extraction: reads the questions again (before publishing; replaces them
    // and the key when it ends)
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PostMapping("/{id}/extraction")
    public ExamDetail rerunExtraction(@PathVariable String id) {
        return examService.rerunExtraction(id);
    }

    // DELETE /api/v1/exams/{id}: before publishing only
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        examService.delete(id);
        return ResponseEntity.noContent().build();
    }

    // GET /api/v1/exams/{id}/test-pdf: shown in the browser
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT', 'STUDENT')")
    @GetMapping("/{id}/test-pdf")
    public ResponseEntity<ByteArrayResource> testPdf(@PathVariable String id) {
        return inlinePdf(examService.testPdf(id));
    }

    // PUT /api/v1/exams/{id}/test-pdf (multipart: file): another test PDF, before publishing only
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PutMapping(value = "/{id}/test-pdf", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ExamDetail replaceTestPdf(@PathVariable String id, @RequestParam MultipartFile file) throws IOException {
        return examService.replaceTestPdf(id, file);
    }

    // GET /api/v1/exams/{id}/answer-pdf: staff always, a student once their submission is graded (rule 9)
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT', 'STUDENT')")
    @GetMapping("/{id}/answer-pdf")
    public ResponseEntity<ByteArrayResource> answerPdf(@PathVariable String id) {
        return inlinePdf(examService.answerPdf(id));
    }

    // PUT /api/v1/exams/{id}/answer-pdf (multipart: file): the answer PDF, correct options highlighted;
    // its highlights fill the draft key (warnings for what must be checked by hand)
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PutMapping(value = "/{id}/answer-pdf", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AnswerPdfResult setAnswerPdf(@PathVariable String id, @RequestParam MultipartFile file) throws IOException {
        return examService.setAnswerPdf(id, file);
    }

    // the file name is encoded (RFC 5987): French names, accents
    private static ResponseEntity<ByteArrayResource> inlinePdf(StoredFile stored) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.inline().filename(stored.file().getName(), StandardCharsets.UTF_8).build());
        headers.setContentLength(stored.data().length);
        return ResponseEntity.ok().headers(headers).contentType(MediaType.APPLICATION_PDF)
            .body(new ByteArrayResource(stored.data()));
    }
}
