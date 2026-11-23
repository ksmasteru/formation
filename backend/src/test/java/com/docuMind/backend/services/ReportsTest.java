package com.docuMind.backend.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.docuMind.backend.model.AnswerKey;
import com.docuMind.backend.model.ExamQuestion;
import com.docuMind.backend.model.ResultForms.Outcome;
import com.docuMind.backend.model.ResultForms.QuestionStat;
import com.docuMind.backend.model.ResultForms.ReportRow;
import com.docuMind.backend.model.ResultForms.TopicStat;

// The arithmetic of reports and of the dashboard
class ReportsTest {

    static final List<ExamQuestion> QUESTIONS = List.of(
        new ExamQuestion("e", 1, 1, null, "Q1 ?", List.of("a", "b", "c"), "Cardiologie"),
        new ExamQuestion("e", 2, 2, null, "Q2 ?", List.of("a", "b", "c", "d"), "Pharmacologie"),
        new ExamQuestion("e", 3, 3, null, "Q3 ?", List.of("a", "b"), "Cardiologie"),
        new ExamQuestion("e", 4, 4, null, "Q4 ?", List.of("a", "b"), null));
    static final List<AnswerKey> KEY = List.of(
        new AnswerKey("e", 1, "A", false), new AnswerKey("e", 2, "BD", false),
        new AnswerKey("e", 3, "", true), new AnswerKey("e", 4, "B", false));

    @Test
    void aReportMarksEachQuestion() {
        List<ReportRow> rows = Reports.rows(QUESTIONS, KEY, Map.of("1", "A", "2", "B", "3", "A"));
        assertThat(rows).extracting(ReportRow::outcome)
            .containsExactly(Outcome.RIGHT, Outcome.WRONG, Outcome.CANCELLED, Outcome.BLANK);
        assertThat(rows.get(1).correct()).isEqualTo("BD");
        assertThat(rows.get(3).given()).isEmpty();
        // no key row yet: no outcome
        assertThat(Reports.rows(QUESTIONS, List.of(), Map.of("1", "A")).get(0).outcome()).isNull();
    }

    @Test
    void theDashboardCountsWrongAndBlankAnswersAsMistakes() {
        List<QuestionStat> stats = Reports.questionStats(QUESTIONS, KEY, List.of(
            Map.of("1", "A", "2", "BD", "4", "B"),
            Map.of("1", "B", "2", "B", "4", "A"),
            Map.of("1", "C", "2", "B"),
            Map.of("2", "BD", "4", "B")));
        QuestionStat q1 = stats.stream().filter(s -> s.no() == 1).findFirst().orElseThrow();
        assertThat(q1.right()).isEqualTo(1);
        assertThat(q1.wrong()).isEqualTo(2);
        assertThat(q1.blank()).isEqualTo(1);
        assertThat(q1.wrongRate()).isEqualTo(0.75);
        assertThat(q1.choices()).isEqualTo(Map.of("A", 1, "B", 1, "C", 1));
        QuestionStat q2 = stats.stream().filter(s -> s.no() == 2).findFirst().orElseThrow();
        assertThat(q2.topWrongAnswer()).isEqualTo("B");
        assertThat(q2.topWrongCount()).isEqualTo(2);
        // worst first; the cancelled question has no rate and comes last
        assertThat(stats).extracting(QuestionStat::no).containsExactly(1, 2, 4, 3);
        assertThat(stats.get(3).wrongRate()).isNull();

        List<TopicStat> topics = Reports.topics(stats);
        assertThat(topics).extracting(TopicStat::topic).containsExactly("Cardiologie", "Pharmacologie", Reports.NO_TOPIC);
        assertThat(topics.get(0).questions()).isEqualTo(1);   // Q3 is cancelled
        assertThat(topics.get(0).wrongRate()).isEqualTo(0.75);
    }

    @Test
    void theAverageLeavesOutEmptyTotals() {
        assertThat(Reports.averagePercent(List.of(new int[] { 3, 4 }, new int[] { 1, 2 }, new int[] { 0, 0 }))).isEqualTo(62.5);
        assertThat(Reports.averagePercent(List.of())).isNull();
    }
}
