package com.docuMind.backend.rag;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongConsumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.docuMind.backend.config.GoogleAiConfig;
import com.docuMind.backend.exception.ConflictException;
import com.docuMind.backend.rag.DriveSource.DriveFile;
import com.google.api.client.googleapis.json.GoogleJsonResponseException;

// Fills the Drive vector store from the Google Drive folder and its sub-folders (docs/DESIGN.md D-73),
// on demand (POST /api/rag/sync-drive) and every few hours (DriveSyncJob). Only what changed is read
// again: a new file, a file whose modifiedTime moved; a file gone from the folder (or trashed) loses its
// chunks. Each file's text is cut into chunks (TokenTextSplitter), embedded by Gemini in batches and saved
// with the store's JSON file. One sync at a time.
@Service
public class DriveRagIngestionService {

    private static final Logger log = LoggerFactory.getLogger(DriveRagIngestionService.class);

    // what a sync did; skipped: one line per file not read, with why
    public record SyncResult(int files, int added, int updated, int unchanged, int removed, int chunks, List<String> skipped) {}

    private final DriveVectorStore store;
    private final String folderId;
    private final String credentialsPath;
    private final String geminiKey;
    private final ReentrantLock running = new ReentrantLock();

    // the store is written every this many files indexed, and at the end
    static final int SAVE_EVERY = 10;
    // the waits before each new try of a file Gemini was too busy to embed (then it is left for the next sync)
    static final long[] WAITS_MS = {15_000, 30_000, 60_000, 120_000};
    // how a wait is done (the tests don't wait)
    LongConsumer pause = DriveRagIngestionService::sleep;

    public DriveRagIngestionService(DriveVectorStore store,
                                    @Value("${app.rag.drive.folder-id:}") String folderId,
                                    @Value("${app.rag.drive.credentials-path:}") String credentialsPath,
                                    @Value("${spring.ai.google.genai.embedding.api-key:}") String geminiKey) {
        this.store = store;
        this.folderId = folderId;
        this.credentialsPath = credentialsPath;
        this.geminiKey = geminiKey;
    }

    // whether Gemini and the Drive folder are set up (the scheduled sync does nothing otherwise)
    public boolean configured() {
        return GoogleAiConfig.keySet(geminiKey) && StringUtils.hasText(folderId) && StringUtils.hasText(credentialsPath);
    }

    // the configured folder, read with the service account's key
    public SyncResult sync() {
        if (!GoogleAiConfig.keySet(geminiKey))
            throw new ConflictException("Gemini n'est pas configuré sur le serveur (GEMINI_API_KEY) : c'est lui qui indexe les documents.");
        if (!StringUtils.hasText(folderId) || !StringUtils.hasText(credentialsPath))
            throw new ConflictException("Google Drive n'est pas configuré sur le serveur (GOOGLE_DRIVE_FOLDER_ID, GOOGLE_DRIVE_CREDENTIALS_PATH).");
        if (!new File(credentialsPath).isFile())
            throw new ConflictException("La clé du compte de service Google est introuvable sur le serveur (GOOGLE_DRIVE_CREDENTIALS_PATH).");
        DriveSource source;
        try {
            source = new GoogleDriveSource(credentialsPath, folderId.strip());
        } catch (IOException e) {
            log.warn("Drive credentials unreadable", e);
            throw new ConflictException("La clé du compte de service Google est illisible : il faut le fichier JSON de la clé d'un compte de service.");
        }
        return sync(source);
    }

    SyncResult sync(DriveSource source) {
        if (!running.tryLock())
            throw new ConflictException("Une synchronisation de Google Drive est déjà en cours.");
        try {
            List<DriveFile> files;
            try {
                files = source.list();
            } catch (GoogleJsonResponseException e) {
                log.warn("Drive folder listing refused", e);
                throw new ConflictException(e.getStatusCode() == 404 || e.getStatusCode() == 403
                    ? "Le dossier Google Drive est introuvable, ou n'est pas partagé avec " + source.account() + " : partagez-le avec ce compte (lecteur)."
                    : "Google Drive a refusé la demande : réessayez.");
            } catch (IOException e) {
                log.warn("Drive folder listing failed", e);
                throw new ConflictException("Google Drive n'a pas répondu : réessayez.");
            }

            Map<String, DriveVectorStore.Entry> known = store.files();
            Set<String> kept = new HashSet<>();
            List<String> skipped = new ArrayList<>();
            int added = 0, updated = 0, unchanged = 0, read = 0, sinceSave = 0;
            log.info("Drive sync: {} files in the folder and its sub-folders", files.size());
            for (DriveFile f : files) {
                if (!DriveTexts.supported(f.mimeType())) {
                    skipped.add(f.name() + " : type non pris en charge (PDF, Word .docx, Google Docs, texte)");
                    continue;
                }
                read++;
                kept.add(f.id());   // a file that fails below keeps its previous chunks, if any
                DriveVectorStore.Entry was = known.get(f.id());
                if (was != null && was.modifiedTime().equals(f.modifiedTime())) {
                    unchanged++;
                    continue;
                }
                if (f.size() != null && f.size() > GoogleDriveSource.MAX_BYTES) {
                    skipped.add(f.name() + " : plus de 50 Mo");
                    continue;
                }
                String text;
                try {
                    text = DriveTexts.text(f.mimeType(), source.download(f));
                } catch (IOException | RuntimeException e) {
                    log.warn("Drive file {} unreadable", f.id(), e);
                    skipped.add(f.name() + " : illisible");
                    continue;
                }
                if (text.isBlank()) {
                    skipped.add(f.name() + " : aucun texte (un PDF scanné n'est pas lu)");
                    continue;
                }
                List<Document> chunks = chunks(f, text);
                if (!embed(f, chunks)) {
                    skipped.add(f.name() + " : non indexé (Gemini n'a pas répondu)");
                    continue;
                }
                if (was == null)
                    added++;
                else
                    updated++;
                log.info("Drive sync: {} indexed ({} chunks), file {} of {}", f.name(), chunks.size(), files.indexOf(f) + 1, files.size());
                if (++sinceSave == SAVE_EVERY) {   // a long first sync keeps what it did if the server stops half way
                    sinceSave = 0;
                    try {
                        store.save();
                    } catch (IOException e) {
                        log.warn("Drive vector store not saved half way (saved at the end)", e);
                    }
                }
            }
            int removed = 0;
            for (String id : known.keySet())
                if (!kept.contains(id)) {
                    store.removeFile(id);
                    removed++;
                }
            try {
                store.save();
            } catch (IOException e) {
                log.error("Drive vector store not saved", e);
                throw new ConflictException("Les documents ont été lus mais pas enregistrés sur le serveur : réessayez.");
            }
            return new SyncResult(read, added, updated, unchanged, removed, store.chunkCount(), skipped);
        } finally {
            running.unlock();
        }
    }

    // a file's chunks embedded and stored, in place of its previous ones; when Gemini is busy or over its
    // per-minute quota (429, 503), the file waits and is tried again, so a big folder is indexed in one
    // sync; any other error, or still busy after the last try, leaves it out (its previous chunks stay)
    boolean embed(DriveFile f, List<Document> chunks) {
        for (int attempt = 0; ; attempt++) {
            try {
                store.replaceFile(f.id(), f.modifiedTime(), chunks);
                return true;
            } catch (RuntimeException e) {
                if (attempt == WAITS_MS.length || !busy(e)) {
                    log.warn("embedding Drive file {} failed", f.id(), e);
                    return false;
                }
                log.info("Gemini busy while embedding {}: trying again in {} s", f.name(), WAITS_MS[attempt] / 1000);
                pause.accept(WAITS_MS[attempt]);
            }
        }
    }

    // a rate limit or an overloaded model, anywhere in the exception's causes
    static boolean busy(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            String m = String.valueOf(t.getMessage()).toUpperCase();
            if (m.contains("429") || m.contains("503") || m.contains("RESOURCE_EXHAUSTED") || m.contains("UNAVAILABLE")
                    || m.contains("QUOTA") || m.contains("RATE LIMIT"))
                return true;
        }
        return false;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // a file's text cut into chunks, each one knowing its file
    static List<Document> chunks(DriveFile f, String text) {
        Document whole = new Document(text, Map.of(
            DriveVectorStore.FILE_ID, f.id(),
            DriveVectorStore.FILE_NAME, f.name(),
            DriveVectorStore.MODIFIED, f.modifiedTime(),
            "mimeType", f.mimeType(),
            "source", "google-drive"));
        return new TokenTextSplitter().apply(List.of(whole));
    }
}
