package com.docuMind.backend.services;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.exception.NotFoundException;
import com.docuMind.backend.model.AnswerKey;
import com.docuMind.backend.model.BankForms.BankQuestion;
import com.docuMind.backend.model.BankForms.BankSummary;
import com.docuMind.backend.model.BankForms.BankTheme;
import com.docuMind.backend.model.BankForms.BranchMix;
import com.docuMind.backend.model.BankForms.GenerateInput;
import com.docuMind.backend.model.BankForms.GeneratePick;
import com.docuMind.backend.model.BankForms.QuestionThemeInput;
import com.docuMind.backend.model.BankForms.QuestionThemeResult;
import com.docuMind.backend.model.BankForms.UnclassifiedQuestion;
import com.docuMind.backend.model.BankForms.PlatformBranch;
import com.docuMind.backend.model.BankForms.PlatformPage;
import com.docuMind.backend.model.BankForms.PlatformPick;
import com.docuMind.backend.model.BankForms.PlatformQuestionView;
import com.docuMind.backend.model.CourseForms.ThemeView;
import com.docuMind.backend.model.Exam;
import com.docuMind.backend.model.ExamForms.ExamDetail;
import com.docuMind.backend.model.ExamQuestion;
import com.docuMind.backend.model.FileEntity;
import com.docuMind.backend.model.PlatformQuestion;
import com.docuMind.backend.model.Theme;
import com.docuMind.backend.model.enums.Branch;
import com.docuMind.backend.model.enums.ExamStatus;
import com.docuMind.backend.model.enums.FileKind;
import com.docuMind.backend.repository.AnswerKeyRepository;
import com.docuMind.backend.repository.ExamQuestionRepository;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.PlatformQuestionRepository;
import com.docuMind.backend.security.CurrentUser;

// The question bank (docs/DESIGN.md D-65): every question of the formation's tests (drafts and
// published), one per distinct wording, in its branch and theme, with its answer when a test's key
// has it. Beside it, the platform's bank (D-66): questions given to every formation, by branch, kept
// apart; the formation sees those not already in its own bank, each with the answer it gave it in a
// test, else the platform's. A generated test draws questions at random from chosen themes, and
// from branches of the platform's bank if the trainer wants: a new draft, with its key and a PDF in
// the standard format, that the trainer checks and publishes like any test. The questions drawn
// from the platform stay linked to it, so they never join the formation's own bank.
// OWNER and ASSISTANT (the controller); tenant from CurrentUser.
@Service
public class BankService {

    static final Set<ExamStatus> IN_BANK = Set.of(ExamStatus.DRAFT, ExamStatus.PUBLISHED);
    static final int MAX_QUESTIONS = 200;
    static final int MAX_PAGE = 100;

    private final ExamRepository examRepository;
    private final ExamQuestionRepository questionRepository;
    private final AnswerKeyRepository answerKeyRepository;
    private final PlatformQuestionRepository platformRepository;
    private final ThemeService themeService;
    private final DocumentService documentService;
    private final ExamService examService;
    private final CurrentUser currentUser;

    public BankService(ExamRepository examRepository, ExamQuestionRepository questionRepository,
                       AnswerKeyRepository answerKeyRepository, PlatformQuestionRepository platformRepository,
                       ThemeService themeService, DocumentService documentService, ExamService examService,
                       CurrentUser currentUser) {
        this.examRepository = examRepository;
        this.questionRepository = questionRepository;
        this.answerKeyRepository = answerKeyRepository;
        this.platformRepository = platformRepository;
        this.themeService = themeService;
        this.documentService = documentService;
        this.examService = examService;
        this.currentUser = currentUser;
    }

    // a distinct question of the bank: the copy kept (answered, classified, newest first), its key row
    // (null: no answer known) and how many tests have it
    record Entry(ExamQuestion question, Exam exam, AnswerKey key, int copies) {
        boolean answered() { return key != null && !key.isCancelled() && !key.getCorrectOptions().isEmpty(); }
    }

    // a question of the platform's bank as the formation sees it: its answer (null: unknown), and whether
    // that answer is the formation's own
    record Platform(PlatformQuestion question, String correct, boolean yours) {
        boolean answered() { return correct != null; }
    }

    // a question going into a generated test, from either bank
    record Drawn(String context, String stem, List<String> options, String correct, String themeId, String topic,
                 String platformQuestionId) {}

    @Transactional(readOnly = true)
    public BankSummary summary() {
        List<Entry> entries = entries();
        Map<String, ThemeView> themes = themes(entries);
        Map<String, int[]> counts = new LinkedHashMap<>();
        for (Entry e : entries)
            if (e.question().getThemeId() != null && themes.containsKey(e.question().getThemeId())) {
                int[] c = counts.computeIfAbsent(e.question().getThemeId(), k -> new int[2]);
                c[0]++;
                if (e.answered())
                    c[1]++;
            }
        List<BankTheme> list = counts.entrySet().stream().map(c -> {
            ThemeView t = themes.get(c.getKey());
            return new BankTheme(t.id(), t.branch(), t.name(), c.getValue()[0], c.getValue()[1]);
        }).sorted(Comparator.comparing(BankTheme::branch).thenComparing(BankTheme::name, String.CASE_INSENSITIVE_ORDER)).toList();
        int unclassified = (int) entries.stream().filter(e -> e.question().getThemeId() == null).count();

        Map<Branch, List<Platform>> platform = platform(entries, EnumSet.allOf(Branch.class));
        List<PlatformBranch> branches = Arrays.stream(Branch.values()).map(b -> new PlatformBranch(b, platform.get(b).size(),
            (int) platform.get(b).stream().filter(Platform::answered).count())).toList();
        return new BankSummary(entries.size(), (int) entries.stream().filter(Entry::answered).count(), unclassified, list, branches);
    }

    // a theme's distinct questions, answered ones first
    @Transactional(readOnly = true)
    public List<BankQuestion> questions(String themeId) {
        theme(themeId);
        return entries().stream().filter(e -> themeId.equals(e.question().getThemeId()))
            .sorted(Comparator.comparing((Entry e) -> !e.answered()))
            .map(e -> new BankQuestion(e.question().getContext(), e.question().getStem(), e.question().getOptions(),
                e.answered() ? e.key().getCorrectOptions() : null, e.key() != null && e.key().isCancelled(),
                e.exam().getId(), e.exam().getTitle(), e.copies()))
            .toList();
    }

    // the bank's questions not classified yet (D-65), by test (newest first) then number: classified
    // one by one, by hand
    @Transactional(readOnly = true)
    public List<UnclassifiedQuestion> unclassified() {
        return entries().stream().filter(e -> e.question().getThemeId() == null)
            .sorted(Comparator.comparing((Entry e) -> e.exam().getCreatedAt(), Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(e -> e.exam().getId()).thenComparingInt(e -> e.question().getQuestionNo()))
            .map(e -> new UnclassifiedQuestion(e.exam().getId(), e.exam().getTitle(), e.question().getQuestionNo(),
                e.question().getContext(), e.question().getStem(), e.question().getOptions(),
                e.answered() ? e.key().getCorrectOptions() : null, e.key() != null && e.key().isCancelled(),
                e.question().getTopic(), e.copies()))
            .toList();
    }

    // A question put in a branch and theme by hand (a new theme name creates it), with every copy of it
    // in the formation's tests, since the bank shows it once. Only its classification changes, so even
    // once students started its tests. A question of the platform's bank keeps its branch (D-66)
    @Transactional
    public QuestionThemeResult classifyQuestion(QuestionThemeInput in) {
        String tenantId = currentUser.tenantId();
        examRepository.findByIdAndTenantId(in.examId(), tenantId).orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        ExamQuestion target = questionRepository.findById(new ExamQuestion.Key(in.examId(), in.questionNo()))
            .orElseThrow(() -> new NotFoundException("Cette question n'existe pas."));
        if (target.getPlatformQuestionId() != null)
            throw new IllegalArgumentException("Une question de la banque de la plateforme reste dans sa branche.");
        String wording = wording(target);
        Theme theme = themeService.findOrCreate(in.branch(), in.theme());

        // the tests that have it, locked in a fixed order, then their questions read again
        Set<String> examIds = new java.util.TreeSet<>();
        examIds.add(in.examId());
        questionRepository.findInTenant(tenantId, IN_BANK).stream()
            .filter(q -> q.getPlatformQuestionId() == null && wording(q).equals(wording)).forEach(q -> examIds.add(q.getExamId()));
        int classified = 0;
        for (String examId : examIds) {
            Exam exam = examRepository.lockForWrite(examId, tenantId).orElse(null);
            if (exam == null)
                continue;
            List<ExamQuestion> copies = questionRepository.findByExamIdOrderByQuestionNo(examId).stream()
                .filter(q -> q.getPlatformQuestionId() == null && wording(q).equals(wording)).toList();
            copies.forEach(q -> q.setThemeId(theme.getId()));
            questionRepository.saveAll(copies);
            examService.addQuestionThemes(exam, copies);
            classified += copies.size();
        }
        return new QuestionThemeResult(classified, new ThemeView(theme.getId(), theme.getBranch(), theme.getName()));
    }

    // a page of a branch of the platform's bank, by source then in the file's order; search: words of
    // the question, its options or its source
    @Transactional(readOnly = true)
    public PlatformPage platformQuestions(Branch branch, String search, int page, int size) {
        int pageSize = Math.max(1, Math.min(size, MAX_PAGE));
        String needle = QcmText.norm(search);
        List<Platform> all = platform(entries(), EnumSet.of(branch)).get(branch).stream()
            .filter(p -> needle.isEmpty() || QcmText.wording(p.question().getSource(), p.question().getStem(), p.question().getOptions())
                .contains(needle))
            .toList();
        int from = Math.min(Math.max(page, 0) * pageSize, all.size());
        List<PlatformQuestionView> views = all.subList(from, Math.min(from + pageSize, all.size())).stream()
            .map(p -> new PlatformQuestionView(p.question().getId(), p.question().getStem(), p.question().getOptions(), p.correct(),
                p.yours(), p.question().getSource()))
            .toList();
        return new PlatformPage(all.size(), Math.max(page, 0), pageSize, views);
    }

    // A new draft drawn at random: per theme (and per branch of the platform's bank), each group's
    // questions together in the order of the picks; or mixed from all the themes and branches chosen.
    // Not enough questions is a 400 naming where
    @Transactional
    public ExamDetail generate(GenerateInput in) {
        List<GeneratePick> picks = in.picks() == null ? List.of() : in.picks();
        List<PlatformPick> platformPicks = in.platformPicks() == null ? List.of() : in.platformPicks();
        boolean perTheme = !picks.isEmpty() || !platformPicks.isEmpty();
        if (perTheme == (in.mixed() != null))
            throw new IllegalArgumentException("Choisissez les questions par thème, ou un mélange de thèmes.");
        List<BranchMix> mixes = perTheme ? List.of() : in.mixed().branches();
        if (mixes.stream().map(BranchMix::branch).distinct().count() != mixes.size())
            throw new IllegalArgumentException("Chaque branche une seule fois.");
        for (BranchMix m : mixes)
            if (themeIdsOf(m).isEmpty() && !m.platform())
                throw new IllegalArgumentException("Choisissez au moins un thème en " + label(m.branch()) + ".");
        List<String> themeIds = perTheme ? picks.stream().map(GeneratePick::themeId).toList()
            : mixes.stream().flatMap(m -> themeIdsOf(m).stream()).toList();
        List<Branch> platformBranches = perTheme ? platformPicks.stream().map(PlatformPick::branch).toList()
            : mixes.stream().filter(BranchMix::platform).map(BranchMix::branch).toList();
        if (themeIds.isEmpty() && platformBranches.isEmpty())
            throw new IllegalArgumentException("Choisissez au moins un thème.");
        int total = perTheme ? picks.stream().mapToInt(GeneratePick::count).sum() + platformPicks.stream().mapToInt(PlatformPick::count).sum()
            : mixes.stream().mapToInt(BranchMix::count).sum();
        if (total > MAX_QUESTIONS)
            throw new IllegalArgumentException("Un test généré a au plus " + MAX_QUESTIONS + " questions.");
        Map<String, ThemeView> chosen = new LinkedHashMap<>();
        for (String id : themeIds) {
            if (chosen.containsKey(id))
                throw new IllegalArgumentException("Chaque thème une seule fois.");
            chosen.put(id, theme(id));
        }
        for (BranchMix m : mixes)
            for (String id : themeIdsOf(m))
                if (chosen.get(id).branch() != m.branch())
                    throw new IllegalArgumentException("Le thème « " + chosen.get(id).name() + " » n'est pas en " + label(m.branch()) + ".");
        if (new HashSet<>(platformBranches).size() != platformBranches.size())
            throw new IllegalArgumentException("Chaque branche de la banque de la plateforme une seule fois.");

        List<Entry> entries = entries();
        Map<Branch, List<Platform>> platform = platformBranches.isEmpty() ? Map.of() : platform(entries, EnumSet.copyOf(platformBranches));
        List<Drawn> drawn = perTheme ? perTheme(entries, platform, in, picks, platformPicks, chosen)
            : mixed(entries, platform, in, chosen, mixes);
        Set<Branch> branches = new HashSet<>(platformBranches);
        chosen.values().forEach(t -> branches.add(t.branch()));
        return create(in.title().strip(), drawn, chosen.keySet(), branches, !platformBranches.isEmpty());
    }

    // so many of each theme, then of each branch of the platform's bank, each group together
    private List<Drawn> perTheme(List<Entry> entries, Map<Branch, List<Platform>> platform, GenerateInput in,
                                 List<GeneratePick> picks, List<PlatformPick> platformPicks, Map<String, ThemeView> chosen) {
        List<Drawn> drawn = new ArrayList<>();
        for (GeneratePick p : picks) {
            List<Drawn> pool = entries.stream()
                .filter(e -> p.themeId().equals(e.question().getThemeId()) && (!in.answeredOnly() || e.answered()))
                .map(e -> drawn(e, chosen)).collect(Collectors.toCollection(ArrayList::new));
            if (pool.size() < p.count())
                throw new IllegalArgumentException("Le thème « " + chosen.get(p.themeId()).name() + " » n'a que " + few(pool.size(), in.answeredOnly()) + ".");
            drawn.addAll(draw(pool, p.count()));
        }
        for (PlatformPick p : platformPicks) {
            List<Drawn> pool = platform.get(p.branch()).stream().filter(q -> !in.answeredOnly() || q.answered())
                .map(BankService::drawn).collect(Collectors.toCollection(ArrayList::new));
            if (pool.size() < p.count())
                throw new IllegalArgumentException("La banque de la plateforme (" + label(p.branch()) + ") n'a que "
                    + few(pool.size(), in.answeredOnly()) + ".");
            drawn.addAll(draw(pool, p.count()));
        }
        return drawn;
    }

    // for each branch, so many from its ticked themes (and its part of the platform's bank) together,
    // mixed; each branch's questions together, in the order given
    private List<Drawn> mixed(List<Entry> entries, Map<Branch, List<Platform>> platform, GenerateInput in,
                              Map<String, ThemeView> chosen, List<BranchMix> mixes) {
        List<Drawn> drawn = new ArrayList<>();
        for (BranchMix m : mixes) {
            Set<String> ids = new HashSet<>(themeIdsOf(m));
            List<Drawn> pool = entries.stream()
                .filter(e -> ids.contains(e.question().getThemeId()) && (!in.answeredOnly() || e.answered()))
                .map(e -> drawn(e, chosen)).collect(Collectors.toCollection(ArrayList::new));
            if (m.platform())
                platform.get(m.branch()).stream().filter(q -> !in.answeredOnly() || q.answered()).map(BankService::drawn).forEach(pool::add);
            if (pool.size() < m.count())
                throw new IllegalArgumentException(label(m.branch()) + " : " + (m.platform() ? "cette sélection n'a que " : "ces thèmes n'ont que ")
                    + few(pool.size(), in.answeredOnly()) + ".");
            drawn.addAll(draw(pool, m.count()));
        }
        return drawn;
    }

    private static List<String> themeIdsOf(BranchMix m) {
        return m.themeIds() == null ? List.of() : m.themeIds();
    }

    private static List<Drawn> draw(List<Drawn> pool, int count) {
        Collections.shuffle(pool, ThreadLocalRandom.current());
        return new ArrayList<>(pool.subList(0, count));
    }

    // "3 questions avec leur réponse", "1 question"
    private static String few(int n, boolean answeredOnly) {
        return n + " question" + (n > 1 ? "s" : "") + (answeredOnly ? (n > 1 ? " avec leur réponse" : " avec sa réponse") : "");
    }

    private static Drawn drawn(Entry e, Map<String, ThemeView> chosen) {
        ExamQuestion q = e.question();
        return new Drawn(q.getContext(), q.getStem(), q.getOptions(), e.answered() ? e.key().getCorrectOptions() : null,
            q.getThemeId(), chosen.get(q.getThemeId()).name(), null);
    }

    private static Drawn drawn(Platform p) {
        PlatformQuestion q = p.question();
        return new Drawn(null, q.getStem(), q.getOptions(), p.correct(), null, label(q.getBranch()), q.getId());
    }

    // the branch's name, as the topic of a question drawn from the platform's bank
    static String label(Branch b) {
        return b == Branch.COMMUN ? "Commun" : "Spécialité";
    }

    private ExamDetail create(String title, List<Drawn> drawn, Set<String> themeIds, Set<Branch> branches, boolean withPlatform) {
        String tenantId = currentUser.tenantId();
        List<QcmPdfWriter.Item> items = drawn.stream()
            .map(d -> new QcmPdfWriter.Item(d.topic(), d.context(), d.stem(), d.options(), d.correct(), false)).toList();
        byte[] pdf = QcmPdfWriter.pdf(QcmPdfWriter.lines(title, withPlatform
            ? "Test généré depuis votre banque de questions et celle de la plateforme." : "Test généré depuis la banque de questions.", items));
        FileEntity file = documentService.storeFile(pdf, title + ".pdf", MediaType.APPLICATION_PDF_VALUE, FileKind.QCM);

        Exam exam = new Exam(tenantId, title, file.getId(), ExamStatus.DRAFT, currentUser.userId());
        exam.setBranch(branches.size() == 1 ? branches.iterator().next() : null);
        exam.setThemeIds(new LinkedHashSet<>(themeIds));
        exam.setExtractionWarnings(List.of());
        exam = examRepository.save(exam);

        List<ExamQuestion> questions = new ArrayList<>();
        List<AnswerKey> key = new ArrayList<>();
        for (int i = 0; i < drawn.size(); i++) {
            Drawn d = drawn.get(i);
            ExamQuestion q = new ExamQuestion(exam.getId(), i + 1, i + 1, d.context(), d.stem(), d.options(), d.topic());
            q.setThemeId(d.themeId());
            q.setPlatformQuestionId(d.platformQuestionId());
            questions.add(q);
            if (d.correct() != null)
                key.add(new AnswerKey(exam.getId(), i + 1, d.correct(), false));
        }
        questionRepository.saveAll(questions);
        answerKeyRepository.saveAll(key);
        return examService.get(exam.getId());
    }

    // the platform's bank in these branches, as the formation sees it: minus the questions already in its
    // own bank, each with the answer the formation gave it in its newest test, else the platform's
    private Map<Branch, List<Platform>> platform(List<Entry> entries, Set<Branch> branches) {
        Set<String> own = entries.stream().map(e -> wording(e.question())).collect(Collectors.toSet());
        Map<String, String> yours = new HashMap<>();
        questionRepository.findPlatformAnswers(currentUser.tenantId(), IN_BANK).stream()
            .sorted(Comparator.comparing((Object[] r) -> (java.time.Instant) r[2], Comparator.nullsLast(Comparator.reverseOrder())))
            .forEach(r -> yours.putIfAbsent((String) r[0], (String) r[1]));
        Map<Branch, List<Platform>> out = new EnumMap<>(Branch.class);
        for (Branch b : branches)
            out.put(b, platformRepository.findByBranch(b).stream()
                .filter(q -> !own.contains(QcmText.wording(null, q.getStem(), q.getOptions())))
                .sorted(Comparator.comparing(PlatformQuestion::getSource, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(PlatformQuestion::getCreatedAt))
                .map(q -> yours.containsKey(q.getId()) ? new Platform(q, yours.get(q.getId()), true)
                    : new Platform(q, q.getCorrectOptions(), false))
                .toList());
        return out;
    }

    // ---- helpers ----

    // the bank: the formation's questions grouped by their wording (case, spaces and apostrophes aside)
    private List<Entry> entries() {
        String tenantId = currentUser.tenantId();
        Map<String, Exam> exams = examRepository.findByTenantIdOrderByCreatedAtDesc(tenantId).stream()
            .filter(e -> IN_BANK.contains(e.getStatus())).collect(Collectors.toMap(Exam::getId, Function.identity()));
        if (exams.isEmpty())
            return List.of();
        Map<String, AnswerKey> keys = new HashMap<>();
        answerKeyRepository.findByExamIdIn(exams.keySet()).forEach(k -> keys.put(k.getExamId() + "#" + k.getQuestionNo(), k));
        Map<String, List<Entry>> byWording = new LinkedHashMap<>();
        for (ExamQuestion q : questionRepository.findInTenant(tenantId, IN_BANK)) {
            Exam exam = exams.get(q.getExamId());
            if (exam == null || q.getPlatformQuestionId() != null)
                continue;   // a question drawn from the platform's bank stays in that bank (D-66)
            byWording.computeIfAbsent(wording(q), k -> new ArrayList<>())
                .add(new Entry(q, exam, keys.get(q.getExamId() + "#" + q.getQuestionNo()), 1));
        }
        Comparator<Entry> best = Comparator.comparing((Entry e) -> !e.answered())
            .thenComparing(e -> e.question().getThemeId() == null)
            .thenComparing(e -> e.exam().getCreatedAt(), Comparator.nullsLast(Comparator.reverseOrder()));
        return byWording.values().stream().map(copies -> {
            Entry kept = copies.stream().min(best).orElseThrow();
            return new Entry(kept.question(), kept.exam(), kept.key(), copies.size());
        }).toList();
    }

    private static String wording(ExamQuestion q) {
        return QcmText.wording(q.getContext(), q.getStem(), q.getOptions());
    }

    private Map<String, ThemeView> themes(List<Entry> entries) {
        Map<String, ThemeView> out = new HashMap<>();
        themeService.views(entries.stream().map(e -> e.question().getThemeId()).filter(java.util.Objects::nonNull)
            .collect(Collectors.toSet())).forEach(t -> out.put(t.id(), t));
        return out;
    }

    // a theme of the caller's formation (404 otherwise)
    private ThemeView theme(String themeId) {
        List<ThemeView> found = themeService.views(List.of(themeId));
        if (found.isEmpty())
            throw new NotFoundException("Ce thème n'existe pas.");
        return found.get(0);
    }
}
