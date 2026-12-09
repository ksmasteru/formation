package com.docuMind.backend.services;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.docuMind.backend.exception.ConflictException;
import com.docuMind.backend.exception.FileNotFoundException;
import com.docuMind.backend.exception.FileNotSupportedException;
import com.docuMind.backend.model.FileContent;
import com.docuMind.backend.model.FileEntity;
import com.docuMind.backend.model.enums.FileKind;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.repository.ChunkRepository;
import com.docuMind.backend.repository.DocumentRepository;
import com.docuMind.backend.repository.FileContentRepository;
import com.docuMind.backend.security.CurrentUser;

// The formation's files (docs/DESIGN.md §5.2): stored with their kind, in the caller's tenant.
// Only COURSE files are listed and ingested (chunked + embedded) for the Q&A; QCM and CORRECTION
// files are stored only, and reached through their exam. Every read is scoped by
// CurrentUser.tenantId(): another formation's file is a 404, like a missing one.
@Service
public class DocumentService {

    // MIME subtypes: application/pdf, text/plain, text/markdown
    static final List<String> ALLOWED_SUBTYPES = List.of("pdf", "plain", "markdown");

    private final DocumentRepository documentRepository;
    private final FileContentRepository fileContentRepository;
    private final ChunkRepository chunkRepository;
    private final IngestionService ingestionService;
    private final CurrentUser currentUser;

    public DocumentService(DocumentRepository documentRepository, FileContentRepository fileContentRepository,
                           ChunkRepository chunkRepository, IngestionService ingestionService, CurrentUser currentUser) {
        this.documentRepository = documentRepository;
        this.fileContentRepository = fileContentRepository;
        this.chunkRepository = chunkRepository;
        this.ingestionService = ingestionService;
        this.currentUser = currentUser;
    }

    // the formation's course documents, newest first; query (optional) filters on the name
    @Transactional(readOnly = true)
    public List<FileEntity> listCourseDocuments(String query) {
        String tenantId = currentUser.tenantId();
        return query == null || query.isBlank()
            ? documentRepository.findByTenantIdAndKindOrderByCreatedAtDesc(tenantId, FileKind.COURSE)
            : documentRepository.findByTenantIdAndKindAndNameContainingIgnoreCaseOrderByCreatedAtDesc(tenantId, FileKind.COURSE, query.strip());
    }

    // A file of the caller's formation. A student gets only course documents here: an exam's test
    // and answer PDFs go through the exam endpoints, which apply rules 1 and 9 (published test;
    // answer PDF once their submission is graded).
    @Transactional(readOnly = true)
    public FileEntity getFile(String id) {
        FileEntity file = documentRepository.findByIdAndTenantId(id, currentUser.tenantId())
            .orElseThrow(() -> new FileNotFoundException("Ce document n'existe pas."));
        if (file.getKind() != FileKind.COURSE && currentUser.role() == UserRole.STUDENT)
            throw new FileNotFoundException("Ce document n'existe pas.");
        return file;
    }

    // the bytes of a file already found with getFile
    @Transactional(readOnly = true)
    public byte[] getData(FileEntity file) {
        return fileContentRepository.findById(file.getId()).map(FileContent::getData)
            .orElseThrow(() -> new FileNotFoundException("Ce document n'existe pas."));
    }

    // a file and its bytes, for the exam endpoints, which check the access rules themselves
    // (rules 1 and 9); still scoped by tenant
    public record StoredFile(FileEntity file, byte[] data) {}

    @Transactional(readOnly = true)
    public StoredFile readForExam(String fileId) {
        FileEntity file = documentRepository.findByIdAndTenantId(fileId, currentUser.tenantId())
            .orElseThrow(() -> new FileNotFoundException("Ce document n'existe pas."));
        return new StoredFile(file, getData(file));
    }

    // file names for a set of ids (the Q&A's sources; the ids come from tenant-scoped chunks)
    public Map<String, String> getFileNames(Collection<String> ids) {
        return documentRepository.findAllById(ids).stream()
            .collect(Collectors.toMap(FileEntity::getId, FileEntity::getName));
    }

    // a new file of the caller's formation; a COURSE file is then ingested in the background
    @Transactional
    public FileEntity store(MultipartFile file, String title, FileKind kind) throws IOException {
        String subtype = file.getContentType() == null ? "" : MediaType.parseMediaType(file.getContentType()).getSubtype();
        if (!ALLOWED_SUBTYPES.contains(subtype))
            throw new FileNotSupportedException("Type de fichier non pris en charge : PDF, texte ou markdown.");
        // read now, on the request thread: the upload's temporary file doesn't outlive the request
        byte[] bytes = file.getBytes();
        String name = title != null && !title.isBlank() ? title.strip() : file.getOriginalFilename();
        FileEntity saved = documentRepository.save(new FileEntity(name, file.getContentType(), file.getSize(), kind,
            currentUser.tenantId(), currentUser.userId()));
        fileContentRepository.save(new FileContent(saved.getId(), bytes));
        if (kind == FileKind.COURSE)
            ingestionService.ingest(saved.getId(), saved.getTenantId(), bytes, subtype);
        return saved;
    }

    // A file that is not a Q&A document (an exam's test or answer file, a course of the "Cours" tab),
    // already checked by its service: stored, never chunked nor embedded (only COURSE files are, D-14)
    @Transactional
    public FileEntity storeFile(byte[] bytes, String name, String contentType, FileKind kind) {
        if (kind == FileKind.COURSE)
            throw new IllegalArgumentException("A course document goes through store().");
        FileEntity saved = documentRepository.save(new FileEntity(name, contentType, bytes.length, kind,
            currentUser.tenantId(), currentUser.userId()));
        fileContentRepository.save(new FileContent(saved.getId(), bytes));
        return saved;
    }

    // a file's content type, within the caller's formation (null if not found)
    @Transactional(readOnly = true)
    public String contentType(String fileId) {
        return documentRepository.findByIdAndTenantId(fileId, currentUser.tenantId()).map(FileEntity::getContentType).orElse(null);
    }

    // a course document: the file, its bytes and its chunks. An exam's PDFs are deleted with the exam
    @Transactional
    public void delete(String id) {
        FileEntity file = documentRepository.findByIdAndTenantId(id, currentUser.tenantId())
            .orElseThrow(() -> new FileNotFoundException("Ce document n'existe pas."));
        if (file.getKind() != FileKind.COURSE)
            throw new ConflictException("Ce fichier appartient à un test ou à un cours : il se gère depuis celui-ci.");
        deleteFile(file);
    }

    // any file of the formation, no kind check: ExamService, which owns the exam's PDFs
    @Transactional
    public void deleteExamFile(String id) {
        documentRepository.findByIdAndTenantId(id, currentUser.tenantId()).ifPresent(this::deleteFile);
    }

    private void deleteFile(FileEntity file) {
        chunkRepository.deleteFileChunks(file.getId());
        fileContentRepository.deleteById(file.getId());
        documentRepository.delete(file);
    }
}
