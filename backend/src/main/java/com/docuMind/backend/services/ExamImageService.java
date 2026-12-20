package com.docuMind.backend.services;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.docuMind.backend.config.GoogleAiConfig;
import com.docuMind.backend.exception.ConflictException;
import com.docuMind.backend.exception.NotFoundException;
import com.docuMind.backend.model.Exam;
import com.docuMind.backend.model.ExamForms.ExamDetail;
import com.docuMind.backend.model.ExamImage;
import com.docuMind.backend.model.Theme;
import com.docuMind.backend.model.enums.Branch;
import com.docuMind.backend.model.enums.ExamStatus;
import com.docuMind.backend.model.enums.FileKind;
import com.docuMind.backend.repository.ExamImageRepository;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.security.CurrentUser;

// A test from photos of its pages (docs/DESIGN.md D-70). The trainer creates it (COLLECTING), sends the
// photos one at a time, in page order, removes a bad one, and presses "Terminer": the questions are then
// read from all the photos at once and the AI proposes the answers (QcmExtractionService), and the exam
// goes on as any other (EXTRACTING -> DRAFT, checked on the review screen, then published).
@Service
public class ExamImageService {

    // photos per test: one reading sends them all to the model
    static final int MAX_IMAGES = 20;

    private final ExamRepository examRepository;
    private final ExamImageRepository imageRepository;
    private final ExamService examService;
    private final DocumentService documentService;
    private final ThemeService themeService;
    private final CurrentUser currentUser;
    // "Vérifier avec Google" needs a real Gemini key (D-73)
    private final String geminiKey;

    public ExamImageService(ExamRepository examRepository, ExamImageRepository imageRepository, ExamService examService,
                            DocumentService documentService, ThemeService themeService, CurrentUser currentUser,
                            @Value("${spring.ai.google.genai.api-key:}") String geminiKey) {
        this.geminiKey = geminiKey;
        this.examRepository = examRepository;
        this.imageRepository = imageRepository;
        this.examService = examService;
        this.documentService = documentService;
        this.themeService = themeService;
        this.currentUser = currentUser;
    }

    // a new test waiting for its photos; branch and theme as for a file (D-65). No title: the time it was
    // created stands in until "Publier le test" asks for the real one (D-72)
    @Transactional
    public ExamDetail create(String title, Branch branch, String themeName) {
        String name = title == null || title.isBlank() ? ExamService.photosTitle(Instant.now()) : ExamService.checkedTitle(title);
        if (themeName != null && !themeName.isBlank() && branch == null)
            throw new IllegalArgumentException("Choisissez la branche du thème : Commun ou Spécialité.");
        Exam exam = new Exam(currentUser.tenantId(), name, null, ExamStatus.COLLECTING, currentUser.userId());
        exam.setBranch(branch);
        if (themeName != null && !themeName.isBlank()) {
            Theme theme = themeService.findOrCreate(branch, themeName);
            exam.setDefaultThemeId(theme.getId());
            exam.setThemeIds(List.of(theme.getId()));
        }
        return examService.detail(examRepository.save(exam), true);
    }

    // one more photo, after the others (the next page)
    @Transactional
    public ExamDetail add(String examId, MultipartFile photo) throws IOException {
        Exam exam = collecting(examId);
        if (photo == null || photo.isEmpty())
            throw new IllegalArgumentException("La photo est vide.");
        byte[] bytes = photo.getBytes();
        String type = ImageFiles.typeOf(bytes);
        if (type == null)
            throw new IllegalArgumentException(ImageFiles.isHeic(bytes)
                ? "Photo HEIC (iPhone) non prise en charge : choisissez « JPEG » dans Réglages › Appareil photo › Formats, ou envoyez une capture d'écran."
                : "La photo doit être une image JPEG, PNG ou WebP.");
        int count = imageRepository.countByExamId(examId);
        if (count >= MAX_IMAGES)
            throw new ConflictException("Au plus " + MAX_IMAGES + " photos par test : terminez celui-ci et faites la suite dans un autre test.");
        String name = "page-" + (count + 1) + ImageFiles.extension(type);
        String fileId = documentService.storeFile(bytes, name, type, FileKind.QCM).getId();
        imageRepository.save(new ExamImage(examId, count + 1, fileId));
        return examService.detail(exam, true);
    }

    // a photo taken out; the next ones move up a page
    @Transactional
    public ExamDetail remove(String examId, int pageNo) {
        Exam exam = collecting(examId);
        List<ExamImage> images = imageRepository.findByExamIdOrderByPageNo(examId);
        ExamImage gone = images.stream().filter(i -> i.getPageNo() == pageNo).findFirst()
            .orElseThrow(() -> new NotFoundException("Cette photo n'existe pas."));
        List<ExamImage> kept = new ArrayList<>();
        int no = 1;
        for (ExamImage i : images)
            if (i != gone)
                kept.add(new ExamImage(examId, no++, i.getFileId()));
        imageRepository.deleteAllOfExam(examId);
        imageRepository.saveAll(kept);
        documentService.deleteExamFile(gone.getFileId());
        return examService.detail(exam, true);
    }

    // "Terminer": the questions are read from every photo, then the answers proposed
    @Transactional
    public ExamDetail finish(String examId) {
        Exam exam = collecting(examId);
        if (imageRepository.countByExamId(examId) == 0)
            throw new IllegalArgumentException("Ajoutez au moins une photo du sujet.");
        examService.startExtraction(exam);
        return examService.detail(examRepository.save(exam), true);
    }

    // "Vérifier avec Google" (D-73): the same as "Terminer", the photos read and the answers proposed by
    // Gemini, from the Google Drive documents
    @Transactional
    public ExamDetail finishWithGoogle(String examId) {
        return finishWithGemini(examId, QcmExtractionService.Engine.GOOGLE);
    }

    // "Vérifier avec Gemini Neon" (D-75): the same, read and answered by gemini-4-neon
    @Transactional
    public ExamDetail finishWithNeon(String examId) {
        return finishWithGemini(examId, QcmExtractionService.Engine.NEON);
    }

    private ExamDetail finishWithGemini(String examId, QcmExtractionService.Engine engine) {
        if (!GoogleAiConfig.keySet(geminiKey))
            throw new ConflictException("Gemini n'est pas configuré sur le serveur (GEMINI_API_KEY) : utilisez « Terminer et lire le sujet ».");
        Exam exam = collecting(examId);
        if (imageRepository.countByExamId(examId) == 0)
            throw new IllegalArgumentException("Ajoutez au moins une photo du sujet.");
        examService.startExtraction(exam, engine);
        return examService.detail(examRepository.save(exam), true);
    }

    // one photo, to show it next to the cards (staff only, like the test file)
    @Transactional(readOnly = true)
    public DocumentService.StoredFile image(String examId, int pageNo) {
        Exam exam = examService.staffExam(examId);
        ExamImage image = imageRepository.findById(new ExamImage.Key(exam.getId(), pageNo))
            .orElseThrow(() -> new NotFoundException("Cette photo n'existe pas."));
        return documentService.readForExam(image.getFileId());
    }

    // photos are added and removed only before "Terminer"
    private Exam collecting(String examId) {
        Exam exam = examRepository.lockForWrite(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        if (exam.getStatus() != ExamStatus.COLLECTING)
            throw new ConflictException(exam.getQcmFileId() == null
                ? "L'envoi des photos est terminé : relisez-les depuis la page du test, ou créez un nouveau test."
                : "Ce test vient d'un fichier, pas de photos.");
        return exam;
    }
}
