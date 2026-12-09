package com.docuMind.backend.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.docuMind.backend.services.QcmFormat.AnswerLine;
import com.docuMind.backend.services.QcmFormat.KeyDraft;
import com.docuMind.backend.services.QcmText.Extracted;

// The standard format read by code (DESIGN D-48), on invented text: questions, options, wrapped
// lines, topics, shared cases, the RÉPONSES section, and what makes a file go to the AI instead.
class QcmFormatTest {

    static String text(String... lines) {
        return String.join("\n", lines);
    }

    @Test
    void theRéponsesHeadingSplitsTheText() {
        QcmFormat.Split split = QcmFormat.split(text("1- Q ?", "a) x", "b) y", "RÉPONSES", "1 : a"));
        assertThat(split.questions()).isEqualTo(text("1- Q ?", "a) x", "b) y"));
        assertThat(split.answers()).isEqualTo("1 : a");

        assertThat(QcmFormat.split(text("1- Q ?", "Réponses :", "1 : b")).answers()).isEqualTo("1 : b");
        assertThat(QcmFormat.split(text("1- Q ?", "CORRIGÉ", "1 : b")).answers()).isEqualTo("1 : b");
        // a "Réponse : b" line is not the heading; the last heading wins
        assertThat(QcmFormat.split(text("1- Q ?", "Réponse : b")).answers()).isNull();
        assertThat(QcmFormat.split(text("Réponses", "1- Q ?", "RÉPONSES", "1 : c")).answers()).isEqualTo("1 : c");
    }

    @Test
    void questionsOptionsTopicsAndCasesAreRead() {
        QcmFormat.Parsed parsed = QcmFormat.questions(text(
            "INSTITUT DE TEST - Concours blanc",
            "Lisez bien chaque question.",
            "Thème : Cardiologie",
            "1- La fréquence cardiaque normale de l'adulte",
            "au repos est :",
            "a) 40 à 50 par minute",
            "b) 60 à 100 par",
            "minute",
            "c) 120 à 140 par minute",
            "Thème : Glycémie",
            "Cas clinique (questions 2 et 3) : Monsieur B., 58 ans,",
            "est retrouvé en sueur.",
            "2. Cette situation évoque :",
            "A) une hyperglycémie",
            "B) une hypoglycémie",
            "3) Il faut d'abord :",
            "a) du sucre",
            "b) de l'insuline",
            "5 - Une dose de 1.5 mg se prend",
            "12-14 heures après le repas :",
            "a) vrai",
            "b) faux"));

        assertThat(parsed.errors()).isEmpty();
        assertThat(parsed.warnings()).isEmpty();
        List<Extracted> q = parsed.questions();
        assertThat(q).extracting(Extracted::sourceNo).containsExactly(1, 2, 3, 5);
        assertThat(q.get(0).stem()).isEqualTo("La fréquence cardiaque normale de l'adulte au repos est :");
        assertThat(q.get(0).options()).containsExactly("40 à 50 par minute", "60 à 100 par minute", "120 à 140 par minute");
        assertThat(q.get(0).topic()).isEqualTo("Cardiologie");
        assertThat(q.get(0).context()).isNull();
        assertThat(q.get(1).context()).isEqualTo("Cas clinique (questions 2 et 3) : Monsieur B., 58 ans, est retrouvé en sueur.");
        assertThat(q.get(2).context()).isEqualTo(q.get(1).context());
        assertThat(q.get(2).topic()).isEqualTo("Glycémie");
        assertThat(q.get(3).context()).isNull();
        // "12-14 heures" is the wrapped stem, not question 12
        assertThat(q.get(3).stem()).isEqualTo("Une dose de 1.5 mg se prend 12-14 heures après le repas :");
    }

    // the layout of a real QCM (EXAM_PLAN.md slice 6): "Bloc …" titles between questions, one of them
    // wrapped, and the answers as a table under "TABLEAU DES BONNES RÉPONSES"
    @Test
    void sectionTitlesBecomeTopicsAndTheAnswerTableEndsTheQuestions() {
        String text = text(
            "QUESTIONNAIRE D'ÉVALUATION", "50 Questions",
            "Bloc I — Informations générales",
            "1.  Dans quel Bulletin Officiel le décret n° 2.25.615 a-t-il été publié ?",
            "A) B.O. n° 7485", "B) B.O. n° 7487",
            "Bloc IV — Secrétariat Général, Inspection Générale et Direction Générale de la",
            "Santé",
            "2.  Parmi les textes suivants, lesquels constituent des bases légales du décret n°",
            "2.25.615 ? (plusieurs",
            "réponses possibles)",
            "A) Loi-cadre n° 06.22", "B) Loi n° 08.22",
            "TABLEAU DES BONNES RÉPONSES",
            "N° | Réponse(s) N° | Réponse(s)",
            "Question 01", "Réponse : B", "Question 02", "Réponse : A, B");

        QcmFormat.Split split = QcmFormat.split(text);
        QcmFormat.Parsed parsed = QcmFormat.questions(split.questions());
        assertThat(parsed.errors()).isEmpty();
        assertThat(parsed.questions()).hasSize(2);
        assertThat(parsed.questions().get(0).topic()).isEqualTo("Informations générales");
        assertThat(parsed.questions().get(0).options()).containsExactly("B.O. n° 7485", "B.O. n° 7487");   // no title glued on
        assertThat(parsed.questions().get(1).topic())
            .isEqualTo("Secrétariat Général, Inspection Générale et Direction Générale de la Santé");
        assertThat(parsed.questions().get(1).stem())
            .isEqualTo("Parmi les textes suivants, lesquels constituent des bases légales du décret n° 2.25.615 ? (plusieurs réponses possibles)");
        assertThat(parsed.questions().get(1).options()).containsExactly("Loi-cadre n° 06.22", "Loi n° 08.22");

        // that table is not the format: one message, nothing guessed
        QcmFormat.Answers answers = QcmFormat.answers(split.answers());
        assertThat(answers.lines()).isEmpty();
        assertThat(answers.warnings()).singleElement().asString()
            .startsWith("La section des réponses ne suit pas le format « 1 : b »");
        assertThat(QcmFormat.key(answers.lines(), parsed.questions()).warnings()).isEmpty();
    }

    @Test
    void aCaseWithoutItsQuestionsGoesToTheNextOneOnly() {
        QcmFormat.Parsed parsed = QcmFormat.questions(text(
            "Cas clinique : Madame K., 72 ans.",
            "1- Q1 ?", "a) x", "b) y",
            "2- Q2 ?", "a) x", "b) y"));
        assertThat(parsed.questions().get(0).context()).isEqualTo("Cas clinique : Madame K., 72 ans.");
        assertThat(parsed.questions().get(1).context()).isNull();
        assertThat(parsed.warnings()).singleElement().asString().startsWith("Cas clinique sans « (questions … ) »");

        assertThat(QcmFormat.numbers("questions 4 à 6")).containsExactly(4, 5, 6);
        assertThat(QcmFormat.numbers("questions 2, 3 et 7")).containsExactly(2, 3, 7);
    }

    @Test
    void whatDoesNotFitIsAnError() {
        assertThat(QcmFormat.questions(text("1- Q ?", "a) x", "c) y")).errors())
            .containsExactly("Question n° 1 : l'option c) arrive où l'on attend l'option b).");
        assertThat(QcmFormat.questions(text("a) x", "1- Q ?", "a) x", "b) y")).errors())
            .singleElement().asString().startsWith("Une option apparaît avant la première question");
        // "A - …" labels (the AI-only fixture uses them) are not options: question 1 has none
        QcmFormat.Parsed dashes = QcmFormat.questions(text("1- Q ?", "A - x", "B - y", "2- Q ?", "a) x", "b) y"));
        assertThat(QcmText.errors(dashes.questions())).contains("La question 1 a 0 option (il en faut de 2 à 6).");
    }

    @Test
    void theRéponsesLinesAreRead() {
        QcmFormat.Answers answers = QcmFormat.answers(text(
            "1 : b", "2- a, c", "3) AC", "4 annulée", "5 = b et d", "6 b", "7 : peut-être", "", "2 : d"));
        assertThat(answers.lines()).containsExactly(new AnswerLine(1, "B", false), new AnswerLine(2, "AC", false),
            new AnswerLine(3, "AC", false), new AnswerLine(4, "", true), new AnswerLine(5, "BD", false),
            new AnswerLine(6, "B", false));
        assertThat(answers.warnings()).containsExactly(
            "Section RÉPONSES : le n° 2 apparaît deux fois, la première ligne est gardée.",
            "Section RÉPONSES : ligne non comprise « 7 : peut-être ».");
    }

    @Test
    void theKeyFollowsThePrintedNumbersAndNeverGuesses() {
        // printed 1, 2, 4 (no 3): the app numbers them 1, 2, 3
        List<Extracted> questions = List.of(
            new Extracted(1, null, "Q1", List.of("x", "y", "z", "t"), null),
            new Extracted(2, null, "Q2", List.of("x", "y"), null),
            new Extracted(4, null, "Q4", List.of("x", "y", "z"), null));
        QcmFormat.Key key = QcmFormat.key(List.of(new AnswerLine(1, "BD", false), new AnswerLine(2, "C", false),
            new AnswerLine(4, "", true), new AnswerLine(9, "A", false)), questions);

        assertThat(key.rows()).containsExactly(new KeyDraft(1, "BD", false), new KeyDraft(3, "", true));
        assertThat(key.warnings()).containsExactly(
            "Question 2 : la réponse « c » est impossible, la question a 2 options (a à b).",
            "Section RÉPONSES : le n° 9 ne correspond à aucune question.",
            "Section RÉPONSES : pas de réponse pour la question 2 (à cocher à la main).");
    }

    @Test
    void headersFootersAndPageNumbersAreDropped() {
        List<String> pages = List.of(
            text("Institut X - Concours 2026", "1- Une question qui", "a) x", "b) y", "2- Une autre question qui",
                "continue", "Page 1 / 3"),
            text("Institut X - Concours 2026", "sur la page suivante ?", "a) x", "b) y", "Page 2 / 3"),
            text("Institut X - Concours 2026", "RÉPONSES", "1 : a", "2 : b", "3"));
        String text = QcmFormat.withoutHeadersAndFooters(pages);
        assertThat(text).doesNotContain("Institut X").doesNotContain("Page ").doesNotContain("\n3\n");

        QcmFormat.Split split = QcmFormat.split(text);
        QcmFormat.Parsed parsed = QcmFormat.questions(split.questions());
        assertThat(parsed.errors()).isEmpty();
        assertThat(parsed.questions().get(1).stem()).isEqualTo("Une autre question qui continue sur la page suivante ?");
        assertThat(QcmFormat.answers(split.answers()).warnings()).isEmpty();
    }
}
