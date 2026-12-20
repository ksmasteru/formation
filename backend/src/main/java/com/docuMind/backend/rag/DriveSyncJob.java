package com.docuMind.backend.rag;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.docuMind.backend.exception.ConflictException;

// The Google Drive folder synced every few hours (docs/DESIGN.md D-73), so a document added, changed or
// removed in Drive reaches "Vérifier avec Google" without anyone asking: a sync with nothing new only
// lists the folders. It runs on a thread of its own: the scheduler's single thread also releases the
// results (ResultsReleaseJob), which a long first sync must not hold up. Nothing when Drive isn't set up;
// app.rag.drive.sync-cron=- turns it off.
@Component
public class DriveSyncJob {

    private static final Logger log = LoggerFactory.getLogger(DriveSyncJob.class);

    private final DriveRagIngestionService ingestion;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "drive-sync");
        t.setDaemon(true);
        return t;
    });

    public DriveSyncJob(DriveRagIngestionService ingestion) {
        this.ingestion = ingestion;
    }

    @Scheduled(cron = "${app.rag.drive.sync-cron:0 30 */6 * * *}")
    public void schedule() {
        worker.execute(this::run);
    }

    void run() {
        if (!ingestion.configured())
            return;
        try {
            DriveRagIngestionService.SyncResult r = ingestion.sync();
            log.info("scheduled Drive sync: {} files, {} added, {} updated, {} removed, {} chunks, {} skipped",
                r.files(), r.added(), r.updated(), r.removed(), r.chunks(), r.skipped().size());
        } catch (ConflictException e) {   // one already running, the folder unreachable...: the next run tries again
            log.info("scheduled Drive sync not done: {}", e.getMessage());
        } catch (RuntimeException e) {
            log.warn("scheduled Drive sync failed", e);
        }
    }
}
