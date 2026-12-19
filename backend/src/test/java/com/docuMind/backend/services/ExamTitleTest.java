package com.docuMind.backend.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

// A test uploaded without a title is named after its file until "Publier le test" asks for the real one (D-72)
class ExamTitleTest {

    @Test
    void theFilesNameStandsInWithoutItsFolderOrExtension() {
        assertThat(ExamService.provisionalTitle("Concours blanc n°3.pdf")).isEqualTo("Concours blanc n°3");
        assertThat(ExamService.provisionalTitle("C:\\Users\\moi\\qcm_cardio__2026.docx")).isEqualTo("qcm cardio 2026");
        assertThat(ExamService.provisionalTitle("/sdcard/Download/DOC-20261219-WA0003.pdf")).isEqualTo("DOC-20261219-WA0003");
        assertThat(ExamService.provisionalTitle("série.2.pdf")).isEqualTo("série.2");
        assertThat(ExamService.provisionalTitle(".pdf")).isEqualTo(".pdf");
    }

    @Test
    void nothingLeftGivesADefaultAndALongNameIsCut() {
        assertThat(ExamService.provisionalTitle(null)).isEqualTo("Nouveau test");
        assertThat(ExamService.provisionalTitle("   .pdf")).isEqualTo("Nouveau test");
        assertThat(ExamService.provisionalTitle("a".repeat(250) + ".pdf")).hasSize(ExamService.TITLE_MAX);
    }

    @Test
    void aTestFromPhotosIsNamedAfterWhenItWasCreatedInMoroccanTime() {
        assertThat(ExamService.photosTitle(java.time.Instant.parse("2026-12-19T20:10:00Z"))).isEqualTo("Photos du 19/12/2026 21:10");
    }

    @Test
    void aTypedTitleIsRequiredAndCapped() {
        assertThat(ExamService.checkedTitle("  Concours blanc n°3 ")).isEqualTo("Concours blanc n°3");
        assertThatThrownBy(() -> ExamService.checkedTitle("   ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExamService.checkedTitle(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExamService.checkedTitle("a".repeat(201))).isInstanceOf(IllegalArgumentException.class);
    }
}
