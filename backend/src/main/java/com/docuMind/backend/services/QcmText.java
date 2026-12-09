package com.docuMind.backend.services;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// The text side of the question extraction (docs/DESIGN.md §4.1), pure and testable: scan check,
// answer lines removed before the model, answer marks stripped after it, validation, and the
// warnings shown on the review screen. Messages are in French: the trainer reads them.
public final class QcmText {

    private QcmText() {}

    // a question as the model returns it (options without their label, in order)
    public record Extracted(Integer sourceNo, String context, String stem, List<String> options, String topic) {}

    public record Filtered(String text, List<String> dropped) {}

    public static final String SCANNED = "PDF scanné non pris en charge : exportez le fichier Word en PDF.";
    static final int MAX_WARNINGS_PER_KIND = 15;

    // "Réponse : b", "Rép. : AC", "Corrigé :", "Bonnes réponses :", "Solution :"
    private static final Pattern ANSWER_LINE = Pattern.compile(
        "^\\s*(r[ée]ponses?|r[ée]p\\.|corrig[ée]s?|bonnes?\\s+r[ée]ponses?|solutions?)\\s*[:：]",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    // a mark showing a correct option, at the end of a stem or an option
    private static final Pattern MARK = Pattern.compile(
        "\\s*(\\(\\s*(bonnes?\\s+r[ée]ponses?|vrai|correcte?|juste)\\s*\\)|[✓✔☑]|\\*+)\\s*$",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    // an option line of the source: "A) …", "b. …", "C - …"
    private static final Pattern OPTION_LINE = Pattern.compile("^\\s*[A-Fa-f]\\s*[.)\\-–:]\\s+(\\S.*)$");
    private static final Pattern FIGURE = Pattern.compile("\\b(figure|schéma|schema|image|illustration|graphique|tableau ci-)",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    // fewer than ~100 letters a page: a scan (or an empty PDF)
    public static boolean looksScanned(String text, int pages) {
        long letters = text.chars().filter(Character::isLetter).count();
        return letters < 100L * Math.max(pages, 1);
    }

    public static Filtered dropAnswerLines(String text) {
        List<String> kept = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        for (String line : text.split("\\R"))
            (ANSWER_LINE.matcher(line).find() ? dropped : kept).add(line);
        return new Filtered(String.join("\n", kept), dropped.stream().map(String::strip).toList());
    }

    // the text without its trailing answer mark; what was removed goes to removed (for the review)
    public static String stripMark(String s, int questionNo, List<String> removed) {
        if (s == null)
            return null;
        Matcher m = MARK.matcher(s);
        if (!m.find())
            return s;
        removed.add("Question " + questionNo + " : marque de bonne réponse retirée « " + m.group(1).strip() + " ».");
        return s.substring(0, m.start()).strip();
    }

    // the questions with marks stripped, whitespace trimmed, topics cleaned; removed collects what went
    public static List<Extracted> clean(List<Extracted> questions, List<String> removed) {
        List<Extracted> out = new ArrayList<>();
        for (int i = 0; i < questions.size(); i++) {
            Extracted q = questions.get(i);
            int no = i + 1;
            List<String> options = q.options() == null ? List.of()
                : q.options().stream().map(o -> stripMark(o == null ? "" : o.strip(), no, removed)).toList();
            out.add(new Extracted(q.sourceNo(), blankToNull(stripMark(q.context(), no, removed)),
                stripMark(q.stem() == null ? "" : q.stem().strip(), no, removed), options, topic(q.topic())));
        }
        return out;
    }

    // why the output can't be used (empty: it can). Numbered by order, 1..n (DESIGN D-38)
    public static List<String> errors(List<Extracted> questions) {
        List<String> errors = new ArrayList<>();
        if (questions.isEmpty())
            errors.add("Aucune question trouvée dans le PDF.");
        for (int i = 0; i < questions.size(); i++) {
            Extracted q = questions.get(i);
            int no = i + 1;
            if (q.stem() == null || q.stem().isBlank())
                errors.add("La question " + no + " n'a pas de texte.");
            int n = q.options().size();
            if (n < 2 || n > 6)
                errors.add("La question " + no + " a " + n + " option" + (n > 1 ? "s" : "") + " (il en faut de 2 à 6).");
            if (q.options().stream().anyMatch(String::isBlank))
                errors.add("La question " + no + " a une option vide.");
        }
        return errors;
    }

    // what the trainer should check: answer lines and marks removed, text not found word for word,
    // option lines of the source missing from the output, printed-number gaps, figures
    public static List<String> warnings(String source, List<Extracted> questions, List<String> droppedLines,
                                        List<String> removedMarks) {
        List<String> warnings = new ArrayList<>();
        for (String line : droppedLines)
            warnings.add("Ligne de réponse retirée du sujet : « " + line + " ».");
        warnings.addAll(removedMarks);

        String src = norm(source);
        List<String> notVerbatim = new ArrayList<>();
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < questions.size(); i++) {
            Extracted q = questions.get(i);
            int no = i + 1;
            if (q.context() != null && !src.contains(norm(q.context())))
                notVerbatim.add("Question " + no + " : le contexte n'est pas mot pour mot dans le PDF.");
            if (!src.contains(norm(q.stem())))
                notVerbatim.add("Question " + no + " : l'énoncé n'est pas mot pour mot dans le PDF.");
            for (int o = 0; o < q.options().size(); o++) {
                if (!src.contains(norm(q.options().get(o))))
                    notVerbatim.add("Question " + no + " : l'option " + (char) ('A' + o) + " n'est pas mot pour mot dans le PDF.");
                all.append(norm(q.options().get(o))).append('\n');
            }
            if (FIGURE.matcher(q.stem()).find() || (q.context() != null && FIGURE.matcher(q.context()).find()))
                warnings.add("Question " + no + " : elle parle d'une figure ou d'un schéma, que seul le PDF original montre.");
        }
        cap(warnings, notVerbatim, "textes pas mot pour mot");

        List<String> missing = new ArrayList<>();
        String options = all.toString();
        for (String line : source.split("\\R")) {
            Matcher m = OPTION_LINE.matcher(line);
            // the source line still has its answer mark ("une hypoxémie (bonne réponse)"): compare without it
            if (m.matches() && !options.contains(norm(MARK.matcher(m.group(1)).replaceFirst(""))))
                missing.add("Option du PDF absente des questions : « " + m.group(1).strip() + " ».");
        }
        cap(warnings, missing, "options absentes");

        Integer previous = null;
        for (Extracted q : questions) {
            Integer n = q.sourceNo();
            if (n != null && previous != null && n != previous + 1)
                warnings.add(n.equals(previous) ? "Numérotation du PDF : le n° " + n + " apparaît deux fois."
                    : "Numérotation du PDF : après le n° " + previous + " vient le n° " + n + ".");
            if (n != null)
                previous = n;
        }
        return warnings;
    }

    // lower case, NFC, ’ → ', whitespace collapsed: for "word for word" comparisons
    public static String norm(String s) {
        if (s == null)
            return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFC).replace('’', '\'').replace(' ', ' ');
        return n.replaceAll("\\s+", " ").strip().toLowerCase();
    }

    // a question's wording, case, spaces and apostrophes aside: one question of a bank per wording (D-65, D-66)
    public static String wording(String context, String stem, List<String> options) {
        StringBuilder w = new StringBuilder(norm(context)).append('|').append(norm(stem));
        for (String o : options)
            w.append('|').append(norm(o));
        return w.toString();
    }

    static String topic(String t) {
        if (t == null || t.isBlank())
            return null;
        String s = t.strip().replaceAll("\\s+", " ");
        s = s.substring(0, 1).toUpperCase() + s.substring(1);
        return s.length() > 80 ? s.substring(0, 80).strip() : s;
    }

    private static void cap(List<String> into, List<String> items, String what) {
        into.addAll(items.subList(0, Math.min(items.size(), MAX_WARNINGS_PER_KIND)));
        if (items.size() > MAX_WARNINGS_PER_KIND)
            into.add("… et " + (items.size() - MAX_WARNINGS_PER_KIND) + " autres " + what + ".");
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
