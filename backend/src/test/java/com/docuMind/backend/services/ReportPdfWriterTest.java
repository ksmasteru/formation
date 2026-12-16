package com.docuMind.backend.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import com.docuMind.backend.model.ExamForms.AttemptView;
import com.docuMind.backend.model.ResultForms.Outcome;
import com.docuMind.backend.model.ResultForms.Report;
import com.docuMind.backend.model.ResultForms.ReportRow;
import com.docuMind.backend.model.enums.AttemptStatus;

// The student's report as a PDF (D-67): every question, its options and marks, readable back as text
class ReportPdfWriterTest {

    static final Instant GRADED = Instant.parse("2026-12-09T13:30:00Z");

    static Report report(List<ReportRow> rows, int score, int total) {
        AttemptView a = new AttemptView("a", AttemptStatus.GRADED, Map.of(), score, total, GRADED, GRADED, GRADED, null, List.of());
        int[] n = new int[4];
        rows.forEach(r -> n[r.outcome().ordinal()]++);
        return new Report("e", "Planification sanitaire : série 2", null, a, n[0], n[1], n[2], n[3], rows);
    }

    static String text(byte[] pdf) throws IOException {
        try (PDDocument doc = PDDocument.load(pdf)) {
            return new PDFTextStripper().getText(doc);
        }
    }

    @Test
    void theReportHasTheScoreAndEveryQuestionWithItsMarks() throws IOException {
        List<ReportRow> rows = List.of(
            new ReportRow(1, 1, null, "La planification stratégique :",
                List.of("Définit les actions quotidiennes", "Fixe la vision à long terme", "Détermine les grandes orientations",
                    "Remplace la planification opérationnelle"), "Planification", "B", "BC", Outcome.WRONG),
            new ReportRow(2, 4, "Cas clinique : un patient de 62 ans\nTA 16/9, β-bloquant ≤ 50 mg → ?", "Que faites-vous ?",
                List.of("Rien", "J’appelle le médecin"), null, "B", "B", Outcome.RIGHT),
            new ReportRow(3, 5, null, "Question sans réponse 😀", List.of("Oui", "Non"), null, "", "A", Outcome.BLANK),
            new ReportRow(4, 6, null, "Question annulée", List.of("Oui", "Non"), null, "", "", Outcome.CANCELLED));
        byte[] pdf = ReportPdfWriter.pdf(report(rows, 1, 3), "Examen corrigé", "Salma Bennani");

        String text = text(pdf);
        assertThat(text).contains("EXAMEN CORRIGÉ", "Planification sanitaire : série 2", "Salma Bennani",
            "Corrigé le 9 décembre 2026 à 14:30", "1/3", "33 %",
            "Question 1 · Planification", "Question 2 · n° 4 du sujet", "Fausse", "Juste", "Sans réponse", "Annulée",
            "La planification stratégique :", "Fixe la vision à long terme", "Bonne réponse · votre choix", "Bonne réponse",
            // the embedded font prints what a pasted question holds; what it can't becomes "?"
            "β-bloquant ≤ 50 mg → ?", "J’appelle le médecin", "Question sans réponse ?", "Page 1 / ");
    }

    @Test
    void aLongReportBreaksIntoPagesAndKeepsEveryQuestion() throws IOException {
        List<ReportRow> rows = new ArrayList<>();
        String longCase = "Une phrase du cas clinique assez longue pour faire plusieurs lignes à elle seule. ".repeat(60);
        rows.add(new ReportRow(1, 1, longCase, "Après ce cas très long ?", List.of("Oui", "Non"), null, "A", "A", Outcome.RIGHT));
        for (int i = 2; i <= 40; i++)
            rows.add(new ReportRow(i, i, null, "Énoncé numéro " + i + " " + "x".repeat(200),
                List.of("Option a", "Option b", "Option c", "Option d"), null, "A", "B", Outcome.WRONG));
        byte[] pdf = ReportPdfWriter.pdf(report(rows, 1, 40), "Entraînement corrigé", null);

        try (PDDocument doc = PDDocument.load(pdf)) {
            assertThat(doc.getNumberOfPages()).isGreaterThan(5);
        }
        String text = text(pdf);
        for (int i = 1; i <= 40; i++)
            assertThat(text).containsPattern("Question " + i + "\\b");
        assertThat(text).contains("Après ce cas très long ?", "Énoncé numéro 40");
    }

    @Test
    void theFileNameHasNoCharacterAFileSystemRefuses() {
        assertThat(ReportPdfWriter.fileName("Rapport", "Test 3 : cardio / pharmaco?", null)).isEqualTo("Rapport - Test 3 cardio pharmaco.pdf");
        assertThat(ReportPdfWriter.fileName("Entraînement", "Série", GRADED)).isEqualTo("Entraînement - Série - 2026-12-09.pdf");
    }
}
