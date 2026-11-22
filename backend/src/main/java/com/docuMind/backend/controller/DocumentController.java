package com.docuMind.backend.controller;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.docuMind.backend.model.FileEntity;
import com.docuMind.backend.model.FileResponse;
import com.docuMind.backend.model.FileResponse.FileInfo;
import com.docuMind.backend.model.enums.FileKind;
import com.docuMind.backend.services.DocumentService;

// The formation's course documents. Every member reads them; OWNER and ASSISTANT upload and delete
// (docs/DESIGN.md §2). Another formation's file answers 404 (DocumentService).
@RestController
@RequestMapping("/api/v1/files")
public class DocumentController {

    private final DocumentService documentService;

    public DocumentController(DocumentService documentService)
    {
        this.documentService = documentService;
    }

    // GET /api/v1/files?q=…: the course documents, newest first, filtered on the name when q is set
    @GetMapping
    public FileResponse list(@RequestParam(value = "q", required = false) String query)
    {
        List<FileInfo> files = documentService.listCourseDocuments(query).stream().map(FileInfo::of).toList();
        return new FileResponse(files, files.size());
    }

    // GET /api/v1/files/id/{id}: the file, as a download
    @GetMapping("/id/{id}")
    public ResponseEntity<ByteArrayResource> getFile(@PathVariable String id)
    {
        return fileBody(id, ContentDisposition.attachment());
    }

    // GET /api/v1/files/preview/id/{id}: the file, shown in the browser
    @GetMapping("/preview/id/{id}")
    public ResponseEntity<ByteArrayResource> previewFile(@PathVariable String id)
    {
        return fileBody(id, ContentDisposition.inline());
    }

    // POST /api/v1/files/upload (multipart: file, title?): a course document; it becomes searchable
    // by the Q&A once ingested in the background. 400 for a type other than PDF, text or markdown
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<FileResponse> uploadFile(
        @RequestParam MultipartFile file,
        @RequestParam(value = "title", required = false) String title)
        throws IOException
    {
        FileEntity uploaded = documentService.store(file, title, FileKind.COURSE);
        return ResponseEntity.ok(new FileResponse(List.of(FileInfo.of(uploaded)), 1));
    }

    // DELETE /api/v1/files/delete/id/{id}: the file, its content and its chunks
    @PreAuthorize("hasAnyRole('OWNER', 'ASSISTANT')")
    @DeleteMapping("/delete/id/{id}")
    public ResponseEntity<Void> deleteFile(@PathVariable String id)
    {
        documentService.delete(id);
        return ResponseEntity.noContent().build();
    }

    // the file name is encoded (RFC 5987): course names are often French, with accents
    private ResponseEntity<ByteArrayResource> fileBody(String id, ContentDisposition.Builder disposition)
    {
        FileEntity file = documentService.getFile(id);
        byte[] data = documentService.getData(file);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(disposition.filename(file.getName(), StandardCharsets.UTF_8).build());
        headers.setContentLength(file.getSize());
        return ResponseEntity.status(HttpStatus.OK)
            .headers(headers)
            .contentType(MediaType.parseMediaType(file.getContentType()))
            .body(new ByteArrayResource(data));
    }
}
