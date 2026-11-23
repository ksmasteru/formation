package com.docuMind.backend.services;

import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.springframework.stereotype.Component;

import com.docuMind.backend.model.ExamQuestion;

// Which options an answer PDF highlights in yellow (docs/DESIGN.md §4.4, D-40). PDFBox only, no AI.
// Yellow filled shapes (a Word highlight exported to PDF) and Highlight annotations (a PDF reader's)
// are collected per page; each text line gets the share of its characters sitting on them. The
// exam's own questions are then found in the lines, in order: the stem first, then each option by
// its text (labels like "A)" are ignored), so the reader needs no layout rule. An option is
// highlighted when most of its first line is; highlights in a stem are emphasis and are ignored.
@Component
public class AnswerPdfKeyReader {

    // letters: question_no -> sorted letters ("AC"), only for questions with a highlight
    public record Result(Map<Integer, String> letters, List<String> warnings, int highlightedOptions) {}

    record Line(String text, int glyphs, int covered) {
        boolean highlighted() { return glyphs > 0 && covered * 2 > glyphs; }
    }

    private static final int OPTION_WINDOW = 40;   // lines searched after a stem for its options

    public Result read(byte[] pdf, List<ExamQuestion> questions) throws IOException {
        List<Line> lines;
        try (PDDocument doc = PDDocument.load(pdf)) {
            lines = lines(doc);
        }
        Map<Integer, String> letters = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        int highlighted = 0;
        int cursor = 0;
        for (ExamQuestion q : questions) {
            int stem = find(lines, cursor, lines.size(), l -> startsLike(stripNumber(l.text()), q.getStem()));
            if (stem < 0) {
                warnings.add("Question " + q.getQuestionNo() + " : introuvable dans le PDF du corrigé.");
                continue;
            }
            cursor = stem + 1;
            StringBuilder found = new StringBuilder();
            for (int o = 0; o < q.getOptions().size(); o++) {
                String option = q.getOptions().get(o);
                int at = find(lines, cursor, Math.min(lines.size(), cursor + OPTION_WINDOW),
                    l -> startsLike(stripLabel(l.text()), option));
                if (at < 0)
                    continue;
                cursor = at + 1;
                if (lines.get(at).highlighted()) {
                    found.append((char) ('A' + o));
                    highlighted++;
                }
            }
            if (found.isEmpty())
                warnings.add("Question " + q.getQuestionNo() + " : aucune option surlignée, à remplir à la main.");
            else
                letters.put(q.getQuestionNo(), found.toString());
        }
        return new Result(letters, warnings, highlighted);
    }

    // the PDF's text lines, in reading order, each with how many of its characters are on yellow
    static List<Line> lines(PDDocument doc) throws IOException {
        Map<Integer, List<Rectangle2D>> yellow = new LinkedHashMap<>();
        for (int i = 0; i < doc.getNumberOfPages(); i++) {
            PDPage page = doc.getPage(i);
            YellowShapes shapes = new YellowShapes(page);
            shapes.processPage(page);
            for (PDAnnotation a : page.getAnnotations())
                if ("Highlight".equals(a.getSubtype()) && a.getRectangle() != null) {
                    PDRectangle r = a.getRectangle();
                    shapes.rects.add(new Rectangle2D.Float(r.getLowerLeftX(), r.getLowerLeftY(), r.getWidth(), r.getHeight()));
                }
            yellow.put(i + 1, shapes.rects);
        }
        List<Line> lines = new ArrayList<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void writeString(String text, List<TextPosition> glyphs) {
                if (text.isBlank())
                    return;
                float height = getCurrentPage().getMediaBox().getHeight();
                List<Rectangle2D> rects = yellow.getOrDefault(getCurrentPageNo(), List.of());
                int count = 0, covered = 0;
                for (TextPosition g : glyphs) {
                    if (g.getUnicode().isBlank())
                        continue;
                    count++;
                    double x = g.getXDirAdj() + g.getWidthDirAdj() / 2;
                    double y = height - (g.getYDirAdj() - g.getHeightDir() / 2);   // to the bottom-left origin
                    for (Rectangle2D r : rects)
                        if (r.contains(x, y)) {
                            covered++;
                            break;
                        }
                }
                lines.add(new Line(QcmText.norm(text), count, covered));
            }
        };
        stripper.setSortByPosition(true);
        stripper.getText(doc);
        return lines;
    }

    // the line begins like the text (both normalised); a short line must match a short text whole
    static boolean startsLike(String line, String text) {
        String t = QcmText.norm(text);
        if (t.isEmpty() || line.isEmpty())
            return false;
        int n = Math.min(25, t.length());
        if (line.length() >= n)
            return line.startsWith(t.substring(0, n));
        return t.startsWith(line) && line.length() >= Math.min(8, t.length());
    }

    static String stripLabel(String line) {
        return line.replaceFirst("^[a-f]\\s*[.)\\-–:]\\s*", "");
    }

    static String stripNumber(String line) {
        return line.replaceFirst("^(question\\s*)?(n°\\s*)?\\d+\\s*[.)\\-–:]?\\s*", "");
    }

    private static int find(List<Line> lines, int from, int to, Predicate<Line> match) {
        for (int i = from; i < to; i++)
            if (match.test(lines.get(i)))
                return i;
        return -1;
    }

    // the yellow filled shapes of a page, in PDF user space (origin bottom left)
    static class YellowShapes extends PDFGraphicsStreamEngine {
        final List<Rectangle2D> rects = new ArrayList<>();
        private Rectangle2D path;
        private final Point2D.Float current = new Point2D.Float();

        YellowShapes(PDPage page) { super(page); }

        private void add(Point2D p) {
            if (path == null)
                path = new Rectangle2D.Double(p.getX(), p.getY(), 0, 0);
            else
                path.add(p);
        }

        @Override public void appendRectangle(Point2D a, Point2D b, Point2D c, Point2D d) { add(a); add(b); add(c); add(d); }
        @Override public void moveTo(float x, float y) { current.setLocation(x, y); add(current); }
        @Override public void lineTo(float x, float y) { current.setLocation(x, y); add(current); }
        @Override public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) { current.setLocation(x3, y3); add(current); }
        @Override public Point2D getCurrentPoint() { return current; }
        @Override public void closePath() {}
        @Override public void endPath() { path = null; }
        @Override public void strokePath() { path = null; }
        @Override public void fillAndStrokePath(int windingRule) throws IOException { fillPath(windingRule); }
        @Override public void drawImage(PDImage image) {}
        @Override public void clip(int windingRule) {}
        @Override public void shadingFill(COSName shadingName) {}

        @Override
        public void fillPath(int windingRule) throws IOException {
            if (path != null && getGraphicsState().getNonStrokingColor() != null) {
                int rgb = getGraphicsState().getNonStrokingColor().toRGB();
                int r = (rgb >> 16) & 0xff, g = (rgb >> 8) & 0xff, b = rgb & 0xff;
                if (r > 215 && g > 215 && b < 90)
                    rects.add(path);
            }
            path = null;
        }
    }
}
