package com.docuMind.backend.rag;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.docuMind.backend.support.TestDocx;
import com.docuMind.backend.support.TestPdfs;

// The Drive files' text (DESIGN D-73), read with the app's own readers: PDF, Word, Google Docs (exported
// as text), text and Markdown; anything else is not read, and a scanned PDF has no text.
class DriveTextsTest {

    @Test
    void theSupportedKinds() {
        assertThat(List.of(DriveSource.GOOGLE_DOC, DriveTexts.PDF, DriveTexts.DOCX, "text/plain", "text/markdown", "text/x-markdown"))
            .allMatch(DriveTexts::supported);
        assertThat(List.of("image/jpeg", "application/vnd.google-apps.spreadsheet", DriveSource.FOLDER, "application/msword"))
            .noneMatch(DriveTexts::supported);
        assertThat(DriveTexts.supported(null)).isFalse();
    }

    @Test
    void pdfWordAndTextAreRead() throws Exception {
        assertThat(DriveTexts.text(DriveTexts.PDF, TestPdfs.pdf(List.of("La frequence respiratoire normale", "12 a 20 cycles"))))
            .contains("La frequence respiratoire normale", "12 a 20 cycles");
        assertThat(DriveTexts.text(DriveTexts.DOCX, TestDocx.create().p("Hydratation de l'adulte").p("1,5 litre par jour").bytes()))
            .contains("Hydratation de l'adulte", "1,5 litre par jour");
        byte[] exported = "\uFEFF  Protocole : lavage des mains\n".getBytes(StandardCharsets.UTF_8);   // a Google Doc, as Drive exports it
        assertThat(DriveTexts.text(DriveSource.GOOGLE_DOC, exported)).isEqualTo("Protocole : lavage des mains");
        assertThat(DriveTexts.text("text/markdown", "# Titre\n\n- point".getBytes(StandardCharsets.UTF_8))).isEqualTo("# Titre\n\n- point");
    }

    @Test
    void aScannedPdfHasNoText() throws Exception {
        assertThat(DriveTexts.text(DriveTexts.PDF, TestPdfs.blank(2))).isEmpty();
    }
}
