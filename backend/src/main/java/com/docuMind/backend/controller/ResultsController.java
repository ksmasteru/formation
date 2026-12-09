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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.docuMind.backend.model.ResultForms.ExamAnalytics;
import com.docuMind.backend.model.ResultForms.ExamResults;
import com.docuMind.backend.model.ResultForms.FormationAnalytics;
import com.docuMind.backend.model.ResultForms.Report;
import com.docuMind.backend.model.ResultForms.StudentOverview;
import com.docuMind.backend.model.ResultForms.StudentResults;
import com.docuMind.backend.services.ResultsService;

// The students' results and the dashboard, for the trainer and assistants (docs/DESIGN.md rule 8,
// D-45). Official submissions only.
@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
public class ResultsController {

    private final ResultsService resultsService;

    public ResultsController(ResultsService resultsService) {
        this.resultsService = resultsService;
    }

    // GET /api/v1/exams/{id}/results: every student of the formation, their status and score
    @GetMapping("/exams/{id}/results")
    public ExamResults examResults(@PathVariable String id) {
        return resultsService.examResults(id);
    }

    // GET /api/v1/exams/{id}/results/{studentId}: that student's answers next to the key
    @GetMapping("/exams/{id}/results/{studentId}")
    public Report studentReport(@PathVariable String id, @PathVariable String studentId) {
        return resultsService.studentReport(id, studentId);
    }

    // GET /api/v1/exams/{id}/results.csv: for Excel (UTF-8 with BOM, ";")
    @GetMapping("/exams/{id}/results.csv")
    public ResponseEntity<ByteArrayResource> csv(@PathVariable String id) {
        byte[] body = resultsService.csv(id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment().filename(resultsService.csvName(id), StandardCharsets.UTF_8).build());
        return ResponseEntity.ok().headers(headers).contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
            .contentLength(body.length).body(new ByteArrayResource(body));
    }

    // GET /api/v1/students: the Students tab, each student's sent exams and average (D-58)
    @GetMapping("/students")
    public List<StudentOverview> students() {
        return resultsService.studentsOverview();
    }

    // GET /api/v1/students/{id}/results: one student across the published exams
    @GetMapping("/students/{id}/results")
    public StudentResults studentResults(@PathVariable String id) {
        return resultsService.studentResults(id);
    }

    // GET /api/v1/exams/{id}/analytics: where students fail on this exam
    @GetMapping("/exams/{id}/analytics")
    public ExamAnalytics examAnalytics(@PathVariable String id) {
        return resultsService.examAnalytics(id);
    }

    // GET /api/v1/analytics: the formation's dashboard
    @GetMapping("/analytics")
    public FormationAnalytics formationAnalytics() {
        return resultsService.formationAnalytics();
    }
}
