package com.docuMind.backend.rag;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

// The Google Drive documents' chunks (docs/DESIGN.md D-73), a SimpleVectorStore kept in one JSON file:
// loaded at startup when it exists, written after each sync. Global on purpose, like platform_question:
// reference documents of the platform, the same for every formation, holding no formation's data. Each
// chunk keeps its file's id, name and modifiedTime; an index of the files (rebuilt from the JSON at
// startup) lets a sync re-read only what changed and drop what left the folder.
public class DriveVectorStore extends SimpleVectorStore {

    private static final Logger log = LoggerFactory.getLogger(DriveVectorStore.class);

    // the metadata of each chunk
    public static final String FILE_ID = "fileId";
    public static final String FILE_NAME = "fileName";
    public static final String MODIFIED = "modifiedTime";

    // a file in the store: the Drive modifiedTime its chunks were made from, and how many there are
    public record Entry(String modifiedTime, int chunks) {}

    private final BatchedEmbeddingModel embeddings;
    private final File file;
    private final Map<String, Entry> index = new ConcurrentHashMap<>();

    public DriveVectorStore(BatchedEmbeddingModel embeddings, File file) {
        super(SimpleVectorStore.builder(embeddings));
        this.embeddings = embeddings;
        this.file = file;
        if (file.isFile()) {
            try {
                load(file);
                index.putAll(indexOf(file));
                log.info("Drive vector store loaded from {}: {} files, {} chunks", file, index.size(), chunkCount());
            } catch (IOException | RuntimeException e) {   // a broken file must not stop the app: the next sync rewrites it
                log.warn("Drive vector store {} unreadable, starting empty", file, e);
                store.clear();
                index.clear();
            }
        }
    }

    // a file's chunks, embedded in a few batched calls, replacing its previous ones. The vectors come
    // first: if Gemini fails, the file's previous chunks stay
    public synchronized void replaceFile(String fileId, String modifiedTime, List<Document> chunks) {
        if (chunks.isEmpty()) {
            removeFile(fileId);
            return;
        }
        embeddings.prepare(chunks);
        try {
            removeFile(fileId);
            add(chunks);
        } finally {
            embeddings.forget(chunks);
        }
        index.put(fileId, new Entry(modifiedTime, chunks.size()));
    }

    public synchronized void removeFile(String fileId) {
        if (index.remove(fileId) != null)
            delete(new FilterExpressionBuilder().eq(FILE_ID, fileId).build());
    }

    // the closest chunks to each query (at most topK, scored at least minScore), the queries embedded
    // together in one call; nothing (and no call) while the store is empty
    public List<List<Document>> search(List<String> queries, int topK, double minScore) {
        if (isEmpty() || queries.isEmpty())
            return queries.stream().map(q -> List.<Document>of()).toList();
        List<String> distinct = queries.stream().distinct().toList();
        embeddings.prepareTexts(distinct);
        try {
            return queries.stream()
                .map(q -> similaritySearch(SearchRequest.builder().query(q).topK(topK).similarityThreshold(minScore).build()))
                .toList();
        } finally {
            embeddings.forgetTexts(distinct);
        }
    }

    // fileId -> what the store holds of it
    public Map<String, Entry> files() {
        return new HashMap<>(index);
    }

    public int chunkCount() {
        return index.values().stream().mapToInt(Entry::chunks).sum();
    }

    public boolean isEmpty() {
        return index.isEmpty();
    }

    // written next to the file, then moved over it: a crash mid-write never leaves half a file
    public synchronized void save() throws IOException {
        File dir = file.getAbsoluteFile().getParentFile();
        if (dir != null)
            Files.createDirectories(dir.toPath());
        File tmp = new File(file.getAbsolutePath() + ".tmp");
        save(tmp);
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    // the files of a saved store, read from each chunk's metadata ({id: {id, text, metadata, embedding}});
    // the embeddings are streamed past, not loaded a second time
    static Map<String, Entry> indexOf(File saved) throws IOException {
        Map<String, Entry> out = new HashMap<>();
        ObjectMapper json = new ObjectMapper();
        try (JsonParser p = new JsonFactory(json).createParser(saved)) {
            if (p.nextToken() != JsonToken.START_OBJECT)
                return out;
            while (p.nextToken() == JsonToken.FIELD_NAME) {   // one chunk
                p.nextToken();
                JsonNode metadata = null;
                while (p.nextToken() == JsonToken.FIELD_NAME) {
                    String field = p.currentName();
                    p.nextToken();
                    if ("metadata".equals(field))
                        metadata = p.readValueAsTree();
                    else
                        p.skipChildren();
                }
                if (metadata != null && metadata.hasNonNull(FILE_ID)) {
                    String id = metadata.get(FILE_ID).asText();
                    String modified = metadata.path(MODIFIED).asText("");
                    Entry was = out.get(id);
                    out.put(id, new Entry(modified, was == null ? 1 : was.chunks() + 1));
                }
            }
        }
        return out;
    }
}
