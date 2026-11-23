package com.docuMind.backend.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.docuMind.backend.model.ExamQuestion;

// Option sets are stored as sorted letters, checked against each question's own number of options.
class AnswerNormaliserTest {

    @Test
    void lettersAreUppercasedDedupedAndSorted() {
        assertEquals("AC", AnswerNormaliser.normalise("ca", 5));
        assertEquals("AC", AnswerNormaliser.normalise("a, C, c", 5));
        assertEquals("", AnswerNormaliser.normalise("", 5));
        assertEquals("", AnswerNormaliser.normalise(null, 5));
    }

    @Test
    void aLetterBeyondTheQuestionsOptionsIsRefused() {
        assertEquals("E", AnswerNormaliser.normalise("E", 5));
        assertThrows(IllegalArgumentException.class, () -> AnswerNormaliser.normalise("E", 4));
        assertThrows(IllegalArgumentException.class, () -> AnswerNormaliser.normalise("1", 4));
    }

    @Test
    void aWholeMapIsCheckedQuestionByQuestion() {
        List<ExamQuestion> questions = List.of(
            new ExamQuestion("e1", 1, 1, null, "Q1", List.of("a", "b", "c", "d")),
            new ExamQuestion("e1", 2, 2, null, "Q2", List.of("a", "b", "c", "d", "e")));
        // blanks are left out; numbers are kept as plain numbers
        assertEquals(Map.of("1", "AB", "2", "E"), AnswerNormaliser.normaliseAll(Map.of("1", "ba", "02", "e"), questions));
        assertEquals(Map.of(), AnswerNormaliser.normaliseAll(Map.of("1", ""), questions));
        // E is fine on question 2 (5 options), not on question 1 (4 options)
        assertThrows(IllegalArgumentException.class, () -> AnswerNormaliser.normaliseAll(Map.of("1", "E"), questions));
        // a question the exam doesn't have
        assertThrows(IllegalArgumentException.class, () -> AnswerNormaliser.normaliseAll(Map.of("3", "A"), questions));
    }
}
