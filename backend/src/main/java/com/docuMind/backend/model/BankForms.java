package com.docuMind.backend.model;

import java.util.List;

import com.docuMind.backend.model.enums.Branch;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// The question bank and the tests generated from it (docs/DESIGN.md D-65)
public final class BankForms {

    private BankForms() {}

    // a theme of the bank: its distinct questions, and how many have a known answer
    public record BankTheme(String themeId, Branch branch, String name, int questions, int answered) {}

    // unclassified: questions with no theme yet (to classify on their test's cards); platform: the
    // platform's bank by branch (D-66), as this formation sees it
    public record BankSummary(int total, int answered, int unclassified, List<BankTheme> themes, List<PlatformBranch> platform) {}

    // a distinct question of a theme: its answer if known, the test it comes from, and how many tests have it
    public record BankQuestion(String context, String stem, List<String> options, String correct, boolean cancelled,
                               String examId, String examTitle, int copies) {}

    // a branch of the platform's bank (D-66): its questions not already in the formation's own bank, and
    // how many have a known answer (the platform's, or the one the formation gave it in a test)
    public record PlatformBranch(Branch branch, int questions, int answered) {}

    // a question of the platform's bank; yours: its answer comes from one of the formation's tests
    public record PlatformQuestionView(String id, String stem, List<String> options, String correct, boolean yours,
                                       String source) {}

    // a page of a branch of the platform's bank
    public record PlatformPage(int total, int page, int size, List<PlatformQuestionView> questions) {}

    // a question of the bank not classified yet (D-65), to classify by hand: the copy kept (its test and
    // number), its answer if known, the label read in its file (a suggestion) and how many tests have it
    public record UnclassifiedQuestion(String examId, String examTitle, int questionNo, String context, String stem,
                                       List<String> options, String correct, boolean cancelled, String topic, int copies) {}

    // a question classified by hand, with every copy of it in the formation's tests
    public record QuestionThemeInput(@NotBlank String examId, @Min(1) int questionNo,
                                     @NotNull(message = "Choisissez la branche.") Branch branch,
                                     @NotBlank(message = "Choisissez le thème.") @Size(max = 80, message = "Un thème fait au plus 80 caractères.") String theme) {}

    // how many copies were classified, and under which theme
    public record QuestionThemeResult(int questions, com.docuMind.backend.model.CourseForms.ThemeView theme) {}

    // "par thème": so many questions of this theme
    public record GeneratePick(@NotBlank String themeId, @Min(1) @Max(200) int count) {}

    // "par thème", from the platform's bank (D-66): so many questions of this branch
    public record PlatformPick(@NotNull(message = "Choisissez la branche.") Branch branch, @Min(1) @Max(200) int count) {}

    // "mélange", per branch: so many questions of this branch, drawn from these of its themes and, if
    // platform, from its part of the platform's bank (D-66), mixed
    public record BranchMix(@NotNull(message = "Choisissez la branche.") Branch branch, List<@NotBlank String> themeIds,
                            boolean platform,
                            @Min(value = 1, message = "Au moins une question par branche.") @Max(200) int count) {}

    // "mélange": a count for each branch chosen, its questions together, in the order given
    public record MixedPick(@NotEmpty(message = "Choisissez au moins une branche.") List<@Valid BranchMix> branches) {}

    // one of picks / platformPicks (per theme, per branch of the platform) or mixed; answeredOnly: only
    // questions whose answer is known (the key is then complete)
    public record GenerateInput(
        @NotBlank(message = "Le titre du test est obligatoire.") @Size(max = 200, message = "Le titre fait au plus 200 caractères.") String title,
        @Valid List<GeneratePick> picks,
        @Valid List<PlatformPick> platformPicks,
        @Valid MixedPick mixed,
        boolean answeredOnly) {}

    // a whole test classified at once (D-65): its questions in this branch, each under its own label
    // from the file, else this theme; overwrite: the ones already classified too
    public record ClassifyInput(@jakarta.validation.constraints.NotNull(message = "Choisissez la branche.") Branch branch,
                                @Size(max = 80) String theme, boolean overwrite) {}
}
