package com.docuMind.backend.services;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.docuMind.backend.exception.NotFoundException;
import com.docuMind.backend.model.Course;
import com.docuMind.backend.model.CourseForms.CourseView;
import com.docuMind.backend.model.CourseForms.ThemeView;
import com.docuMind.backend.model.FileEntity;
import com.docuMind.backend.model.Theme;
import com.docuMind.backend.model.enums.Branch;
import com.docuMind.backend.model.enums.FileKind;
import com.docuMind.backend.repository.CourseRepository;
import com.docuMind.backend.repository.DocumentRepository;
import com.docuMind.backend.security.CurrentUser;

// The "Cours" tab (docs/DESIGN.md D-61): the trainer uploads a PDF with a title, a branch and a theme;
// every member lists them and downloads them. Never chunked nor embedded (kind LESSON), never shown
// in the app. Tenant from CurrentUser; another formation's course is a 404.
@Service
public class CourseService {

    private final CourseRepository courseRepository;
    private final DocumentRepository documentRepository;
    private final DocumentService documentService;
    private final ThemeService themeService;
    private final NotificationService notificationService;
    private final CurrentUser currentUser;

    public CourseService(CourseRepository courseRepository, DocumentRepository documentRepository,
                         DocumentService documentService, ThemeService themeService,
                         NotificationService notificationService, CurrentUser currentUser) {
        this.courseRepository = courseRepository;
        this.documentRepository = documentRepository;
        this.documentService = documentService;
        this.themeService = themeService;
        this.notificationService = notificationService;
        this.currentUser = currentUser;
    }

    // newest first
    @Transactional(readOnly = true)
    public List<CourseView> list() {
        List<Course> courses = courseRepository.findByTenantIdOrderByCreatedAtDesc(currentUser.tenantId());
        Map<String, ThemeView> themes = themeService.views(courses.stream().map(Course::getThemeId).collect(Collectors.toSet()))
            .stream().collect(Collectors.toMap(ThemeView::id, Function.identity()));
        Map<String, FileEntity> files = documentRepository.findAllById(courses.stream().map(Course::getFileId).toList())
            .stream().collect(Collectors.toMap(FileEntity::getId, Function.identity()));
        return courses.stream().map(c -> view(c, themes.get(c.getThemeId()), files.get(c.getFileId()))).toList();
    }

    // a PDF under that branch's theme (an existing one whatever the case, or a new one); the students are told
    @Transactional
    public CourseView upload(String title, Branch branch, String themeName, MultipartFile file) throws IOException {
        if (title == null || title.isBlank())
            throw new IllegalArgumentException("Le titre du cours est obligatoire.");
        if (title.strip().length() > 200)
            throw new IllegalArgumentException("Le titre fait au plus 200 caractères.");
        if (file == null || file.isEmpty())
            throw new IllegalArgumentException("Le fichier est vide.");
        byte[] bytes = file.getBytes();
        if (bytes.length < 5 || bytes[0] != '%' || bytes[1] != 'P' || bytes[2] != 'D' || bytes[3] != 'F')
            throw new IllegalArgumentException("Le cours doit être un PDF (un fichier Word s'exporte en PDF).");
        Theme theme = themeService.findOrCreate(branch, themeName);
        String name = file.getOriginalFilename() == null || file.getOriginalFilename().isBlank()
            ? title.strip() + ".pdf" : file.getOriginalFilename().strip();
        FileEntity stored = documentService.storeFile(bytes, name, MediaType.APPLICATION_PDF_VALUE, FileKind.LESSON);
        Course course = courseRepository.save(new Course(currentUser.tenantId(), title.strip(), theme.getId(), stored.getId(),
            currentUser.userId()));
        notificationService.courseAdded(course, theme);
        return view(course, ThemeView.of(theme), stored);
    }

    // its PDF, for any member of the formation (downloaded, never shown in the app)
    @Transactional(readOnly = true)
    public DocumentService.StoredFile file(String id) {
        return documentService.readForExam(course(id).getFileId());
    }

    // the course and its PDF
    @Transactional
    public void delete(String id) {
        Course course = course(id);
        courseRepository.delete(course);
        courseRepository.flush();
        documentService.deleteExamFile(course.getFileId());
    }

    private Course course(String id) {
        return courseRepository.findByIdAndTenantId(id, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce cours n'existe pas."));
    }

    private static CourseView view(Course c, ThemeView theme, FileEntity file) {
        return new CourseView(c.getId(), c.getTitle(), theme, file == null ? null : file.getName(),
            file == null ? 0 : file.getSize(), c.getCreatedAt());
    }
}
