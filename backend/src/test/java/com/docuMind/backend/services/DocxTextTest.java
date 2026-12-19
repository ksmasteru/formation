package com.docuMind.backend.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.io.IOException;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;

import com.docuMind.backend.repository.AnswerKeyRepository;
import com.docuMind.backend.repository.ExamQuestionRepository;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.FileContentRepository;
import com.docuMind.backend.services.QcmFormat.KeyDraft;
import com.docuMind.backend.support.TestDocx;
import com.docuMind.backend.support.TestPdfs;

// A Word file read as Word shows it (DESIGN D-53): automatic numbering written out, soft line
// breaks, tracked deletions left out, table rows as lines; never a DTD. Then the standard format
// read from it, with no model call.
class DocxTextTest {

    static TestDocx exam() {
        return TestDocx.create()
            .p("Concours blanc - Soins infirmiers")
            .p("Thème : Hydratation")
            .numbered(0, "Parmi les signes suivants, lesquels évoquent une déshydratation ?")
            .numbered(1, "Soif intense")
            .numbered(1, "Pli cutané persistant")
            .numbered(1, "Polyurie claire")
            .numbered(0, "La fréquence respiratoire normale de l'adulte est de :")
            .numbered(1, "6 à 8 par minute")
            .numbered(1, "12 à 20 par minute");
    }

    @Test
    void wordsNumberingBreaksAndTablesComeOutAsWordShowsThem() throws IOException {
        byte[] docx = exam()
            .lines("3- Une question tapée à la main", "a) oui", "b) non")
            .withDeleted("Texte gardé", " et texte supprimé")
            .table(new String[] { "1", "a, b" }, new String[] { "2", "b" })
            .bytes();

        assertThat(DocxText.isDocx(docx)).isTrue();
        assertThat(DocxText.text(docx).lines().toList()).containsExactly(
            "Concours blanc - Soins infirmiers",
            "Thème : Hydratation",
            "1- Parmi les signes suivants, lesquels évoquent une déshydratation ?",
            "a) Soif intense",
            "b) Pli cutané persistant",
            "c) Polyurie claire",
            "2- La fréquence respiratoire normale de l'adulte est de :",
            "a) 6 à 8 par minute",          // the options start again under each question
            "b) 12 à 20 par minute",
            "3- Une question tapée à la main",
            "a) oui",
            "b) non",
            "Texte gardé",
            "1\ta, b",
            "2\tb");
    }

    @Test
    void onlyAWordFileIsOne() throws Exception {
        assertThat(DocxText.isDocx(TestPdfs.pdf(List.of("1- Q ?")))).isFalse();
        assertThat(DocxText.isDocx("PK\u0003\u0004 not really a zip".getBytes())).isFalse();
        assertThat(DocxText.isDocx(null)).isFalse();
    }

    @Test
    void aDoctypeIsNeverRead() throws IOException {
        byte[] hostile = TestDocx.withDocumentXml("<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
            + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>"
            + "<w:p><w:r><w:t>&x;</w:t></w:r></w:p></w:body></w:document>");
        assertThat(DocxText.isDocx(hostile)).isTrue();
        assertThatThrownBy(() -> DocxText.text(hostile)).isInstanceOf(IOException.class);
    }

    @Test
    void aWordFileInTheStandardFormatIsReadWithItsKeyAndNoModel() throws IOException {
        // the RÉPONSES section as a Word table: each row reads "1<TAB>a, b"
        byte[] docx = exam().p("RÉPONSES").table(new String[] { "1", "a, b" }, new String[] { "2", "b" }).bytes();
        ChatModel chat = mock(ChatModel.class);
        QcmExtractionService reader = new QcmExtractionService(mock(ExamRepository.class), mock(ExamQuestionRepository.class),
            mock(AnswerKeyRepository.class), mock(FileContentRepository.class), new AnswerPdfKeyReader(), chat,
            new com.fasterxml.jackson.databind.ObjectMapper(), null, null, null, null, null, null);

        QcmExtractionService.Outcome outcome = reader.extract(docx, List.of());

        assertThat(outcome.error()).isNull();
        assertThat(outcome.reader()).isEqualTo(QcmExtractionService.Reader.FORMAT);
        assertThat(outcome.questions()).hasSize(2);
        assertThat(outcome.questions().get(0).options()).containsExactly("Soif intense", "Pli cutané persistant", "Polyurie claire");
        assertThat(outcome.questions().get(1).topic()).isEqualTo("Hydratation");
        assertThat(outcome.key()).containsExactly(new KeyDraft(1, "AB", false), new KeyDraft(2, "B", false));
        assertThat(outcome.warnings()).isEmpty();
        verifyNoInteractions(chat);

        assertThat(reader.extract(TestDocx.create().p("   ").bytes(), List.of()).error()).isEqualTo(QcmExtractionService.EMPTY_WORD);
    }
}
