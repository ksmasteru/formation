package com.docuMind.backend.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.docuMind.backend.model.RetrievedSource;

// The answer's last line "chunks : 0, 2" is cut from what the student sees and marks the sources used.
class AskServiceTest {

    private static List<RetrievedSource> sources(int n) {
        return java.util.stream.IntStream.range(0, n)
            .mapToObj(i -> new RetrievedSource("c" + i, "cours.pdf", 0.1 * i))
            .toList();
    }

    @Test
    void theChunksLineIsCutAndMarksTheSourcesUsed() {
        List<RetrievedSource> sources = sources(3);
        String shown = AskService.withoutChunksLine("La réponse.\nsources : cours.pdf\nchunks : 0, 2", sources);
        assertEquals("La réponse.\nsources : cours.pdf", shown);
        assertEquals(List.of(true, false, true), sources.stream().map(RetrievedSource::getUsedChunk).toList());
    }

    @Test
    void anAnswerWithoutAChunksLineIsShownAsIs() {
        List<RetrievedSource> sources = sources(2);
        assertEquals("La réponse.\nsources : cours.pdf",
            AskService.withoutChunksLine("La réponse.\nsources : cours.pdf", sources));
        assertNull(sources.get(0).getUsedChunk());
    }

    @Test
    void aMalformedChunksLineOnlyLosesTheCitation() {
        List<RetrievedSource> sources = sources(2);
        String shown = AskService.withoutChunksLine("La réponse.\nchunks : un, 1,, ", sources);
        assertEquals("La réponse.", shown);
        assertEquals(List.of(false, true), sources.stream().map(RetrievedSource::getUsedChunk).toList());
    }
}
