package com.docuMind.backend.services;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDPageContentStream.AppendMode;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;

import com.docuMind.backend.model.ResultForms.Outcome;
import com.docuMind.backend.model.ResultForms.Report;
import com.docuMind.backend.model.ResultForms.ReportRow;

// A student's graded report as a PDF (DESIGN.md D-67): the score, then every question as on the
// screen (its case, its text, each option with the student's tick, the correct ones and the wrong
// choices marked), on A4 pages, light and printable. Liberation Sans (bundled with PDFBox) is embedded
// for the Unicode of pasted questions ("β", "≤", "→"); a character it lacks becomes "?".
public final class ReportPdfWriter {

    private ReportPdfWriter() {}

    // heading: "Examen corrigé" / "Entraînement corrigé"
    public static byte[] pdf(Report report, String heading, String studentName) {
        try (PDDocument doc = new PDDocument(); InputStream ttf = fontFile()) {
            Pages w = new Pages(doc, PDType0Font.load(doc, ttf));
            w.cover(report, heading, studentName);
            for (ReportRow row : report.rows())
                w.question(row);
            w.footers(report.title() + (studentName == null ? "" : " · " + studentName));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // the font PDFBox itself falls back on (pdfbox-2.x.jar); ReportPdfWriterTest fails if it moves
    private static InputStream fontFile() throws IOException {
        InputStream in = PDFont.class.getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf");
        if (in == null)
            throw new IOException("Police LiberationSans introuvable dans PDFBox");
        return in;
    }

    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy 'à' HH:mm", Locale.FRENCH)
        .withZone(ZoneId.of("Africa/Casablanca"));

    // the app's light tokens (index.css)
    static final Color INK = new Color(0x0c0f12), MUTED = new Color(0x4f5862), SUBTLE = new Color(0x5d6773),
        BORDER = new Color(0xe1e4e8), PRIMARY = new Color(0x1a75bc), OK = new Color(0x177334), WARN = new Color(0x8a5c00),
        CRIT = new Color(0xcf222e), CASE_BG = new Color(0xf3f4f6), WHITE = Color.WHITE;

    static Color tint(Color c, float amount) {   // c over white at this opacity
        return new Color(Math.round(255 - (255 - c.getRed()) * amount), Math.round(255 - (255 - c.getGreen()) * amount),
            Math.round(255 - (255 - c.getBlue()) * amount));
    }

    record Look(String label, Color color) {}

    static Look look(Outcome o) {
        if (o == null)
            return new Look("", BORDER);
        return switch (o) {
            case RIGHT -> new Look("Juste", OK);
            case WRONG -> new Look("Fausse", CRIT);
            case BLANK -> new Look("Sans réponse", WARN);
            case CANCELLED -> new Look("Annulée", SUBTLE);
        };
    }

    // ---- layout ----

    static final float PAGE_W = PDRectangle.A4.getWidth(), PAGE_H = PDRectangle.A4.getHeight();
    static final float MARGIN = 44, TOP = PAGE_H - 48, BOTTOM = 52, CONTENT_W = PAGE_W - 2 * MARGIN;
    static final float PAD = 12;                          // inside a question card
    static final float GAP = 12;                          // between cards
    static final float INNER_W = CONTENT_W - 2 * PAD;

    // one piece of a question card, placed whole; a card breaks across pages between pieces
    private record Piece(float height, Draw draw) {}

    @FunctionalInterface
    private interface Draw {
        void at(float top) throws IOException;
    }

    private static final class Pages {
        final PDDocument doc;
        final PDFont font;
        PDPageContentStream c;
        float y;

        Pages(PDDocument doc, PDFont font) {
            this.doc = doc;
            this.font = font;
        }

        void newPage() throws IOException {
            if (c != null)
                c.close();
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            c = new PDPageContentStream(doc, page);
            y = TOP;
        }

        // ---- the first block: the heading, the score, the counts ----

        void cover(Report r, String heading, String studentName) throws IOException {
            newPage();
            text(heading.toUpperCase(Locale.FRENCH), MARGIN, y - 9, 9, PRIMARY, true);
            y -= 16;
            for (String line : wrap(r.title(), 18, CONTENT_W)) {
                text(line, MARGIN, y - 18, 18, INK, true);
                y -= 23;
            }
            var a = r.attempt();
            String when = a.gradedAt() == null ? null : "Corrigé le " + DATE.format(a.gradedAt());
            String sub = studentName == null ? when : when == null ? studentName : studentName + " · " + when;
            if (sub != null) {
                y -= 2;
                text(sub, MARGIN, y - 10, 10, MUTED, false);
                y -= 14;
            }
            y -= 12;

            // the score card
            float h = a.total() != null && a.total() == 0 ? 104 : 90, top = y;
            roundRect(MARGIN, top - h, CONTENT_W, h, 6, null, BORDER, 0.8f);
            text("Note", MARGIN + 16, top - 24, 10, MUTED, false);
            String score = a.total() == null || a.total() == 0 ? "—" : a.score() + "/" + a.total();
            text(score, MARGIN + 16, top - 56, 28, INK, true);
            if (a.total() != null && a.total() > 0)
                text(Math.round(100.0 * a.score() / a.total()) + " %", MARGIN + 24 + width(score, 28, true), top - 56, 15, MUTED, false);
            float x = MARGIN + 16, base = top - 78;
            if (a.total() != null && a.total() == 0) {
                text("Toutes les questions ont été annulées.", x, base, 9.5f, MUTED, false);
                base -= 16;
            }
            x = count(x, base, Outcome.RIGHT, r.right());
            x = count(x, base, Outcome.WRONG, r.wrong());
            x = count(x, base, Outcome.BLANK, r.blank());
            if (r.cancelled() > 0)
                count(x, base, Outcome.CANCELLED, r.cancelled());
            y = top - h - 16;

            text("Case cochée : votre choix.  Encadré vert : bonne réponse.  Encadré rouge : choix faux.", MARGIN, y - 9, 9, SUBTLE, false);
            y -= 26;
            text("Toutes les questions", MARGIN, y - 11, 11, INK, true);
            y -= 22;
        }

        // a pill "Juste" then its number; returns where the next starts
        float count(float x, float base, Outcome o, int n) throws IOException {
            float w = pill(look(o), x, base);
            String v = String.valueOf(n);
            text(v, x + w + 5, base, 10, INK, true);
            return x + w + 5 + width(v, 10, true) + 16;
        }

        // ---- a question card ----

        void question(ReportRow row) throws IOException {
            Look look = look(row.outcome());
            boolean cancelled = row.outcome() == Outcome.CANCELLED;
            List<Piece> pieces = new ArrayList<>();

            // "Question 3 · n° 5 du sujet · Cardiologie", the outcome on the right
            StringBuilder label = new StringBuilder("Question ").append(row.no());
            if (row.sourceNo() != null && row.sourceNo() != row.no())
                label.append(" · n° ").append(row.sourceNo()).append(" du sujet");
            if (row.topic() != null && !row.topic().isBlank())
                label.append(" · ").append(row.topic());
            float pillW = row.outcome() == null ? 0 : pillWidth(look.label());
            List<String> labelLines = wrap(label.toString(), 9, INNER_W - pillW - 10);
            pieces.add(piece(Math.max(16, labelLines.size() * 12 + 4), top -> {
                for (int i = 0; i < labelLines.size(); i++)
                    text(labelLines.get(i), MARGIN + PAD, top - 10 - i * 12, 9, SUBTLE, false);
                if (row.outcome() != null)
                    pill(look, MARGIN + PAD + INNER_W - pillW, top - 11);
            }));

            // the shared case, on a grey band; one piece per line, so a long case can break
            if (row.context() != null && !row.context().isBlank()) {
                List<String> lines = paragraphs(row.context(), 9.5f, INNER_W - 20);
                pieces.add(gap(6));
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    boolean first = i == 0, last = i == lines.size() - 1;
                    float h = 13 + (first ? 6 : 0) + (last ? 6 : 0);
                    pieces.add(piece(h, top -> {
                        fill(MARGIN + PAD, top - h, INNER_W, h, CASE_BG);
                        text(line, MARGIN + PAD + 10, top - (first ? 6 : 0) - 10, 9.5f, MUTED, false);
                    }));
                }
            }

            // the question itself
            List<String> stem = paragraphs(row.stem(), 11.5f, INNER_W);
            pieces.add(gap(6));
            for (String line : stem)
                pieces.add(piece(15, top -> text(line, MARGIN + PAD, top - 11.5f, 11.5f, cancelled ? MUTED : INK, true)));
            pieces.add(gap(6));

            // the options
            String given = row.given() == null ? "" : row.given(), correct = row.correct() == null ? "" : row.correct();
            for (int i = 0; i < row.options().size(); i++) {
                String l = String.valueOf((char) ('A' + i));
                boolean ticked = given.contains(l), right = correct.contains(l);
                pieces.add(option(l, row.options().get(i), ticked, right));
                pieces.add(gap(4));
            }
            pieces.remove(pieces.size() - 1);

            place(pieces, look.color());
        }

        Piece option(String letter, String text, boolean ticked, boolean right) throws IOException {
            String tag = right && ticked ? "Bonne réponse · votre choix" : right ? "Bonne réponse" : ticked ? "Votre choix" : null;
            Color tone = right ? OK : CRIT;
            float tagW = tag == null ? 0 : 12 + width(tag, 8.5f, false);
            float textX = MARGIN + PAD + 44, textW = INNER_W - 44 - 10 - (tag == null ? 0 : tagW + 10);
            List<String> lines = paragraphs(text, 10.5f, textW);
            float h = Math.max(28, lines.size() * 14 + 14);
            return piece(h, top -> {
                float x = MARGIN + PAD;
                Color bg = right ? tint(OK, 0.08f) : ticked ? tint(CRIT, 0.07f) : null;
                Color edge = right ? tint(OK, 0.55f) : ticked ? tint(CRIT, 0.55f) : BORDER;
                roundRect(x, top - h, INNER_W, h, 4, bg, edge, right || ticked ? 0.9f : 0.6f);
                checkbox(x + 10, top - 7 - 11, ticked);
                text(letter, x + 29, top - 7 - 10, 9, SUBTLE, true);
                for (int i = 0; i < lines.size(); i++)
                    text(lines.get(i), textX, top - 7 - 10 - i * 14, 10.5f, INK, false);
                if (tag != null) {
                    float tx = x + INNER_W - 10 - tagW;
                    if (right)
                        check(tx, top - 7 - 8.5f, 8, tone);
                    else
                        cross(tx + 0.5f, top - 7 - 8.5f, 7, tone);
                    text(tag, tx + 12, top - 7 - 9.5f, 8.5f, tone, false);
                }
            });
        }

        // the card's pieces on the page, the whole card on the next page when it fits there, else
        // broken between pieces; the border is drawn around each page's part
        void place(List<Piece> pieces, Color edge) throws IOException {
            float total = 2 * PAD;
            for (Piece p : pieces)
                total += p.height();
            // a card that can't fit here goes to the next page, whole if it fits there
            if (total > y - BOTTOM && (total <= TOP - BOTTOM || y - BOTTOM < 120))
                newPage();
            float cardTop = y;
            float at = y - PAD;
            for (Piece p : pieces) {
                if (at - p.height() < BOTTOM + PAD && at < cardTop - PAD) {
                    roundRect(MARGIN, at - PAD, CONTENT_W, cardTop - at + PAD, 6, null, edge, 1);
                    newPage();
                    cardTop = y;
                    at = y - PAD;
                }
                p.draw().at(at);
                at -= p.height();
            }
            roundRect(MARGIN, at - PAD, CONTENT_W, cardTop - at + PAD, 6, null, edge, 1);
            y = at - PAD - GAP;
        }

        // ---- the footer of every page ----

        void footers(String left) throws IOException {
            if (c != null)
                c.close();
            c = null;
            int n = doc.getNumberOfPages();
            List<String> clipped = wrap(left, 8, CONTENT_W - 80);
            String leftLine = clipped.get(0) + (clipped.size() > 1 ? "…" : "");
            for (int i = 0; i < n; i++) {
                try (PDPageContentStream f = new PDPageContentStream(doc, doc.getPage(i), AppendMode.APPEND, true, true)) {
                    c = f;
                    c.setStrokingColor(BORDER);
                    c.setLineWidth(0.6f);
                    c.moveTo(MARGIN, 36);
                    c.lineTo(PAGE_W - MARGIN, 36);
                    c.stroke();
                    text(leftLine, MARGIN, 24, 8, SUBTLE, false);
                    String page = "Page " + (i + 1) + " / " + n;
                    text(page, PAGE_W - MARGIN - width(page, 8, false), 24, 8, SUBTLE, false);
                    c = null;
                }
            }
        }

        // ---- drawing ----

        Piece piece(float h, Draw draw) {
            return new Piece(h, draw);
        }

        Piece gap(float h) {
            return new Piece(h, top -> {});
        }

        // a bold look without a bold file: the glyphs filled and stroked in their own colour
        void text(String s, float x, float baseline, float size, Color color, boolean bold) throws IOException {
            if (s.isEmpty())
                return;
            c.beginText();
            c.setFont(font, size);
            c.setNonStrokingColor(color);
            if (bold) {
                c.setStrokingColor(color);
                c.setLineWidth(size / 30);
                c.setRenderingMode(RenderingMode.FILL_STROKE);
            }
            c.newLineAtOffset(x, baseline);
            c.showText(s);
            if (bold)
                c.setRenderingMode(RenderingMode.FILL);
            c.endText();
        }

        float pillWidth(String label) throws IOException {
            return width(label, 8.5f, true) + 16;
        }

        // a rounded label on a light tint of its colour; baseline: the text's
        float pill(Look look, float x, float baseline) throws IOException {
            float w = pillWidth(look.label());
            roundRect(x, baseline - 4.5f, w, 15, 7.5f, tint(look.color(), 0.12f), null, 0);
            text(look.label(), x + 8, baseline, 8.5f, look.color(), true);
            return w;
        }

        void checkbox(float x, float y, boolean ticked) throws IOException {
            float s = 11;
            roundRect(x, y, s, s, 2, ticked ? new Color(0x5d6773) : WHITE, new Color(0x8a939d), 0.8f);
            if (ticked) {
                c.setStrokingColor(WHITE);
                c.setLineWidth(1.5f);
                c.moveTo(x + 2.6f, y + 5.6f);
                c.lineTo(x + 4.7f, y + 3.3f);
                c.lineTo(x + 8.6f, y + 8);
                c.stroke();
            }
        }

        void check(float x, float y, float s, Color color) throws IOException {
            c.setStrokingColor(color);
            c.setLineWidth(1.2f);
            c.moveTo(x, y + s * 0.5f);
            c.lineTo(x + s * 0.35f, y + s * 0.15f);
            c.lineTo(x + s, y + s * 0.85f);
            c.stroke();
        }

        void cross(float x, float y, float s, Color color) throws IOException {
            c.setStrokingColor(color);
            c.setLineWidth(1.2f);
            c.moveTo(x, y);
            c.lineTo(x + s, y + s);
            c.moveTo(x, y + s);
            c.lineTo(x + s, y);
            c.stroke();
        }

        void fill(float x, float y, float w, float h, Color color) throws IOException {
            c.setNonStrokingColor(color);
            c.addRect(x, y, w, h);
            c.fill();
        }

        // a rectangle with rounded corners (Bézier quarter circles), filled and / or stroked
        void roundRect(float x, float y, float w, float h, float r, Color fill, Color stroke, float lineWidth) throws IOException {
            r = Math.min(r, Math.min(w, h) / 2);
            float k = 0.5523f * r;
            c.moveTo(x + r, y);
            c.lineTo(x + w - r, y);
            c.curveTo(x + w - r + k, y, x + w, y + r - k, x + w, y + r);
            c.lineTo(x + w, y + h - r);
            c.curveTo(x + w, y + h - r + k, x + w - r + k, y + h, x + w - r, y + h);
            c.lineTo(x + r, y + h);
            c.curveTo(x + r - k, y + h, x, y + h - r + k, x, y + h - r);
            c.lineTo(x, y + r);
            c.curveTo(x, y + r - k, x + r - k, y, x + r, y);
            c.closePath();
            if (fill != null)
                c.setNonStrokingColor(fill);
            if (stroke != null) {
                c.setStrokingColor(stroke);
                c.setLineWidth(lineWidth);
            }
            if (fill != null && stroke != null)
                c.fillAndStroke();
            else if (fill != null)
                c.fill();
            else
                c.stroke();
        }

        // ---- text ----

        float width(String s, float size, boolean bold) throws IOException {
            return font.getStringWidth(s) / 1000 * size + (bold ? s.length() * size / 60 : 0);
        }

        // each line of the text wrapped (the screen keeps the line breaks: whitespace-pre-line)
        List<String> paragraphs(String text, float size, float max) throws IOException {
            List<String> out = new ArrayList<>();
            for (String p : (text == null ? "" : text).split("\\R", -1))
                out.addAll(wrap(p, size, max));
            while (out.size() > 1 && out.get(out.size() - 1).isEmpty())
                out.remove(out.size() - 1);
            return out;
        }

        // on word boundaries; a word wider than the line is cut
        List<String> wrap(String text, float size, float max) throws IOException {
            List<String> lines = new ArrayList<>();
            StringBuilder line = new StringBuilder();
            for (String word : printable(text).trim().split(" +")) {
                String candidate = line.isEmpty() ? word : line + " " + word;
                if (width(candidate, size, true) <= max) {
                    line = new StringBuilder(candidate);
                    continue;
                }
                if (!line.isEmpty())
                    lines.add(line.toString());
                line = new StringBuilder();
                for (int cp : word.codePoints().toArray()) {
                    String next = line + new String(Character.toChars(cp));
                    if (!line.isEmpty() && width(next, size, true) > max) {
                        lines.add(line.toString());
                        line = new StringBuilder(new String(Character.toChars(cp)));
                    }
                    else
                        line = new StringBuilder(next);
                }
            }
            lines.add(line.toString());
            return lines;
        }

        // NFC (a pasted "é" may come as e + accent), tabs as spaces, no control characters, "?" for a
        // character the font lacks
        String printable(String s) {
            StringBuilder out = new StringBuilder();
            Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFC).codePoints().forEach(cp -> {
                if (cp == '\t' || cp == ' ')
                    out.append(' ');
                else if (Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT)
                    return;
                else {
                    String ch = new String(Character.toChars(cp));
                    try {
                        font.encode(ch);
                        out.append(ch);
                    }
                    catch (IllegalArgumentException | IOException e) {
                        out.append('?');
                    }
                }
            });
            return out.toString();
        }
    }

    // "Rapport - Titre.pdf", without the characters a file name can't hold
    public static String fileName(String prefix, String title, Instant when) {
        String safe = (title == null ? "" : title).replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", " ").replaceAll("\\s+", " ").strip();
        if (safe.length() > 80)
            safe = safe.substring(0, 80).strip();
        String date = when == null ? "" : " - " + DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.of("Africa/Casablanca")).format(when);
        return prefix + (safe.isEmpty() ? "" : " - " + safe) + date + ".pdf";
    }
}
