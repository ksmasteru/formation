package com.docuMind.backend.services;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.model.DocumentChunks;
import com.docuMind.backend.repository.ChunkRepository;

// Makes a COURSE file searchable by the Q&A, in the background: text extraction (PDFBox for a
// PDF, the bytes as UTF-8 for plain text / markdown), chunking (ChunkingService), one embedding
// call for all the chunks, and the chunks saved with the file's tenant. DocumentService only calls
// it for COURSE files (docs/DESIGN.md §5.2).
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final ChunkingService chunkingService;
    private final EmbeddingModel embeddingModel;
    private final ChunkRepository chunkRepository;

    public IngestionService(ChunkingService chunkingService, EmbeddingModel embeddingModel, ChunkRepository chunkRepository) {
        this.chunkingService = chunkingService;
        this.embeddingModel = embeddingModel;
        this.chunkRepository = chunkRepository;
    }

    // mimeSubtype: "pdf", "plain" or "markdown". The bytes are a copy made on the request thread:
    // the upload's temporary file is gone by the time this runs.
    @Async("ingestionExecutor")
    @Transactional
    public void ingest(String fileId, String tenantId, byte[] bytes, String mimeSubtype) {
        List<String> chunks;
        try {
            String text = "pdf".equals(mimeSubtype) ? pdfText(bytes) : new String(bytes, StandardCharsets.UTF_8);
            chunks = chunkingService.chunk(text);
        }
        catch (Exception ex) {
            log.warn("file {}: text extraction failed, it won't be searchable: {}", fileId, ex.getMessage());
            return;
        }
        if (chunks.isEmpty() || chunks.stream().allMatch(String::isBlank)) {
            log.warn("file {}: no text found (a scanned PDF?), it won't be searchable", fileId);
            return;
        }

        // one embedding call for every chunk (batching = fewer round trips)
        List<float[]> embeddings = embeddingModel.embedForResponse(chunks).getResults().stream()
            .map(result -> result.getOutput())
            .toList();

        List<DocumentChunks> entities = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            DocumentChunks chunk = new DocumentChunks();
            chunk.setFileId(fileId);
            chunk.setTenant(tenantId);
            chunk.setChunkText(chunks.get(i));
            chunk.setChunkIndex(i);
            chunk.setEmbedding(embeddings.get(i));
            entities.add(chunk);
        }
        chunkRepository.saveAll(entities);
        log.info("file {}: {} chunks embedded", fileId, entities.size());
    }

    private static String pdfText(byte[] bytes) throws Exception {
        try (PDDocument document = PDDocument.load(bytes)) {
            return new PDFTextStripper().getText(document);
        }
    }
}
