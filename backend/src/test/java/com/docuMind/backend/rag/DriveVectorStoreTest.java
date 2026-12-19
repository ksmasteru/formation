package com.docuMind.backend.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.document.Document;

// The Drive store (DESIGN D-73): a file's chunks are embedded in one batched call and replace its old
// ones; a batch of searches embeds its queries in one call; the JSON file comes back with its index after
// a restart; a failed embedding or a broken file loses nothing that was there.
class DriveVectorStoreTest {

    @TempDir Path dir;
    final FakeEmbeddings gemini = new FakeEmbeddings();

    DriveVectorStore store(File file) {
        return new DriveVectorStore(new BatchedEmbeddingModel(gemini), file);
    }

    static List<Document> chunks(String fileId, String name, String modified, String... texts) {
        return java.util.Arrays.stream(texts)
            .map(t -> new Document(t, Map.of(DriveVectorStore.FILE_ID, fileId, DriveVectorStore.FILE_NAME, name,
                DriveVectorStore.MODIFIED, modified)))
            .toList();
    }

    @Test
    void aFilesChunksAreEmbeddedInOneCallAndComeBackAfterARestart() throws Exception {
        File file = dir.resolve("data/vectorstore.json").toFile();
        DriveVectorStore store = store(file);
        store.replaceFile("f1", "2026-12-01T10:00:00Z", chunks("f1", "Respiration.pdf", "2026-12-01T10:00:00Z",
            "La frequence respiratoire normale adulte douze vingt cycles minute",
            "La saturation oxygene normale depasse quatre-vingt-quinze pour cent",
            "La dyspnee est une respiration difficile"));
        store.replaceFile("f2", "2026-12-02T10:00:00Z", chunks("f2", "Insuline.docx", "2026-12-02T10:00:00Z",
            "Insuline unite internationale injection sous-cutanee"));

        assertThat(gemini.calls).hasSize(2);                 // one call per file, not one per chunk
        assertThat(gemini.calls.get(0)).hasSize(3);
        assertThat(store.chunkCount()).isEqualTo(4);

        store.save();
        assertThat(file).isFile();
        assertThat(new File(file.getPath() + ".tmp")).doesNotExist();
        assertThat(DriveVectorStore.indexOf(file)).containsOnly(
            Map.entry("f1", new DriveVectorStore.Entry("2026-12-01T10:00:00Z", 3)),
            Map.entry("f2", new DriveVectorStore.Entry("2026-12-02T10:00:00Z", 1)));

        DriveVectorStore restarted = store(file);
        assertThat(restarted.files()).isEqualTo(store.files());
        int before = gemini.calls.size();
        List<List<Document>> found = restarted.search(List.of("frequence respiratoire adulte", "insuline unite injection",
            "frequence respiratoire adulte"), 1, 0.3);
        assertThat(gemini.calls).hasSize(before + 1);        // the queries in one call, each once
        assertThat(gemini.calls.get(before)).containsExactly("frequence respiratoire adulte", "insuline unite injection");
        assertThat(found).hasSize(3);
        assertThat(found.get(0)).singleElement().satisfies(d -> {
            assertThat(d.getText()).contains("frequence respiratoire");
            assertThat(d.getMetadata()).containsEntry(DriveVectorStore.FILE_NAME, "Respiration.pdf");
            assertThat(d.getScore()).isGreaterThan(0.3);
        });
        assertThat(found.get(1)).singleElement().satisfies(d -> assertThat(d.getMetadata())
            .containsEntry(DriveVectorStore.FILE_NAME, "Insuline.docx"));
    }

    @Test
    void aNewVersionReplacesTheOldChunksAndARemovedFileTakesItsChunks() {
        DriveVectorStore store = store(dir.resolve("v.json").toFile());
        store.replaceFile("f1", "t1", chunks("f1", "Cours.pdf", "t1", "ancienne version perfusion", "ancienne version debit"));
        store.replaceFile("f2", "t1", chunks("f2", "Autre.pdf", "t1", "pansement plaie asepsie"));
        store.replaceFile("f1", "t2", chunks("f1", "Cours.pdf", "t2", "nouvelle version perfusion"));

        assertThat(store.files()).containsEntry("f1", new DriveVectorStore.Entry("t2", 1));
        assertThat(store.search(List.of("ancienne version perfusion"), 10, 0.0).get(0))
            .extracting(Document::getText).containsExactlyInAnyOrder("nouvelle version perfusion", "pansement plaie asepsie");

        store.removeFile("f2");
        assertThat(store.files()).containsOnlyKeys("f1");
        assertThat(store.search(List.of("pansement plaie"), 10, 0.0).get(0))
            .extracting(Document::getText).containsExactly("nouvelle version perfusion");
    }

    @Test
    void aFailedEmbeddingKeepsTheFilesPreviousChunks() {
        DriveVectorStore store = store(dir.resolve("v.json").toFile());
        store.replaceFile("f1", "t1", chunks("f1", "Cours.pdf", "t1", "version qui marche"));
        gemini.failing = t -> t.contains("quota");

        assertThatThrownBy(() -> store.replaceFile("f1", "t2", chunks("f1", "Cours.pdf", "t2", "version quota refusee")))
            .hasMessageContaining("quota");

        assertThat(store.files()).containsEntry("f1", new DriveVectorStore.Entry("t1", 1));
        assertThat(store.search(List.of("version"), 5, 0.0).get(0)).extracting(Document::getText)
            .containsExactly("version qui marche");
    }

    @Test
    void anEmptyStoreAnswersWithoutCallingGemini() {
        DriveVectorStore store = store(dir.resolve("absent.json").toFile());
        assertThat(store.isEmpty()).isTrue();
        assertThat(store.search(List.of("a", "b"), 3, 0.5)).containsExactly(List.of(), List.of());
        assertThat(gemini.calls).isEmpty();
    }

    @Test
    void aBrokenFileStartsEmptyInsteadOfStoppingTheApp() throws Exception {
        File file = dir.resolve("v.json").toFile();
        Files.writeString(file.toPath(), "{\"abc\": {\"id\": \"abc\", \"text\": \"coupé au milieu");
        DriveVectorStore store = store(file);
        assertThat(store.isEmpty()).isTrue();
        assertThat(store.chunkCount()).isZero();
    }
}
