package com.docuMind.backend.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.docuMind.backend.rag.DriveRagIngestionService;
import com.docuMind.backend.rag.DriveRagIngestionService.SyncResult;

// The Google Drive reference documents of "Vérifier avec Google" (docs/DESIGN.md D-73)
@RestController
@RequestMapping("/api/rag")
public class RagController {

    private final DriveRagIngestionService ingestion;

    public RagController(DriveRagIngestionService ingestion) {
        this.ingestion = ingestion;
    }

    // POST /api/rag/sync-drive: reads the folder again (new and changed files; removed ones dropped).
    // The platform owner or a formation's trainer: the documents are the platform's, read-only, and a
    // sync changes no formation's data. 409 with the reason when Gemini or Drive is not configured.
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'OWNER')")
    @PostMapping("/sync-drive")
    public SyncResult syncDrive() {
        return ingestion.sync();
    }
}
