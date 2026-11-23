package com.docuMind.backend.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.docuMind.backend.model.ExamQuestion;
import com.docuMind.backend.support.TestPdfs;

// The draft key from an answer PDF's yellow highlights (D-40), on invented PDFs
class AnswerPdfKeyReaderTest {

    static final List<String> LINES = List.of(
        "Concours blanc - corrigé",                  // 0
        "1. Parmi les signes suivants, lesquels évoquent une déshydratation ?",   // 1 (a highlighted stem)
        "A) Soif intense",                           // 2 *
        "B) Pli cutané persistant",                  // 3
        "C) Polyurie claire",                        // 4
        "D) Sécheresse des muqueuses",               // 5 *
        "2. La fréquence respiratoire normale de l'adulte au repos est de :",     // 6
        "a. 6 à 8 cycles par minute",                // 7
        "b. 12 à 20 cycles par minute",              // 8 (annotation)
        "c. 25 à 30 cycles par minute",              // 9
        "3. L'unité de la glycémie capillaire est :",// 10
        "A. g/L",                                    // 11
        "B. mmol/L");                                // 12

    static final List<ExamQuestion> QUESTIONS = List.of(
        new ExamQuestion("e", 1, 1, null, "Parmi les signes suivants, lesquels évoquent une déshydratation ?",
            List.of("Soif intense", "Pli cutané persistant", "Polyurie claire", "Sécheresse des muqueuses")),
        new ExamQuestion("e", 2, 2, null, "La fréquence respiratoire normale de l'adulte au repos est de :",
            List.of("6 à 8 cycles par minute", "12 à 20 cycles par minute", "25 à 30 cycles par minute")),
        new ExamQuestion("e", 3, 3, null, "L'unité de la glycémie capillaire est :", List.of("g/L", "mmol/L")),
        new ExamQuestion("e", 4, 4, null, "Une question absente du corrigé ?", List.of("oui", "non")));

    final AnswerPdfKeyReader reader = new AnswerPdfKeyReader();

    @Test
    void highlightedOptionsFillTheKeyAndStemHighlightsAreIgnored() throws Exception {
        byte[] pdf = TestPdfs.pdf(LINES, Set.of(1, 2, 5), Set.of(8));
        AnswerPdfKeyReader.Result result = reader.read(pdf, QUESTIONS);
        assertThat(result.letters()).isEqualTo(Map.of(1, "AD", 2, "B"));
        assertThat(result.highlightedOptions()).isEqualTo(3);
        assertThat(result.warnings()).containsExactly(
            "Question 3 : aucune option surlignée, à remplir à la main.",
            "Question 4 : introuvable dans le PDF du corrigé.");
    }

    @Test
    void aTestPdfWithoutHighlightsGivesNothing() throws Exception {
        AnswerPdfKeyReader.Result result = reader.read(TestPdfs.pdf(LINES), QUESTIONS);
        assertThat(result.letters()).isEmpty();
        assertThat(result.highlightedOptions()).isZero();
    }
}
