package com.docuMind.backend.services;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.docuMind.backend.services.QcmText.Extracted;

// The standard format of a test PDF (docs/DESIGN.md §4.1, D-48), read by code with no AI call:
//
//   Bloc II — Cardiologie                       optional: a section title ("Partie", "Chapitre"…) is a topic too
//   Thème : Cardiologie                         optional, for the questions that follow
//   Cas clinique (questions 2 et 3) : …         a case shared by those questions ("2 à 4" too)
//   1- La question …                            "1." and "1)" too; numbers go up
//   a) une option                               a) to f) in order, 2 to 6; long lines may wrap
//   …
//   RÉPONSES                                    the heading alone on its line ("Corrigé", "Tableau des
//                                               bonnes réponses" too), then one line per question
//   1 : b
//   2 : a, c
//   4 : annulée
//
// Anything the reader can't place is an error, and the file goes to the AI reading instead (D-49).
// Pure and testable; the messages are in French, for the trainer.
public final class QcmFormat {

    private QcmFormat() {}

    // answers: the text after the RÉPONSES heading, null when there is none
    public record Split(String questions, String answers) {}

    public record Parsed(List<Extracted> questions, List<String> errors, List<String> warnings) {}

    // one line of the RÉPONSES section: the printed number and its letters ("AC"), or cancelled
    public record AnswerLine(int printedNo, String letters, boolean cancelled) {}

    public record Answers(List<AnswerLine> lines, List<String> warnings) {}

    // a key row for the app's question number (1..n)
    public record KeyDraft(int questionNo, String letters, boolean cancelled) {}

    public record Key(List<KeyDraft> rows, List<String> warnings) {}

    private static final int CI = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;

    // "RÉPONSES", "Réponses :", "CORRIGÉ", "Corrigé type", "TABLEAU DES BONNES RÉPONSES", "Grille des
    // réponses", alone on the line (never "réponses possibles)", the end of a wrapped question)
    private static final Pattern HEADING = Pattern.compile(
        "^\\s*(?:(?:tableau|grille|liste|cl[ée])\\s+(?:des?\\s+)?)?(?:bonnes?\\s+)?(?:r[ée]ponses?|corrig[ée]s?(?:\\s+types?)?)\\s*:?\\s*$", CI);
    // "12- …", "12 - …", "12. …", "12) …"; not "12-14 heures" (a wrapped line) nor "1.5 mg"
    private static final Pattern QUESTION = Pattern.compile("^\\s*(\\d{1,3})\\s*(?:[-–]\\s*(?=\\D)|[.)]\\s+)(\\S.*)$");
    // "a) …", "B. …"
    private static final Pattern OPTION = Pattern.compile("^\\s*([a-fA-F])\\s*[.)]\\s*(\\S.*)$");
    private static final Pattern THEME = Pattern.compile("^\\s*th[èe]me\\s*:\\s*(.*)$", CI);
    // a section title between questions: "Bloc II — Structure et chiffres clés", "Partie 2 : Hygiène",
    // "Chapitre IV. …"; its text is the topic of the questions that follow
    private static final Pattern SECTION = Pattern.compile(
        "^\\s*(?:bloc|partie|section|chapitre|module|unit[ée])\\s+(?:[ivxlcdm]+|\\d{1,2}|[a-h])\\b\\s*(?:[—–:\\-.]\\s*)?(.*)$", CI);
    // "Cas clinique (questions 2 et 3) : …", "Cas : …", "Énoncé commun (questions 4 à 6) : …"
    private static final Pattern CASE = Pattern.compile(
        "^\\s*(?:cas(?:\\s+clinique)?|situation(?:\\s+clinique)?|[ée]nonc[ée]\\s+commun)\\s*(?:\\(([^)]*)\\))?\\s*:\\s*(.*)$", CI);
    // a RÉPONSES line: "1 : b", "2- a, c", "3) AC", "4 annulée"
    private static final Pattern ANSWER = Pattern.compile("^\\s*(\\d{1,3})\\s*(?:[:=\\-–.)]\\s*|\\s+)(.+?)\\s*$");
    private static final Pattern CANCELLED = Pattern.compile("^annul[ée]e?s?\\.?$", CI);
    // "3", "Page 3", "3 / 12", "page 3 sur 12": a page number, at the top or bottom of a page
    private static final Pattern PAGE_NO = Pattern.compile("^\\s*(page\\s*)?\\d{1,3}(\\s*(/|sur)\\s*\\d{1,3})?\\s*$", CI);
    private static final Pattern NUMBER = Pattern.compile("\\d{1,3}");

    // ---- the text ----

    // The pages' text as one, without what repeats at the top or bottom of the pages (a header, a
    // footer, a page number): those lines would otherwise end up inside a question that runs over a
    // page. A line the reader would take as a question, an option or an answer is always kept.
    public static String withoutHeadersAndFooters(List<String> pages) {
        List<List<String>> lines = new ArrayList<>();
        for (String page : pages)
            lines.add(new ArrayList<>(List.of(nfc(page).split("\\R", -1))));
        Map<String, Integer> seenOnPages = new HashMap<>();
        for (List<String> page : lines)
            for (String l : new HashSet<>(edges(page).stream().map(i -> shape(page.get(i))).toList()))
                seenOnPages.merge(l, 1, Integer::sum);
        int repeated = Math.max(2, (pages.size() + 1) / 2);
        StringBuilder out = new StringBuilder();
        for (List<String> page : lines) {
            Set<Integer> drop = new HashSet<>();
            for (int i : edges(page)) {
                String l = page.get(i);
                if (structural(l))
                    continue;
                if (PAGE_NO.matcher(l).matches() || (pages.size() >= 2 && seenOnPages.getOrDefault(shape(l), 0) >= repeated))
                    drop.add(i);
            }
            for (int i = 0; i < page.size(); i++)
                if (!drop.contains(i))
                    out.append(page.get(i)).append('\n');
        }
        return out.toString();
    }

    // the questions, and what follows the first answers heading after the first question (a
    // "Réponses" line above the questions, in the instructions, is not one)
    public static Split split(String text) {
        String[] lines = text.split("\\R", -1);
        int firstQuestion = -1;
        for (int i = 0; i < lines.length && firstQuestion < 0; i++)
            if (QUESTION.matcher(lines[i]).matches())
                firstQuestion = i;
        int at = -1;
        for (int i = firstQuestion + 1; i < lines.length && at < 0; i++)
            if (HEADING.matcher(lines[i]).matches())
                at = i;
        if (at < 0)
            return new Split(text, null);
        return new Split(String.join("\n", List.of(lines).subList(0, at)),
            String.join("\n", List.of(lines).subList(at + 1, lines.length)));
    }

    // ---- the questions ----

    private static final class Draft {
        final int printedNo;
        final StringBuilder stem;
        final String topic;
        final List<StringBuilder> options = new ArrayList<>();
        Context context;
        Draft(int printedNo, String stem, String topic) {
            this.printedNo = printedNo;
            this.stem = new StringBuilder(stem);
            this.topic = topic;
        }
    }

    // a shared case; numbers: the printed numbers it is for, empty = the next question only
    private static final class Context {
        final StringBuilder text;
        final Set<Integer> numbers;
        boolean used;
        Context(String text, Set<Integer> numbers) {
            this.text = new StringBuilder(text);
            this.numbers = numbers;
        }
    }

    public static Parsed questions(String text) {
        List<Draft> drafts = new ArrayList<>();
        List<Context> contexts = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Draft current = null;
        Context openContext = null;   // receives the lines that follow it, until the next question
        StringBuilder openSection = null;   // a section title, until the next question (it may wrap)
        String topic = null;
        int lastNo = 0;

        for (String raw : nfc(text).split("\\R")) {
            String line = raw.strip();
            if (line.isEmpty())
                continue;
            Matcher m;
            // a topic or a case sits between questions, not inside one
            boolean between = current == null || current.options.size() >= 2;
            if (between && (m = THEME.matcher(line)).matches()) {
                topic = QcmText.topic(m.group(1));
                openContext = null;
                openSection = null;
                continue;
            }
            if (between && (m = SECTION.matcher(line)).matches()) {
                openSection = new StringBuilder(m.group(1).isBlank() ? line : m.group(1));
                openContext = null;
                continue;
            }
            if (between && (m = CASE.matcher(line)).matches()) {
                Set<Integer> numbers = m.group(1) == null ? Set.of() : numbers(m.group(1));
                if (numbers.isEmpty())
                    warnings.add("Cas clinique sans « (questions … ) » : il n'est rattaché qu'à la question qui suit. « "
                        + shorten(line) + " »");
                if (openSection != null) {   // the section title ends where the case starts
                    topic = QcmText.topic(tidy(openSection.toString()));
                    openSection = null;
                }
                openContext = new Context(line, numbers);
                contexts.add(openContext);
                continue;
            }
            m = QUESTION.matcher(line);
            if (m.matches()) {
                int n = Integer.parseInt(m.group(1));
                boolean next = current == null || n == lastNo + 1 || (n > lastNo && current.options.size() >= 2);
                if (next) {
                    if (openSection != null)
                        topic = QcmText.topic(tidy(openSection.toString()));
                    openSection = null;
                    current = new Draft(n, m.group(2), topic);
                    current.context = contextFor(n, contexts);
                    drafts.add(current);
                    lastNo = n;
                    openContext = null;
                    continue;
                }
            }
            if ((m = OPTION.matcher(line)).matches()) {
                if (current == null) {
                    errors.add("Une option apparaît avant la première question : « " + shorten(line) + " ».");
                    continue;
                }
                char letter = Character.toLowerCase(m.group(1).charAt(0));
                char expected = (char) ('a' + current.options.size());
                if (letter != expected) {
                    errors.add("Question n° " + current.printedNo + " : l'option " + letter + ") arrive où l'on attend "
                        + (expected <= 'f' ? "l'option " + expected + ")" : "la question suivante") + ".");
                    continue;
                }
                current.options.add(new StringBuilder(m.group(2)));
                openContext = null;
                openSection = null;
                continue;
            }
            // the continuation of a wrapped line
            if (openSection != null)
                openSection.append(' ').append(line);
            else if (openContext != null)
                openContext.text.append(' ').append(line);
            else if (current == null)
                continue;   // the title and the instructions, before the first question
            else if (current.options.isEmpty())
                current.stem.append(' ').append(line);
            else
                current.options.get(current.options.size() - 1).append(' ').append(line);
        }

        for (Context c : contexts)
            if (!c.used)
                warnings.add("Un cas clinique n'est rattaché à aucune question : « " + shorten(c.text.toString()) + " »");
        List<Extracted> questions = new ArrayList<>();
        for (Draft d : drafts)
            questions.add(new Extracted(d.printedNo, d.context == null ? null : tidy(d.context.text.toString()),
                tidy(d.stem.toString()), d.options.stream().map(o -> tidy(o.toString())).toList(), d.topic));
        return new Parsed(questions, errors, warnings);
    }

    // the latest case that names this number, or one with no numbers waiting for its first question
    private static Context contextFor(int printedNo, List<Context> contexts) {
        for (int i = contexts.size() - 1; i >= 0; i--) {
            Context c = contexts.get(i);
            if (c.numbers.contains(printedNo) || (c.numbers.isEmpty() && !c.used)) {
                c.used = true;
                return c;
            }
        }
        return null;
    }

    // "questions 2 et 3" -> {2, 3}; "questions 2 à 4", "2-4" -> {2, 3, 4}; "questions 2, 3 et 5" -> {2, 3, 5}
    static Set<Integer> numbers(String text) {
        List<Integer> found = new ArrayList<>();
        Matcher m = NUMBER.matcher(text);
        while (m.find())
            found.add(Integer.parseInt(m.group()));
        Set<Integer> out = new TreeSet<>(found);
        if (found.size() == 2 && Pattern.compile("\\d\\s*(à|a|-|–|au)\\s*\\d", CI).matcher(text).find())
            for (int n = found.get(0); n <= found.get(1) && n - found.get(0) < 200; n++)
                out.add(n);
        return out;
    }

    // ---- the RÉPONSES section ----

    public static Answers answers(String text) {
        List<AnswerLine> lines = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<String> unreadable = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (String raw : nfc(text).split("\\R")) {
            String line = raw.strip();
            if (line.isEmpty())
                continue;
            Matcher m = ANSWER.matcher(line);
            if (!m.matches()) {
                unreadable.add(line);
                continue;
            }
            int no = Integer.parseInt(m.group(1));
            String rest = m.group(2).strip();
            AnswerLine answer;
            if (CANCELLED.matcher(rest).matches())
                answer = new AnswerLine(no, "", true);
            else {
                String letters = rest.replaceAll("(?i)\\bet\\b", " ").replaceAll("[\\s,;/+&).]+", "");
                if (!letters.matches("[a-fA-F]+")) {
                    unreadable.add(line);
                    continue;
                }
                answer = new AnswerLine(no, letters.toUpperCase(), false);
            }
            if (!seen.add(no)) {
                warnings.add("Section RÉPONSES : le n° " + no + " apparaît deux fois, la première ligne est gardée.");
                continue;
            }
            lines.add(answer);
        }
        if (lines.isEmpty()) {
            // a table or another layout: one message, not a line-by-line list
            warnings.add(unreadable.isEmpty() ? "La section RÉPONSES est vide : cochez les bonnes réponses à la main."
                : "La section des réponses ne suit pas le format « 1 : b » (une ligne par question) : aucune réponse n'a "
                    + "été lue. Cochez les bonnes réponses à la main, ou corrigez la section et relisez le fichier.");
            return new Answers(lines, warnings);
        }
        for (String l : unreadable.subList(0, Math.min(unreadable.size(), QcmText.MAX_WARNINGS_PER_KIND)))
            warnings.add("Section RÉPONSES : ligne non comprise « " + shorten(l) + " ».");
        if (unreadable.size() > QcmText.MAX_WARNINGS_PER_KIND)
            warnings.add("… et " + (unreadable.size() - QcmText.MAX_WARNINGS_PER_KIND) + " autres lignes non comprises.");
        return new Answers(lines, warnings);
    }

    // The answer lines matched to the questions by their printed number (the app's own number when a
    // question has none); a letter the question doesn't have, an unknown number and a question left
    // without its line are warnings, never guessed.
    public static Key key(List<AnswerLine> lines, List<Extracted> questions) {
        Map<Integer, Integer> byPrinted = new HashMap<>();
        for (int i = 0; i < questions.size(); i++) {
            Integer printed = questions.get(i).sourceNo();
            byPrinted.putIfAbsent(printed != null ? printed : i + 1, i + 1);
        }
        List<KeyDraft> rows = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Set<Integer> answered = new LinkedHashSet<>();
        for (AnswerLine line : lines) {
            Integer no = byPrinted.get(line.printedNo());
            if (no == null) {
                warnings.add("Section RÉPONSES : le n° " + line.printedNo() + " ne correspond à aucune question.");
                continue;
            }
            if (!answered.add(no))
                continue;
            if (line.cancelled()) {
                rows.add(new KeyDraft(no, "", true));
                continue;
            }
            int options = questions.get(no - 1).options().size();
            try {
                rows.add(new KeyDraft(no, AnswerNormaliser.normalise(line.letters(), options), false));
            } catch (IllegalArgumentException e) {
                answered.remove(no);
                warnings.add("Question " + no + " : la réponse « " + line.letters().toLowerCase() + " » est impossible, la question a "
                    + options + " options (a à " + (char) ('a' + options - 1) + ").");
            }
        }
        List<Integer> missing = new ArrayList<>();
        if (lines.isEmpty())
            return new Key(rows, warnings);   // answers() already said nothing could be read
        for (int no = 1; no <= questions.size(); no++)
            if (!answered.contains(no))
                missing.add(no);
        if (!missing.isEmpty())
            warnings.add("Section RÉPONSES : pas de réponse pour " + (missing.size() == 1 ? "la question " : "les questions ")
                + missing.stream().map(String::valueOf).collect(Collectors.joining(", ")) + " (à cocher à la main).");
        return new Key(rows, warnings);
    }

    // ---- helpers ----

    // the first and last three non-blank lines of a page: where headers, footers and numbers sit
    private static List<Integer> edges(List<String> page) {
        List<Integer> nonBlank = new ArrayList<>();
        for (int i = 0; i < page.size(); i++)
            if (!page.get(i).isBlank())
                nonBlank.add(i);
        Set<Integer> out = new LinkedHashSet<>();
        for (int k = 0; k < nonBlank.size(); k++)
            if (k < 3 || k >= nonBlank.size() - 3)
                out.add(nonBlank.get(k));
        return new ArrayList<>(out);
    }

    // a line the reader uses: never taken for a header or a footer
    private static boolean structural(String l) {
        return QUESTION.matcher(l).matches() || OPTION.matcher(l).matches() || THEME.matcher(l).matches()
            || CASE.matcher(l).matches() || SECTION.matcher(l).matches() || HEADING.matcher(l).matches()
            || (ANSWER.matcher(l).matches() && !PAGE_NO.matcher(l).matches());
    }

    // a header "Institut X - page 2" and "Institut X - page 3" are the same line
    private static String shape(String l) {
        return l.strip().replaceAll("\\s+", " ").replaceAll("\\d+", "#").toLowerCase();
    }

    private static String tidy(String s) {
        return s.replace('\u00A0', ' ').replaceAll("\\s+", " ").strip();
    }

    private static String nfc(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFC);
    }

    private static String shorten(String s) {
        String t = tidy(s);
        return t.length() > 90 ? t.substring(0, 87) + "…" : t;
    }
}
