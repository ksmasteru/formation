package com.docuMind.backend.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.docuMind.backend.services.QcmText.Extracted;

// The extraction's text rules (docs/DESIGN.md §4.1), on invented text
class QcmTextTest {

    @Test
    void aPdfWithAlmostNoTextIsAScan() {
        assertThat(QcmText.looksScanned("  12  \n", 3)).isTrue();
        assertThat(QcmText.looksScanned("a".repeat(350), 3)).isFalse();
    }

    @Test
    void answerLinesNeverReachTheModel() {
        QcmText.Filtered f = QcmText.dropAnswerLines("""
            2. La fréquence respiratoire :
            a. 12 à 20
            Réponse : b
            Rép. : AC
            Bonnes réponses : A, B
            Corrigé : voir page 3
            La réponse attendue est courte""");
        assertThat(f.dropped()).containsExactly("Réponse : b", "Rép. : AC", "Bonnes réponses : A, B", "Corrigé : voir page 3");
        assertThat(f.text()).contains("a. 12 à 20").contains("La réponse attendue est courte").doesNotContain("Réponse : b");
    }

    @Test
    void answerMarksAreStrippedAndListed() {
        List<String> removed = new ArrayList<>();
        List<Extracted> clean = QcmText.clean(List.of(new Extracted(4, " ", "La SpO2 traduit : ",
            List.of("une hypoxémie (bonne réponse)", "une hypercapnie ✓", "une valeur normale*", "5 * 3 = 15"), "  soins  respiratoires ")),
            removed);
        Extracted q = clean.get(0);
        assertThat(q.options()).containsExactly("une hypoxémie", "une hypercapnie", "une valeur normale", "5 * 3 = 15");
        assertThat(q.context()).isNull();
        assertThat(q.stem()).isEqualTo("La SpO2 traduit :");
        assertThat(q.topic()).isEqualTo("Soins respiratoires");
        assertThat(removed).hasSize(3).allMatch(r -> r.startsWith("Question 1 : marque de bonne réponse retirée"));
    }

    @Test
    void invalidOutputIsExplainedInFrench() {
        assertThat(QcmText.errors(List.of())).containsExactly("Aucune question trouvée dans le PDF.");
        List<String> errors = QcmText.errors(List.of(
            new Extracted(1, null, "Q1 ?", List.of("seule"), null),
            new Extracted(2, null, "", List.of("a", "b"), null),
            new Extracted(3, null, "Q3 ?", List.of("a", "b", "c", "d", "e", "f", "g"), null),
            new Extracted(4, null, "Q4 ?", List.of("a", " "), null)));
        assertThat(errors).containsExactly(
            "La question 1 a 1 option (il en faut de 2 à 6).",
            "La question 2 n'a pas de texte.",
            "La question 3 a 7 options (il en faut de 2 à 6).",
            "La question 4 a une option vide.");
    }

    @Test
    void theReviewIsWarnedOfWhatToCheck() {
        String source = """
            14. Quelle est la dose ?
            A) 5 mg
            B) 10 mg
            16. D'après la figure 2, l’organe est :
            A) le foie
            B) la rate
            C) le rein""";
        List<String> warnings = QcmText.warnings(source, List.of(
            new Extracted(14, null, "Quelle est la dose ?", List.of("5 mg", "10 mgs"), null),
            new Extracted(16, null, "D'après la figure 2, l'organe est :", List.of("le foie", "la rate"), null)),
            List.of("Réponse : B"), List.of());
        assertThat(warnings).contains(
            "Ligne de réponse retirée du sujet : « Réponse : B ».",
            "Question 1 : l'option B n'est pas mot pour mot dans le PDF.",
            "Question 2 : elle parle d'une figure ou d'un schéma, que seul le PDF original montre.",
            "Option du PDF absente des questions : « le rein ».",
            "Numérotation du PDF : après le n° 14 vient le n° 16.");
        // ’ and ' count as the same apostrophe
        assertThat(warnings).noneMatch(w -> w.contains("Question 2 : l'énoncé"));
    }
}
