package com.docuMind.backend.support;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup;

// Invented PDFs for the tests (never a real trainer file): text lines, some of them highlighted in
// yellow the way a Word highlight exports (a filled shape under the text), or with a reader's
// Highlight annotation.
public final class TestPdfs {

    private TestPdfs() {}

    public static List<String> fixture(String name) throws IOException {
        try (InputStream in = TestPdfs.class.getResourceAsStream("/qcm/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        }
    }

    public static String text(String name) throws IOException {
        try (InputStream in = TestPdfs.class.getResourceAsStream("/qcm/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    public static byte[] pdf(List<String> lines) throws IOException {
        return pdf(lines, Set.of(), Set.of());
    }

    // filled: indexes of the lines drawn on a yellow shape; annotated: under a Highlight annotation
    public static byte[] pdf(List<String> lines, Set<Integer> filled, Set<Integer> annotated) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = null;
            PDPageContentStream content = null;
            float y = 0;
            float size = 11;
            for (int i = 0; i < lines.size(); i++) {
                if (page == null || y < 60) {
                    if (content != null)
                        content.close();
                    page = new PDPage(PDRectangle.A4);
                    doc.addPage(page);
                    content = new PDPageContentStream(doc, page);
                    y = 790;
                }
                String line = lines.get(i);
                float width = PDType1Font.HELVETICA.getStringWidth(line) / 1000 * size;
                if (filled.contains(i)) {
                    content.setNonStrokingColor(1f, 1f, 0f);
                    content.addRect(48, y - 3, width + 4, size + 3);
                    content.fill();
                }
                if (annotated.contains(i)) {
                    PDAnnotationTextMarkup mark = new PDAnnotationTextMarkup(PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT);
                    mark.setRectangle(new PDRectangle(48, y - 3, width + 4, size + 3));
                    page.getAnnotations().add(mark);
                }
                if (!line.isBlank()) {
                    content.setNonStrokingColor(0f, 0f, 0f);
                    content.beginText();
                    content.setFont(PDType1Font.HELVETICA, size);
                    content.newLineAtOffset(50, y);
                    content.showText(line);
                    content.endText();
                }
                y -= 16;
            }
            if (content != null)
                content.close();
            doc.save(out);
            return out.toByteArray();
        }
    }

    // a PDF with pages but no text, like a scan
    public static byte[] blank(int pages) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int i = 0; i < pages; i++)
                doc.addPage(new PDPage(PDRectangle.A4));
            doc.save(out);
            return out.toByteArray();
        }
    }
}
