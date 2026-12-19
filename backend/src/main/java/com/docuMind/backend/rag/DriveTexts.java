package com.docuMind.backend.rag;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import com.docuMind.backend.services.DocxText;

// The text of a Drive file, read with the app's own readers (docs/DESIGN.md D-73), not Tika: Tika 3 needs
// PDFBox 3 and the app's PDF code is written for PDFBox 2. PDF with PDFBox, Word (.docx) with DocxText,
// Google Docs exported as plain text, and plain text or Markdown as they are.
public final class DriveTexts {

    static final String PDF = "application/pdf";
    static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private DriveTexts() {}

    // whether this kind of file is read at all
    public static boolean supported(String mimeType) {
        return mimeType != null && (DriveSource.GOOGLE_DOC.equals(mimeType) || PDF.equals(mimeType) || DOCX.equals(mimeType)
            || mimeType.equals("text/plain") || mimeType.equals("text/markdown") || mimeType.equals("text/x-markdown"));
    }

    // the file's text, trimmed ("" when it has none: a scanned PDF)
    public static String text(String mimeType, byte[] bytes) throws IOException {
        if (PDF.equals(mimeType)) {
            try (PDDocument doc = PDDocument.load(bytes)) {
                return new PDFTextStripper().getText(doc).strip();
            }
        }
        if (DOCX.equals(mimeType))
            return DocxText.text(bytes).strip();
        String text = new String(bytes, StandardCharsets.UTF_8);
        return (text.startsWith("\uFEFF") ? text.substring(1) : text).strip();
    }
}
