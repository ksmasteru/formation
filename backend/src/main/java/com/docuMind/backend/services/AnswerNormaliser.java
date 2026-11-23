package com.docuMind.backend.services;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

import com.docuMind.backend.model.ExamQuestion;

// Option sets are stored as sorted letters ("AC"), so grading is plain string equality
// (docs/DESIGN.md §4). Every write goes through here: uppercase, no duplicates, sorted, and only
// letters the question has (A–D for 4 options, A–E for 5…). Anything else is a 400.
public final class AnswerNormaliser {

    private AnswerNormaliser() {}

    // "ca" -> "AC"; "" or null -> "" (blank)
    public static String normalise(String raw, int optionCount) {
        if (raw == null)
            return "";
        TreeSet<Character> letters = new TreeSet<>();
        for (char c : raw.toUpperCase().toCharArray()) {
            if (Character.isWhitespace(c) || c == ',')
                continue;
            if (c < 'A' || c >= 'A' + optionCount)
                throw new IllegalArgumentException("Réponse « " + c + " » impossible : la question a "
                    + optionCount + " options (A à " + (char) ('A' + optionCount - 1) + ").");
            letters.add(c);
        }
        return letters.stream().map(String::valueOf).collect(Collectors.joining());
    }

    // A whole answer map ({"1":"AC"}) checked against the exam's questions. Unknown question
    // numbers are a 400; blank answers are left out of the map.
    public static Map<String, String> normaliseAll(Map<String, String> answers, List<ExamQuestion> questions) {
        Map<Integer, Integer> optionCounts = new HashMap<>();
        questions.forEach(q -> optionCounts.put(q.getQuestionNo(), q.getOptions().size()));
        Map<String, String> clean = new HashMap<>();
        if (answers == null)
            return clean;
        answers.forEach((no, letters) -> {
            Integer count;
            try {
                count = optionCounts.get(Integer.parseInt(no.strip()));
            }
            catch (NumberFormatException ex) {
                count = null;
            }
            if (count == null)
                throw new IllegalArgumentException("La question « " + no + " » n'existe pas dans ce test.");
            String sorted = normalise(letters, count);
            if (!sorted.isEmpty())
                clean.put(String.valueOf(Integer.parseInt(no.strip())), sorted);
        });
        return clean;
    }
}
