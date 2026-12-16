package com.docuMind.backend.controller;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.docuMind.backend.model.ExamForms.AnswersInput;
import com.docuMind.backend.model.ExamForms.AttemptView;
import com.docuMind.backend.model.ResultForms.Progress;
import com.docuMind.backend.model.ResultForms.QuestionCorrection;
import com.docuMind.backend.model.ResultForms.RandomPractice;
import com.docuMind.backend.model.ResultForms.Report;
import com.docuMind.backend.services.AttemptService;
import com.docuMind.backend.services.AttemptService.ReportPdf;

import jakarta.validation.Valid;

// A student's own attempts at a published exam (docs/DESIGN.md §3 rules 2, 4, 5): the submission
// (the official score) and, once it is graded, practice. Students only; each sees their own.
@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasRole('STUDENT')")
public class AttemptController {

    private final AttemptService attemptService;

    public AttemptController(AttemptService attemptService) {
        this.attemptService = attemptService;
    }

    // GET /api/v1/exams/{id}/submission: 404 until the first answer is saved
    @GetMapping("/exams/{id}/submission")
    public AttemptView submission(@PathVariable String id) {
        return attemptService.getSubmission(id);
    }

    // PUT /api/v1/exams/{id}/submission/answers: the whole answer map ({"1": "AC"}), autosaved
    @PutMapping("/exams/{id}/submission/answers")
    public AttemptView saveSubmission(@PathVariable String id, @Valid @RequestBody AnswersInput body) {
        return attemptService.saveSubmission(id, body.answers());
    }

    // POST /api/v1/exams/{id}/submission/submit: "Envoyer mes réponses" (D-57). Frozen and visible to
    // the trainer; graded at once if the key is published, else when it is
    @PostMapping("/exams/{id}/submission/submit")
    public AttemptView submitSubmission(@PathVariable String id) {
        return attemptService.submitSubmission(id);
    }

    // POST /api/v1/exams/{id}/submission/grade: send and grade at once (409 until the key is published)
    @PostMapping("/exams/{id}/submission/grade")
    public AttemptView gradeSubmission(@PathVariable String id) {
        return attemptService.gradeSubmission(id);
    }

    // GET /api/v1/exams/{id}/practice: the student's practice attempts, newest first
    @GetMapping("/exams/{id}/practice")
    public List<AttemptView> practice(@PathVariable String id) {
        return attemptService.listPractice(id);
    }

    // POST /api/v1/exams/{id}/practice: a new blank attempt, or the one still open
    @PostMapping("/exams/{id}/practice")
    public AttemptView startPractice(@PathVariable String id) {
        return attemptService.startPractice(id);
    }

    // POST /api/v1/exams/{id}/practice/mistakes: "S'entraîner sur mes erreurs" (D-68), an attempt on the
    // questions wrong or blank in the latest graded attempt, or the one still open on them
    @PostMapping("/exams/{id}/practice/mistakes")
    public AttemptView startMistakesPractice(@PathVariable String id) {
        return attemptService.startMistakesPractice(id);
    }

    // GET /api/v1/exams/{id}/submission/report: the graded submission, question by question
    @GetMapping("/exams/{id}/submission/report")
    public Report submissionReport(@PathVariable String id) {
        return attemptService.submissionReport(id);
    }

    // GET /api/v1/exams/{id}/submission/report.pdf: the same report as a PDF to download (D-67)
    @GetMapping("/exams/{id}/submission/report.pdf")
    public ResponseEntity<ByteArrayResource> submissionReportPdf(@PathVariable String id) {
        return pdf(attemptService.submissionReportPdf(id));
    }

    // POST /api/v1/practice/random: "Au hasard", an attempt on one of the student's graded exams
    @PostMapping("/practice/random")
    public RandomPractice randomPractice() {
        return attemptService.randomPractice();
    }

    @GetMapping("/practice/{attemptId}/report")
    public Report practiceReport(@PathVariable String attemptId) {
        return attemptService.practiceReport(attemptId);
    }

    @GetMapping("/practice/{attemptId}/report.pdf")
    public ResponseEntity<ByteArrayResource> practiceReportPdf(@PathVariable String attemptId) {
        return pdf(attemptService.practiceReportPdf(attemptId));
    }

    // GET /api/v1/me/progress: the official score per exam and the practice history
    @GetMapping("/me/progress")
    public Progress progress() {
        return attemptService.progress();
    }

    @PutMapping("/practice/{attemptId}/answers")
    public AttemptView savePractice(@PathVariable String attemptId, @Valid @RequestBody AnswersInput body) {
        return attemptService.savePractice(attemptId, body.answers());
    }

    // POST …/questions/{no}/correction: "Corriger" on a question card (D-69), the key of that question,
    // which then can no longer change (409 until the key is published, or once the copy is sent)
    @PostMapping("/exams/{id}/submission/questions/{no}/correction")
    public QuestionCorrection correctSubmissionQuestion(@PathVariable String id, @PathVariable int no) {
        return attemptService.correctSubmissionQuestion(id, no);
    }

    @PostMapping("/practice/{attemptId}/questions/{no}/correction")
    public QuestionCorrection correctPracticeQuestion(@PathVariable String attemptId, @PathVariable int no) {
        return attemptService.correctPracticeQuestion(attemptId, no);
    }

    // GET …/corrections: the questions already corrected, with their key
    @GetMapping("/exams/{id}/submission/corrections")
    public List<QuestionCorrection> submissionCorrections(@PathVariable String id) {
        return attemptService.submissionCorrections(id);
    }

    @GetMapping("/practice/{attemptId}/corrections")
    public List<QuestionCorrection> practiceCorrections(@PathVariable String attemptId) {
        return attemptService.practiceCorrections(attemptId);
    }

    @PostMapping("/practice/{attemptId}/grade")
    public AttemptView gradePractice(@PathVariable String attemptId) {
        return attemptService.gradePractice(attemptId);
    }

    // a download; the file name is encoded (RFC 5987): French titles, accents
    private static ResponseEntity<ByteArrayResource> pdf(ReportPdf file) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment().filename(file.fileName(), StandardCharsets.UTF_8).build());
        return ResponseEntity.ok().headers(headers).contentType(MediaType.APPLICATION_PDF)
            .contentLength(file.data().length).body(new ByteArrayResource(file.data()));
    }
}
