package com.docuMind.backend.services;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.docuMind.backend.model.AnswerKey;

// Rule 6: all-or-nothing per question, blank is wrong, cancelled questions are left out.
class GradingServiceTest {

    private final GradingService grading = new GradingService();

    private static final List<AnswerKey> KEY = List.of(
        new AnswerKey("e1", 1, "AC", false),
        new AnswerKey("e1", 2, "B", false),
        new AnswerKey("e1", 3, "D", false),
        new AnswerKey("e1", 4, "", true));   // cancelled

    @Test
    void anExactMatchIsRightAndAnythingElseIsWrong() {
        // 1: exact; 2: superset (wrong); 3: blank (wrong); 4: cancelled, not counted
        GradingService.Grade grade = grading.grade(Map.of("1", "AC", "2", "BC", "4", "A"), KEY);
        assertEquals(new GradingService.Grade(1, 3), grade);
    }

    @Test
    void aSubsetIsWrongToo() {
        assertEquals(new GradingService.Grade(0, 3), grading.grade(Map.of("1", "A"), KEY));
    }

    @Test
    void lettersAreComparedSorted() {
        assertEquals(new GradingService.Grade(3, 3), grading.grade(Map.of("1", "ca", "2", "b", "3", "D"), KEY));
    }

    @Test
    void noAnswersAtAllScoresZero() {
        assertEquals(new GradingService.Grade(0, 3), grading.grade(Map.of(), KEY));
    }

    @Test
    void everyQuestionCancelledGivesZeroOutOfZero() {
        assertEquals(new GradingService.Grade(0, 0),
            grading.grade(Map.of("1", "A"), List.of(new AnswerKey("e1", 1, "", true))));
    }
}
