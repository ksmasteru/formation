package com.docuMind.backend.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.document.Document;

import com.docuMind.backend.exception.ConflictException;
import com.docuMind.backend.rag.DriveRagIngestionService.SyncResult;
import com.docuMind.backend.rag.DriveSource.DriveFile;
import com.docuMind.backend.support.TestDocx;
import com.docuMind.backend.support.TestPdfs;
import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.client.http.HttpHeaders;
import com.google.api.client.http.HttpResponseException;

// POST /api/rag/sync-drive (DESIGN D-73) against an invented folder: what can be read is indexed and
// saved, what can't is listed with why; a second sync reads only what changed, drops what left the
// folder, and keeps a file's chunks when Gemini fails on its new version.
class DriveRagIngestionServiceTest {

    static final String ACCOUNT = "rag-reader@formation-projet.iam.gserviceaccount.com";

    @TempDir Path dir;
    final FakeEmbeddings gemini = new FakeEmbeddings();
    final FakeDrive drive = new FakeDrive();

    File storeFile() {
        return dir.resolve("data/vectorstore.json").toFile();
    }

    DriveRagIngestionService service(DriveVectorStore store) {
        return new DriveRagIngestionService(store, "1AbCdEfGhIjKlMnOp", "/nowhere/key.json", "AIza-test");
    }

    @Test
    void aFolderIsIndexedThenOnlyWhatChangedIsReadAgain() throws Exception {
        drive.put(new DriveFile("d1", "Protocole respiration", DriveSource.GOOGLE_DOC, "2026-12-01T08:00:00Z", null),
            "La frequence respiratoire normale de l'adulte est de 12 a 20 cycles par minute.".getBytes(StandardCharsets.UTF_8));
        drive.put(new DriveFile("p1", "Cours insuline.pdf", DriveTexts.PDF, "2026-12-01T08:00:00Z", 2000L),
            TestPdfs.pdf(List.of("L'insuline se dose en unites internationales.")));
        drive.put(new DriveFile("w1", "Hydratation.docx", DriveTexts.DOCX, "2026-12-01T08:00:00Z", 3000L),
            TestDocx.create().p("Un adulte boit 1,5 litre d'eau par jour.").bytes());
        drive.put(new DriveFile("i1", "schema.jpg", "image/jpeg", "2026-12-01T08:00:00Z", 100L), new byte[] {1});
        drive.put(new DriveFile("s1", "scan.pdf", DriveTexts.PDF, "2026-12-01T08:00:00Z", 900L), TestPdfs.blank(1));
        drive.put(new DriveFile("f1", "Archives", DriveSource.FOLDER, "2026-12-01T08:00:00Z", null), null);
        drive.put(new DriveFile("b1", "Atlas.pdf", DriveTexts.PDF, "2026-12-01T08:00:00Z", 60L * 1024 * 1024), null);

        DriveVectorStore store = new DriveVectorStore(new BatchedEmbeddingModel(gemini), storeFile());
        SyncResult first = service(store).sync(drive);

        assertThat(first.files()).isEqualTo(5);   // the supported ones
        assertThat(first.added()).isEqualTo(3);
        assertThat(first.chunks()).isEqualTo(3);
        assertThat(first.skipped()).containsExactlyInAnyOrder(
            "schema.jpg : type non pris en charge (PDF, Word .docx, Google Docs, texte)",
            "scan.pdf : aucun texte (un PDF scanné n'est pas lu)",
            "Archives : dossier (les sous-dossiers ne sont pas lus)",
            "Atlas.pdf : plus de 50 Mo");
        assertThat(drive.downloads).doesNotContain("b1", "i1", "f1");
        assertThat(gemini.calls).hasSize(3);       // one call per file
        assertThat(storeFile()).isFile();
        assertThat(store.search(List.of("insuline unites internationales"), 1, 0.3).get(0)).singleElement()
            .satisfies(d -> assertThat(d.getMetadata()).containsEntry(DriveVectorStore.FILE_NAME, "Cours insuline.pdf")
                .containsEntry(DriveVectorStore.FILE_ID, "p1").containsEntry("source", "google-drive"));

        // nothing changed: nothing embedded again (only the scanned PDF is looked at again)
        drive.downloads.clear();
        int calls = gemini.calls.size();
        SyncResult second = service(store).sync(drive);
        assertThat(second.unchanged()).isEqualTo(3);
        assertThat(second.added() + second.updated() + second.removed()).isZero();
        assertThat(gemini.calls).hasSize(calls);
        assertThat(drive.downloads).containsExactly("s1");

        // the Doc edited, the PDF taken out of the folder; after a restart, the store is as the sync left it
        drive.put(new DriveFile("d1", "Protocole respiration", DriveSource.GOOGLE_DOC, "2026-12-10T09:30:00Z", null),
            "Nouvelle version : la frequence respiratoire du nouveau-ne est de 40 a 60 cycles.".getBytes(StandardCharsets.UTF_8));
        drive.files.remove("p1");
        SyncResult third = service(store).sync(drive);
        assertThat(third.updated()).isEqualTo(1);
        assertThat(third.removed()).isEqualTo(1);
        assertThat(third.unchanged()).isEqualTo(1);
        assertThat(third.chunks()).isEqualTo(2);

        DriveVectorStore restarted = new DriveVectorStore(new BatchedEmbeddingModel(gemini), storeFile());
        assertThat(restarted.files()).containsOnlyKeys("d1", "w1");
        assertThat(restarted.files().get("d1").modifiedTime()).isEqualTo("2026-12-10T09:30:00Z");
        assertThat(restarted.search(List.of("frequence respiratoire"), 5, 0.0).get(0)).extracting(Document::getText)
            .anyMatch(t -> t.contains("nouveau-ne")).noneMatch(t -> t.contains("insuline"));
    }

    @Test
    void aFileGeminiCannotEmbedKeepsItsPreviousVersionAndIsTriedAgain() throws Exception {
        drive.put(new DriveFile("d1", "Pansements", DriveSource.GOOGLE_DOC, "t1", null), "Asepsie et pansement simple.".getBytes(StandardCharsets.UTF_8));
        DriveVectorStore store = new DriveVectorStore(new BatchedEmbeddingModel(gemini), storeFile());
        service(store).sync(drive);

        drive.put(new DriveFile("d1", "Pansements", DriveSource.GOOGLE_DOC, "t2", null), "Version refusee par le quota.".getBytes(StandardCharsets.UTF_8));
        gemini.failing = t -> t.contains("quota");
        SyncResult refused = service(store).sync(drive);

        assertThat(refused.skipped()).containsExactly("Pansements : non indexé (Gemini n'a pas répondu)");
        assertThat(refused.removed()).isZero();
        assertThat(store.files()).containsEntry("d1", new DriveVectorStore.Entry("t1", 1));

        gemini.failing = t -> false;
        drive.put(new DriveFile("d1", "Pansements", DriveSource.GOOGLE_DOC, "t2", null), "Version acceptee.".getBytes(StandardCharsets.UTF_8));
        assertThat(service(store).sync(drive).updated()).isEqualTo(1);
        assertThat(store.files()).containsEntry("d1", new DriveVectorStore.Entry("t2", 1));
    }

    @Test
    void aFolderNotSharedWithTheServiceAccountSaysWithWhomToShareIt() {
        drive.listFailure = new GoogleJsonResponseException(new HttpResponseException.Builder(404, "Not Found", new HttpHeaders()), null);
        DriveVectorStore store = new DriveVectorStore(new BatchedEmbeddingModel(gemini), storeFile());

        assertThatThrownBy(() -> service(store).sync(drive)).isInstanceOf(ConflictException.class)
            .hasMessageContaining(ACCOUNT).hasMessageContaining("partagez-le");
        assertThat(storeFile()).doesNotExist();
    }

    @Test
    void anUnconfiguredServerSaysWhatIsMissing() {
        DriveVectorStore store = new DriveVectorStore(new BatchedEmbeddingModel(gemini), storeFile());
        assertThatThrownBy(() -> new DriveRagIngestionService(store, "1AbCdEfGhIjKlMnOp", "/k.json", "not-set").sync())
            .isInstanceOf(ConflictException.class).hasMessageContaining("GEMINI_API_KEY");
        assertThatThrownBy(() -> new DriveRagIngestionService(store, "", "", "AIza-test").sync())
            .isInstanceOf(ConflictException.class).hasMessageContaining("GOOGLE_DRIVE_FOLDER_ID");
        assertThatThrownBy(() -> new DriveRagIngestionService(store, "1AbCdEfGhIjKlMnOp", dir.resolve("absent.json").toString(), "AIza-test").sync())
            .isInstanceOf(ConflictException.class).hasMessageContaining("introuvable");
    }

    @Test
    void aLongFileIsCutIntoChunksThatEachKnowTheirFile() {
        String text = "La surveillance de la perfusion comprend le debit, le point de ponction et la tolerance. ".repeat(200);
        DriveFile f = new DriveFile("d9", "Perfusion", DriveSource.GOOGLE_DOC, "t9", null);
        List<Document> chunks = DriveRagIngestionService.chunks(f, text);
        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(chunks).allSatisfy(c -> assertThat(c.getMetadata()).containsEntry(DriveVectorStore.FILE_ID, "d9")
            .containsEntry(DriveVectorStore.FILE_NAME, "Perfusion").containsEntry(DriveVectorStore.MODIFIED, "t9"));
        assertThat(chunks).extracting(Document::getId).doesNotHaveDuplicates();
    }

    // the folder: its files, their bytes, and which were downloaded
    static class FakeDrive implements DriveSource {
        final Map<String, DriveFile> files = new LinkedHashMap<>();
        final Map<String, byte[]> contents = new HashMap<>();
        final List<String> downloads = new ArrayList<>();
        IOException listFailure;

        void put(DriveFile f, byte[] content) {
            files.put(f.id(), f);
            contents.put(f.id(), content);
        }

        @Override
        public List<DriveFile> list() throws IOException {
            if (listFailure != null)
                throw listFailure;
            return new ArrayList<>(files.values());
        }

        @Override
        public byte[] download(DriveFile file) {
            downloads.add(file.id());
            return contents.get(file.id());
        }

        @Override
        public String account() {
            return ACCOUNT;
        }
    }
}
