package com.docuMind.backend.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.docuMind.backend.model.BankForms.BankQuestion;
import com.docuMind.backend.model.BankForms.BankSummary;
import com.docuMind.backend.model.BankForms.GenerateInput;
import com.docuMind.backend.model.BankForms.PlatformPage;
import com.docuMind.backend.model.BankForms.QuestionThemeInput;
import com.docuMind.backend.model.BankForms.QuestionThemeResult;
import com.docuMind.backend.model.BankForms.UnclassifiedQuestion;
import com.docuMind.backend.model.ExamForms.ExamDetail;
import com.docuMind.backend.model.enums.Branch;
import com.docuMind.backend.services.BankService;

import jakarta.validation.Valid;

// The question bank, the platform's bank beside it, and the tests generated from them (docs/DESIGN.md
// D-65, D-66): OWNER and ASSISTANT
@RestController
@RequestMapping("/api/v1/bank")
@PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
public class BankController {

    private final BankService bankService;

    public BankController(BankService bankService) {
        this.bankService = bankService;
    }

    // GET /api/v1/bank: {total, answered, unclassified, themes: [{themeId, branch, name, questions, answered}]}
    @GetMapping
    public BankSummary summary() {
        return bankService.summary();
    }

    // GET /api/v1/bank/themes/{id}: the theme's distinct questions, answered ones first
    @GetMapping("/themes/{id}")
    public List<BankQuestion> questions(@PathVariable String id) {
        return bankService.questions(id);
    }

    // GET /api/v1/bank/unclassified: the bank's questions not classified yet, to classify one by one
    @GetMapping("/unclassified")
    public List<UnclassifiedQuestion> unclassified() {
        return bankService.unclassified();
    }

    // POST /api/v1/bank/questions/classify {examId, questionNo, branch, theme}: that question and its
    // copies in the formation's tests → {questions, theme}
    @PostMapping("/questions/classify")
    public QuestionThemeResult classify(@Valid @RequestBody QuestionThemeInput body) {
        return bankService.classifyQuestion(body);
    }

    // GET /api/v1/bank/platform/{branch}?q=&page=&size=: a page of the platform's bank (D-66)
    @GetMapping("/platform/{branch}")
    public PlatformPage platform(@PathVariable Branch branch, @RequestParam(required = false) String q,
                                 @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return bankService.platformQuestions(branch, q, page, size);
    }

    // POST /api/v1/bank/generate {title, answeredOnly, picks: [{themeId, count}], platformPicks: [{branch, count}]}
    // or {title, answeredOnly, mixed: {themeIds, platformBranches, count}}: a new draft test
    @PostMapping("/generate")
    public ResponseEntity<ExamDetail> generate(@Valid @RequestBody GenerateInput body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(bankService.generate(body));
    }
}
