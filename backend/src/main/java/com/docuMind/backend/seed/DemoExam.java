package com.docuMind.backend.seed;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;

import com.docuMind.backend.model.AnswerKey;
import com.docuMind.backend.model.ExamQuestion;

// The exam of the dev seed (docs/EXAM_PLAN.md slice 5): ten INVENTED questions (never a trainer's
// file), their key with one question cancelled, and the answers of the seeded student's graded
// submission. The test PDF is printed from the same text, so the review screen and "Voir le sujet
// original" show the same questions.
public final class DemoExam {

    public static final String TITLE = "Test de démonstration (dev-seed)";
    public static final String FILE_NAME = "test-demonstration.pdf";

    private static final String CASE = "Cas clinique (questions 5 et 6) : Monsieur B., 58 ans, diabétique de type 2, "
        + "est retrouvé en sueur et confus. Sa glycémie capillaire est à 0,45 g/L.";

    // key: the correct letters, "" for the cancelled one; answer: the student's letters, "" = blank
    record Question(String topic, String context, String stem, List<String> options, String key, boolean cancelled,
                    String answer) {}

    // the student: 6 right (2, 3, 5, 6, 8, 10), 2 wrong (1 half right, 4), 1 blank (9), and 7 is
    // cancelled, so 6 / 9
    static final List<Question> QUESTIONS = List.of(
        q("Hygiène", null, "La friction hydro-alcoolique des mains :", "BC", "B",
            "remplace le lavage sur des mains visiblement souillées",
            "se fait sur des mains sèches",
            "dure environ 30 secondes",
            "nécessite un rinçage à l'eau"),
        q("Constantes", null, "La fréquence cardiaque normale de l'adulte au repos est comprise entre :", "B", "B",
            "40 et 50 battements par minute",
            "60 et 100 battements par minute",
            "110 et 130 battements par minute",
            "140 et 160 battements par minute"),
        q("Pharmacologie", null, "Avant d'administrer un médicament, l'infirmier vérifie :", "ABCE", "ABCE",
            "le bon patient",
            "le bon médicament",
            "la bonne dose",
            "la couleur de l'emballage",
            "la bonne voie d'administration"),
        q("Pharmacologie", null, "L'antidote des antivitamines K (AVK) est :", "A", "B",
            "la vitamine K",
            "le sulfate de protamine",
            "la naloxone",
            "le flumazénil"),
        q("Glycémie", CASE, "Cette situation correspond à :", "B", "B",
            "une hyperglycémie",
            "une hypoglycémie",
            "une acidocétose",
            "une glycémie normale"),
        q("Glycémie", CASE, "Monsieur B. est conscient et peut avaler. L'infirmier lui donne en premier :", "A", "A",
            "du sucre ou une boisson sucrée",
            "de l'insuline rapide",
            "un repas riche en graisses",
            "rien, en attendant le médecin"),
        // two options say the same value in two units: cancelled in the key
        cancelled("Constantes", "La pression artérielle normale de l'adulte au repos est d'environ :", "B",
            "12/8 cmHg",
            "120/80 mmHg",
            "18/11 cmHg",
            "80/40 mmHg"),
        q("Oxygénation", null, "La saturation en oxygène (SpO2) d'un adulte sain est :", "C", "C",
            "inférieure à 85 %",
            "entre 85 et 89 %",
            "entre 95 et 100 %",
            "supérieure à 100 %"),
        q("Hygiène", null, "Les aiguilles et les objets coupants souillés sont éliminés :", "A", "",
            "dans un collecteur rigide pour objets piquants et tranchants",
            "dans le sac des ordures ménagères",
            "après avoir recapuchonné l'aiguille",
            "dans un sac en papier"),
        q("Urgences", null, "Chez l'adulte, les compressions thoraciques se font à une fréquence de :", "C", "C",
            "30 à 40 par minute",
            "60 à 80 par minute",
            "100 à 120 par minute",
            "150 à 180 par minute",
            "plus de 200 par minute"));

    private DemoExam() {}

    private static Question q(String topic, String context, String stem, String key, String answer, String... options) {
        return new Question(topic, context, stem, List.of(options), key, false, answer);
    }

    private static Question cancelled(String topic, String stem, String answer, String... options) {
        return new Question(topic, null, stem, List.of(options), "", true, answer);
    }

    public static List<ExamQuestion> questions(String examId) {
        List<ExamQuestion> list = new ArrayList<>();
        for (int i = 0; i < QUESTIONS.size(); i++) {
            Question q = QUESTIONS.get(i);
            list.add(new ExamQuestion(examId, i + 1, i + 1, q.context(), q.stem(), q.options(), q.topic()));
        }
        return list;
    }

    public static List<AnswerKey> key(String examId) {
        List<AnswerKey> list = new ArrayList<>();
        for (int i = 0; i < QUESTIONS.size(); i++)
            list.add(new AnswerKey(examId, i + 1, QUESTIONS.get(i).key(), QUESTIONS.get(i).cancelled()));
        return list;
    }

    // {"1":"B", …}; blank questions left out, as autosave stores them
    public static Map<String, String> answers() {
        Map<String, String> answers = new LinkedHashMap<>();
        for (int i = 0; i < QUESTIONS.size(); i++)
            if (!QUESTIONS.get(i).answer().isEmpty())
                answers.put(String.valueOf(i + 1), QUESTIONS.get(i).answer());
        return answers;
    }

    // the test PDF's lines, before wrapping: a header, then each question and its options lettered
    // A), B)…, the shared case printed once before its first question
    static List<String> lines() {
        List<String> lines = new ArrayList<>();
        lines.add("INSTITUT DE DÉMONSTRATION - " + TITLE + " - Soins infirmiers");
        lines.add("Durée : 20 minutes. Plusieurs réponses possibles par question.");
        String lastContext = null;
        for (int i = 0; i < QUESTIONS.size(); i++) {
            Question q = QUESTIONS.get(i);
            lines.add("");
            if (q.context() != null && !q.context().equals(lastContext))
                lines.add(q.context());
            lastContext = q.context();
            lines.add((i + 1) + ". " + q.stem());
            for (int o = 0; o < q.options().size(); o++)
                lines.add((char) ('A' + o) + ") " + q.options().get(o));
        }
        return lines;
    }

    private static final PDType1Font FONT = PDType1Font.HELVETICA;
    private static final float SIZE = 11, LEADING = 16, LEFT = 50, WIDTH = PDRectangle.A4.getWidth() - 2 * LEFT;

    // A4 pages, Helvetica 11, long lines wrapped on word boundaries
    public static byte[] pdf() {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPageContentStream content = null;
            float y = 0;
            for (String line : lines()) {
                for (String part : wrap(line)) {
                    if (content == null || y < 60) {
                        if (content != null)
                            content.close();
                        PDPage page = new PDPage(PDRectangle.A4);
                        doc.addPage(page);
                        content = new PDPageContentStream(doc, page);
                        y = 790;
                    }
                    if (!part.isEmpty()) {
                        content.beginText();
                        content.setFont(FONT, SIZE);
                        content.newLineAtOffset(LEFT, y);
                        content.showText(part);
                        content.endText();
                    }
                    y -= LEADING;
                }
            }
            if (content != null)
                content.close();
            doc.save(out);
            return out.toByteArray();
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<String> wrap(String line) throws IOException {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : line.split(" ")) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (!current.isEmpty() && FONT.getStringWidth(candidate) / 1000 * SIZE > WIDTH) {
                parts.add(current.toString());
                current = new StringBuilder(word);
            }
            else
                current = new StringBuilder(candidate);
        }
        parts.add(current.toString());
        return parts;
    }
}
