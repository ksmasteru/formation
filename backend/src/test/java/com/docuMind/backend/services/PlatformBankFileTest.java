package com.docuMind.backend.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.docuMind.backend.model.enums.Branch;
import com.fasterxml.jackson.databind.ObjectMapper;

// A file of the platform's bank (DESIGN D-66): its branch from "theme", options in letter order, an
// optional answer in any usual spelling, one row per wording; a bad row skipped with its reason.
class PlatformBankFileTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private PlatformBankFile.Parsed parse(String json) throws IOException {
        return PlatformBankFile.parse(json.getBytes(StandardCharsets.UTF_8), mapper);
    }

    @Test
    void questionsAreReadWithTheirBranchOptionsAndAnswer() throws IOException {
        PlatformBankFile.Parsed parsed = parse("""
            [
              {"id": 1, "theme": "specialty", "source": "EAP 2025", "question": "Un patient en choc :",
               "options": {"B": "deux voies veineuses", "A": "oxygène", "C": "attendre"}, "answer": "a, b"},
              {"id": 2, "theme": "commun", "question": "Le RAMED s'applique aux :", "options": ["indigents", "salariés"]},
              {"id": 3, "theme": "Spécialité", "question": "Q3 ?", "options": {"A": "x", "B": "y"}, "answers": ["B"]},
              {"id": 4, "branch": "commun", "question": "Q4 ?", "options": {"A": "x", "B": "y", "C": "z"}, "correct": "CA"}
            ]""");

        assertThat(parsed.skipped()).isEmpty();
        assertThat(parsed.rows()).hasSize(4);
        PlatformBankFile.Row first = parsed.rows().get(0);
        assertThat(first.branch()).isEqualTo(Branch.SPECIALITE);
        assertThat(first.source()).isEqualTo("EAP 2025");
        assertThat(first.options()).containsExactly("oxygène", "deux voies veineuses", "attendre");
        assertThat(first.correct()).isEqualTo("AB");
        assertThat(first.wording()).hasSize(64);
        assertThat(parsed.rows().get(1).branch()).isEqualTo(Branch.COMMUN);
        assertThat(parsed.rows().get(1).correct()).isNull();
        assertThat(parsed.rows().get(2).branch()).isEqualTo(Branch.SPECIALITE);
        assertThat(parsed.rows().get(2).correct()).isEqualTo("B");
        assertThat(parsed.rows().get(3).correct()).isEqualTo("AC");
    }

    @Test
    void theSameQuestionTwiceIsOneAndABadRowIsSkippedWithItsReason() throws IOException {
        PlatformBankFile.Parsed parsed = parse("""
            [
              {"id": 1, "theme": "commun", "question": "La  vaccination  BCG :", "options": {"A": "à la naissance", "B": "à 5 ans"}},
              {"id": 2, "theme": "commun", "question": "la vaccination BCG :", "options": {"A": "À la naissance", "B": "à 5 ans"}},
              {"id": 3, "theme": "pédiatrie", "question": "Q ?", "options": {"A": "x", "B": "y"}},
              {"id": 4, "theme": "commun", "question": "Q ?", "options": {"A": "x"}},
              {"id": 5, "theme": "commun", "question": "Q ?", "options": {"A": "x", "B": "y"}, "answer": "C"},
              {"id": 6, "theme": "commun", "question": "  ", "options": {"A": "x", "B": "y"}}
            ]""");

        assertThat(parsed.rows()).hasSize(1);
        assertThat(parsed.duplicates()).isEqualTo(1);
        assertThat(parsed.skipped()).containsExactly(
            "Question 3 : branche inconnue « pédiatrie » (« commun » ou « specialty »).",
            "Question 4 : il faut de 2 à 6 options.",
            "Question 5 : réponse « C » illisible ou hors des options.",
            "Question 6 : pas de texte de question.");
        assertThatThrownBy(() -> parse("{\"question\": \"Q ?\"}")).isInstanceOf(IOException.class);
    }

    // the file given as the starting point: every row read, its exact repeats counted once
    @Test
    void theBundledStartingPointIsReadWhole() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/platform-bank/eap-questions.json")) {
            assertThat(in).isNotNull();
            PlatformBankFile.Parsed parsed = PlatformBankFile.parse(in.readAllBytes(), mapper);
            assertThat(parsed.skipped()).isEmpty();
            assertThat(parsed.rows().size() + parsed.duplicates()).isEqualTo(1975);
            assertThat(parsed.rows()).extracting(PlatformBankFile.Row::branch).contains(Branch.COMMUN, Branch.SPECIALITE);
        }
    }
}
