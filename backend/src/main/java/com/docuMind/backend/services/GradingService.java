package com.docuMind.backend.services;

import java.util.Collection;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.docuMind.backend.model.AnswerKey;

// Grading (docs/DESIGN.md §3 rule 6), the same for a Submission and a PracticeAttempt. A pure
// function: all-or-nothing per question (the chosen letters must equal the key's exactly), blank is
// wrong, cancelled questions are left out. score = correct answers, total = questions not cancelled.
@Service
public class GradingService {

    public record Grade(int score, int total) {}

    public Grade grade(Map<String, String> answers, Collection<AnswerKey> key) {
        int score = 0, total = 0;
        for (AnswerKey row : key) {
            if (row.isCancelled())
                continue;
            total++;
            String given = answers == null ? null : answers.get(String.valueOf(row.getQuestionNo()));
            if (sorted(given).equals(row.getCorrectOptions()))
                score++;
        }
        return new Grade(score, total);
    }

    // the stored answers are already normalised; sorting again costs nothing and keeps this pure
    private static String sorted(String letters) {
        if (letters == null)
            return "";
        return letters.toUpperCase().chars().distinct().sorted()
            .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }
}
