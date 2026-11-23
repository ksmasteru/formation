package com.docuMind.backend.services;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.docuMind.backend.model.AnswerKey;
import com.docuMind.backend.model.ExamQuestion;
import com.docuMind.backend.model.ResultForms.Outcome;
import com.docuMind.backend.model.ResultForms.QuestionStat;
import com.docuMind.backend.model.ResultForms.ReportRow;
import com.docuMind.backend.model.ResultForms.TopicStat;

// The arithmetic of reports and of the dashboard, pure (docs/DESIGN.md rules 4, 6, 8; D-47). Grading
// rules as GradingService: exact match, blank = wrong, cancelled questions left out.
public final class Reports {

    private Reports() {}

    public static final String NO_TOPIC = "Sans thème";

    public static Outcome outcome(String given, AnswerKey key) {
        if (key == null)
            return null;
        if (key.isCancelled())
            return Outcome.CANCELLED;
        if (given == null || given.isEmpty())
            return Outcome.BLANK;
        return key.getCorrectOptions().equals(GradingService.sorted(given)) ? Outcome.RIGHT : Outcome.WRONG;
    }

    public static List<ReportRow> rows(List<ExamQuestion> questions, List<AnswerKey> key, Map<String, String> answers) {
        Map<Integer, AnswerKey> byNo = byNo(key);
        List<ReportRow> rows = new ArrayList<>();
        for (ExamQuestion q : questions) {
            AnswerKey k = byNo.get(q.getQuestionNo());
            String given = answers == null ? "" : answers.getOrDefault(String.valueOf(q.getQuestionNo()), "");
            rows.add(new ReportRow(q.getQuestionNo(), q.getSourceNo(), q.getContext(), q.getStem(), q.getOptions(),
                q.getTopic(), given, k == null ? null : k.getCorrectOptions(), outcome(given, k)));
        }
        return rows;
    }

    public static int count(List<ReportRow> rows, Outcome outcome) {
        return (int) rows.stream().filter(r -> r.outcome() == outcome).count();
    }

    // per question, over the graded answer maps; worst first (by wrong rate, then number)
    public static List<QuestionStat> questionStats(List<ExamQuestion> questions, List<AnswerKey> key,
                                                   Collection<Map<String, String>> graded) {
        Map<Integer, AnswerKey> byNo = byNo(key);
        List<QuestionStat> stats = new ArrayList<>();
        for (ExamQuestion q : questions) {
            AnswerKey k = byNo.get(q.getQuestionNo());
            Map<String, Integer> choices = new LinkedHashMap<>();
            for (int i = 0; i < q.getOptions().size(); i++)
                choices.put(String.valueOf((char) ('A' + i)), 0);
            Map<String, Integer> wrongAnswers = new TreeMap<>();
            int right = 0, wrong = 0, blank = 0;
            for (Map<String, String> answers : graded) {
                String given = answers.getOrDefault(String.valueOf(q.getQuestionNo()), "");
                for (char c : given.toCharArray())
                    choices.merge(String.valueOf(c), 1, Integer::sum);
                Outcome o = outcome(given, k);
                if (o == Outcome.RIGHT) right++;
                else if (o == Outcome.BLANK) blank++;
                else if (o == Outcome.WRONG) {
                    wrong++;
                    wrongAnswers.merge(GradingService.sorted(given), 1, Integer::sum);
                }
            }
            boolean cancelled = k != null && k.isCancelled();
            int counted = right + wrong + blank;
            Map.Entry<String, Integer> top = wrongAnswers.entrySet().stream()
                .max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
                .orElse(null);
            stats.add(new QuestionStat(q.getQuestionNo(), q.getSourceNo(), q.getStem(), q.getTopic(),
                k == null ? null : k.getCorrectOptions(), cancelled, graded.size(), right, wrong, blank,
                cancelled || counted == 0 ? null : (wrong + blank) / (double) counted, choices,
                top == null ? null : top.getKey(), top == null ? 0 : top.getValue()));
        }
        stats.sort(Comparator.comparing((QuestionStat s) -> s.wrongRate() == null ? -1 : s.wrongRate()).reversed()
            .thenComparingInt(QuestionStat::no));
        return stats;
    }

    // per topic, adding up question stats (of one exam or several); worst first
    public static List<TopicStat> topics(Collection<QuestionStat> stats) {
        Map<String, int[]> byTopic = new HashMap<>();   // topic -> {questions, answers, wrong}
        for (QuestionStat s : stats) {
            if (s.cancelled() || s.wrongRate() == null)
                continue;
            int[] t = byTopic.computeIfAbsent(s.topic() == null ? NO_TOPIC : s.topic(), x -> new int[3]);
            t[0]++;
            t[1] += s.right() + s.wrong() + s.blank();
            t[2] += s.wrong() + s.blank();
        }
        List<TopicStat> out = new ArrayList<>();
        byTopic.forEach((topic, t) -> out.add(new TopicStat(topic, t[0], t[1], t[2], t[1] == 0 ? null : t[2] / (double) t[1])));
        out.sort(Comparator.comparing((TopicStat t) -> t.wrongRate() == null ? -1 : t.wrongRate()).reversed()
            .thenComparing(TopicStat::topic));
        return out;
    }

    // the mean of score / total, over the attempts with total > 0; null if none
    public static Double averagePercent(Collection<int[]> scores) {
        double sum = 0;
        int n = 0;
        for (int[] s : scores)
            if (s[1] > 0) {
                sum += 100.0 * s[0] / s[1];
                n++;
            }
        return n == 0 ? null : Math.round(sum / n * 10) / 10.0;
    }

    private static Map<Integer, AnswerKey> byNo(List<AnswerKey> key) {
        Map<Integer, AnswerKey> byNo = new HashMap<>();
        key.forEach(k -> byNo.put(k.getQuestionNo(), k));
        return byNo;
    }
}
