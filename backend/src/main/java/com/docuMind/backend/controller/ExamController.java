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
import com.docuMind.backend.model.BankForms.ClassifyInput;
import com.docuMind.backend.model.ExamForms.PublishInput;
import com.docuMind.backend.model.ExamForms.ResultsInput;
import com.docuMind.backend.model.enums.Branch;
import com.docuMind.backend.model.ExamForms.SourceText;
import com.docuMind.backend.model.CourseForms.ThemesInput;
import com.docuMind.backend.services.DocumentService.StoredFile;
import com.docuMind.backend.services.AnswerKeyService;
import com.docuMind.backend.services.ExamService;

import jakarta.validation.Valid;

// The formation's exams (docs/DESIGN.md §3, docs/EXAM_PLAN.md). OWNER and ASSISTANT create them from
// a test PDF, check the questions, publish; students see the published ones. Another formation's
// exam, or an unpublished one for a student, answers 404.
@RestController
@RequestMapping("/api/v1/exams")
public class ExamController {

    private final ExamService examService;
    private final AnswerKeyService answerKeyService;

    public ExamController(ExamService examService, AnswerKeyService answerKeyService) {
        this.examService = examService;
        this.answerKeyService = answerKeyService;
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

    // POST /api/v1/exams (multipart: file = the test PDF or Word file, title optional: the file's name
    // until "Publier le test", D-72): EXTRACTING, then DRAFT once its questions are read (or
    // EXTRACTION_FAILED with the reason)
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ExamDetail> create(@RequestParam(required = false) String title, @RequestParam MultipartFile file,
                                             @RequestParam(required = false) Branch branch,
                                             @RequestParam(required = false) String theme) throws IOException {
        return ResponseEntity.status(HttpStatus.CREATED).body(examService.create(title, file, branch, theme));
    }

    // PUT /api/v1/exams/{id}/questions: the whole list, in order. 409 once a student has started it
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PutMapping("/{id}/questions")
    public ExamDetail replaceQuestions(@PathVariable String id, @Valid @RequestBody QuestionsInput body) {
        return examService.replaceQuestions(id, body.questions());
    }

    // PUT /api/v1/exams/{id}/themes {themes: [{branch, name}]}: what the test is about, any mix of the
    // two branches (D-62); a new name is created in its branch
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PutMapping("/{id}/themes")
    public ExamDetail setThemes(@PathVariable String id, @Valid @RequestBody ThemesInput body) {
        return examService.setThemes(id, body.themes());
    }

    // POST /api/v1/exams/{id}/classify {branch, theme?, overwrite}: the test's questions in this branch,
    // each under its own label from the file, else this theme (D-65)
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PostMapping("/{id}/classify")
    public ExamDetail classify(@PathVariable String id, @Valid @RequestBody ClassifyInput body) {
        return examService.classify(id, body.branch(), body.theme(), body.overwrite());
    }

    // POST /api/v1/exams/{id}/publish {title, now: true} | {title, at: "2026-12-12T17:00:00Z"}: DRAFT ->
    // PUBLISHED, students see it, under that title (D-72; left out: kept). When its key is complete, when
    // the results go out is required (D-64); otherwise the title alone, or no body
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PostMapping("/{id}/publish")
    public ExamDetail publish(@PathVariable String id, @RequestBody(required = false) PublishInput body) {
        return answerKeyService.publishTest(id, body == null ? null : body.title(), body == null ? null : body.results());
    }

    // PUT /api/v1/exams/{id}/results {now: true} | {at: …}: when the results go out, chosen once the key is
    // complete, changed until they are out (D-64)
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PutMapping("/{id}/results")
    public ExamDetail setResults(@PathVariable String id, @RequestBody ResultsInput results) {
        return answerKeyService.setResults(id, results);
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

    // GET /api/v1/exams/{id}/test-pdf: the test file, to staff only (students answer in the app and
    // never get it, it may hold the RÉPONSES section: DESIGN D-51). A PDF is shown in the browser, a
    // Word file (D-53) is downloaded
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @GetMapping("/{id}/test-pdf")
    public ResponseEntity<ByteArrayResource> testPdf(@PathVariable String id) {
        return file(examService.testPdf(id));
    }

    // GET /api/v1/exams/{id}/test-text: {fileName, testFile, text}, the text the questions were read
    // from: the review shows it next to the cards for a Word file
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @GetMapping("/{id}/test-text")
    public SourceText testText(@PathVariable String id) {
        return examService.testText(id);
    }

    // PUT /api/v1/exams/{id}/test-pdf (multipart: file): another test PDF, before publishing only
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PutMapping(value = "/{id}/test-pdf", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ExamDetail replaceTestPdf(@PathVariable String id, @RequestParam MultipartFile file) throws IOException {
        return examService.replaceTestPdf(id, file);
    }

    // GET /api/v1/exams/{id}/answer-pdf: staff only (a graded student sees the key in their report, D-51)
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @GetMapping("/{id}/answer-pdf")
    public ResponseEntity<ByteArrayResource> answerPdf(@PathVariable String id) {
        return file(examService.answerPdf(id));
    }

    // PUT /api/v1/exams/{id}/answer-pdf (multipart: file): the answer PDF, correct options highlighted;
    // its highlights fill the draft key (warnings for what must be checked by hand)
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PutMapping(value = "/{id}/answer-pdf", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AnswerPdfResult setAnswerPdf(@PathVariable String id, @RequestParam MultipartFile file) throws IOException {
        return examService.setAnswerPdf(id, file);
    }

    // a PDF inline, anything else (a Word file) as a download; the file name is encoded (RFC 5987):
    // French names, accents
    private static ResponseEntity<ByteArrayResource> file(StoredFile stored) {
        boolean pdf = MediaType.APPLICATION_PDF_VALUE.equals(stored.file().getContentType());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition((pdf ? ContentDisposition.inline() : ContentDisposition.attachment())
            .filename(stored.file().getName(), StandardCharsets.UTF_8).build());
        headers.setContentLength(stored.data().length);
        return ResponseEntity.ok().headers(headers)
            .contentType(pdf ? MediaType.APPLICATION_PDF : MediaType.parseMediaType(stored.file().getContentType()))
            .body(new ByteArrayResource(stored.data()));
    }
}
