package com.docuMind.backend.services;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;

// Writes questions as a PDF in the standard format (DESIGN.md D-48): "Thème :" lines, "1- …", "a) …",
// then the RÉPONSES section on a page of its own. For a test generated from the question bank (D-65)
// and the dev seed's sample: reading the PDF back gives the same questions and key.
public final class QcmPdfWriter {

    private QcmPdfWriter() {}

    // a line that starts a new page
    public static final String NEW_PAGE = "\f";

    // one question: its theme's name (a "Thème :" line when it changes), its case, its text, its options,
    // and its answer ("AC"; null: none, left out of RÉPONSES; cancelled: "annulée")
    public record Item(String theme, String context, String stem, List<String> options, String key, boolean cancelled) {}

    // the lines of the standard format, before wrapping
    public static List<String> lines(String title, String subtitle, List<Item> items) {
        List<String> lines = new ArrayList<>();
        lines.add(title);
        if (subtitle != null)
            lines.add(subtitle);
        String lastTheme = null, lastContext = null;
        for (int i = 0; i < items.size(); i++) {
            Item q = items.get(i);
            lines.add("");
            if (q.theme() != null && !q.theme().equals(lastTheme))
                lines.add("Thème : " + q.theme());
            lastTheme = q.theme();
            if (q.context() != null && !q.context().equals(lastContext))
                lines.add(q.context());
            lastContext = q.context();
            lines.add((i + 1) + "- " + q.stem());
            for (int o = 0; o < q.options().size(); o++)
                lines.add((char) ('a' + o) + ") " + q.options().get(o));
        }
        if (items.stream().anyMatch(q -> q.cancelled() || q.key() != null)) {
            lines.add(NEW_PAGE);
            lines.add("RÉPONSES");
            for (int i = 0; i < items.size(); i++) {
                Item q = items.get(i);
                if (q.cancelled())
                    lines.add((i + 1) + " : annulée");
                else if (q.key() != null && !q.key().isEmpty())
                    lines.add((i + 1) + " : " + String.join(", ", q.key().toLowerCase().split("")));
            }
        }
        return lines;
    }

    private static final PDType1Font FONT = PDType1Font.HELVETICA;
    private static final float SIZE = 11, LEADING = 16, LEFT = 50, WIDTH = PDRectangle.A4.getWidth() - 2 * LEFT;

    // A4 pages, Helvetica 11, long lines wrapped on word boundaries
    public static byte[] pdf(List<String> lines) {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPageContentStream content = null;
            float y = 0;
            for (String line : lines) {
                boolean newPage = NEW_PAGE.equals(line);
                for (String part : newPage ? List.of("") : wrap(printable(line))) {
                    if (content == null || y < 60 || newPage) {
                        newPage = false;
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

    public static List<String> wrap(String line) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : line.split(" ")) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (!current.isEmpty() && width(candidate) > WIDTH) {
                parts.add(current.toString());
                current = new StringBuilder(word);
            }
            else
                current = new StringBuilder(candidate);
        }
        parts.add(current.toString());
        return parts;
    }

    // Helvetica prints Latin text (WinAnsi): a character it can't, from a pasted question ("≤", "→"),
    // becomes "?" rather than failing the whole PDF
    static String printable(String line) {
        StringBuilder out = new StringBuilder();
        line.codePoints().forEach(cp -> {
            String c = new String(Character.toChars(cp));
            if (cp == '\t')
                out.append(' ');
            else if (Character.isISOControl(cp))
                return;
            else
                out.append(width(c) >= 0 ? c : "?");
        });
        return out.toString();
    }

    private static float width(String s) {
        try {
            return FONT.getStringWidth(Objects.requireNonNull(s)) / 1000 * SIZE;
        } catch (IOException | IllegalArgumentException e) {
            return -1;
        }
    }
}
