# Exam plan: exams, extracted questions, submissions, practice

Written 2026-11-22. Target design: [DESIGN.md](DESIGN.md) §3–4 (rules 1–11, domain model, §4.1
extraction, §4.2 review, §4.3 screens) and decisions D-30 to D-36.
Status: **awaiting approval**. Nothing is implemented yet; only DESIGN.md, `.gitignore`
(`local-samples/`) and this file changed.

Branch: `exams`, made from `main-clean` (the clean history) plus the frontend Dockerfile fix
committed after it. Same tree as `strip-documind`. One slice step per commit, with the same gate as
the strip-down: backend `./mvnw test` green (now also `contextLoads`, since Docker is available),
frontend build + lint clean. Every step updates this file (and DESIGN.md if a decision changes).

## 0. What the prototype showed (2026-11-22)

The extraction was prototyped in a throwaway script (scratchpad, not committed): PDFBox 2.0.30 text,
the planned prompt, `gpt-4o-mini` at temperature 0 with a strict JSON schema, and the planned checks.
It ran on an **invented** 2-page QCM: 5 questions, 4 or 5 options, labels "A)", "a.", "A -", "A.",
a clinical case shared by Q3–Q4, accents, a header and a footer, one "Réponse : b" line, and one option
written "une hypoxémie (bonne réponse)".

| Check | Result |
|---|---|
| Questions expected / found | 5 / 5, numbered 1..5, first attempt valid (no retry) |
| Options per question | 4, 5, 4, 4, 5: all correct, labels removed, order kept |
| Shared case | attached to Q3 and Q4, as written |
| Wording kept exactly | every stem, option and context found word for word in the source |
| "Réponse : b" line | removed **before** the model (never sent) |
| "(bonne réponse)" | **kept by the model despite the prompt**; removed by the code's mark strip |
| Time / tokens | 9.4 s; 646 tokens in, 398 out (≈ 80 out per question) |

Conclusions built into the plan:
- answers must be removed by code on both sides of the model (D-32);
- a verbatim check is cheap and catches rephrasing, so the review screen flags any text not found word
  for word in the source;
- a 100-question QCM is about 8k output tokens and 1–2 minutes, so the extraction must be async with
  a status the screen polls; it costs well under a cent per exam.

### 0.1 Page images: tested, not adopted (D-37)

Same invented QCM with yellow highlights behind the correct options, four ways:

| Method | Wording | Highlighted answers read | Cost, 2 pages |
|---|---|---|---|
| Text only (`gpt-4o-mini`) | exact | (not visible) | $0.0003 |
| Images only (`gpt-4o-mini`) | **one typo** ("Sècheresse") | Q1 wrong | $0.011 |
| Images + text (`gpt-4o-mini`) | exact | 3 of 5 wrong | $0.011 |
| Images + text (`gpt-4o`) | exact | Q1 wrong | $0.010 |

Decision: text only, then the trainer's review before publishing.

## 1. Evaluation on real QCMs (local-samples/)

`local-samples/` is in `.gitignore` (never committed). **It does not exist yet**: no real QCM was
found in the project. Put the PDFs there and tell me; I run the same extraction once on each
(a manual check, not a test) and fill this table before you approve:

| File | Pages | Questions expected | Found | Options correct | Answer leaked into the output | Text not verbatim | Notes |
|---|---|---|---|---|---|---|---|
| Sample 1 (`local-samples/`, 9 pages, 2026-11-20), through PDFBox | 9 | 25 (printed 1–26, **no 15**) | 25 | 100 of 101: 4 per question as printed; a stray fifth line in printed Q26 (a second "D.") **dropped silently** by the model, caught by the coverage check | none in the text. **The answers are yellow highlights**: invisible to text extraction, visible in the PDF | none | the 1..n rule **failed the file** because of the printed gap; numbering by order fixed it. The section title "1. Loi n° 52.26 …" was correctly not a question. Review warnings the trainer would see: "numérotation : pas de n° 15", "ligne non reprise : n° 26 « D. 30 novembre 2023 »". 37 s, 2.7k tokens in / 2.3k out |

Expected counts come from you or from reading the PDF; nothing from these files is copied into the repo.

### 1.1 What sample 1 changed (decided 2026-11-22: DESIGN.md D-38 to D-40)

Sample 1 is an **answer PDF**: the correct options are highlighted in yellow. The test PDF students
see has no highlights.

- **D-38 (was E-7).** Questions keep the PDF's order, numbered 1..n by the app; the printed number is
  kept as `source_no`; gaps and repeats are review warnings.
- **D-39 (was E-8).** No restriction on the test PDF; a review warning if its options carry highlights.
- **D-40 (was E-9).** A separate upload of the answer PDF fills a draft key from the highlights
  (PDFBox, no AI); the trainer confirms. **Prototype on sample 1: 25/25 questions right** (stem
  highlights ignored; n° 25, without highlights, left empty; the stray second "D." of n° 26 ignored).
- **Coverage check** (slice 2): option lines of the source missing from the output are review
  warnings (sample 1: "ligne non reprise : n° 26 « D. 30 novembre 2023 »").

## 2. Slices

### Slice 1 — backend core

Progress: **1a ✅** schema (V2, checked column by column against Hibernate's DDL) and entities; the
`db`-tagged tests now run against `formation_test`, and `contextLoads` passes against real Postgres
for the first time. **1b ✅** repositories (tenant-scoped, exam row locks for key changes vs grading), `AnswerNormaliser`,
`GradingService`, `RegradeService`, unit tests; deleting a student who has taken a test is refused
(409) until E-2 is decided. **1c ✅** endpoints (`ExamController`, `AnswerKeyController`,
`AttemptController`; services `ExamService`, `AnswerKeyService`, `AttemptService`); the generic
`/api/v1/files` routes now give students course documents only and delete course documents only (an
exam's PDFs are managed through the exam). **1d ✅** `ExamFlowTest` (`@Tag("db")`, 17 tests through HTTP
against `formation_test`: the flow, roles, cross-tenant 404, published-only for students, key and
answer PDF after the student's own grading, practice, the partial unique index, re-grade, key rows
following reordered questions, questions locked, two concurrent first saves, deleting a draft); a
missing upload part is a 400, a too-large upload a 413.

**1a. Migration `V2__exams.sql`** (tenant FKs as in V1):

```sql
create table exam (
  id varchar(255) primary key,
  tenant_id varchar(255) not null references tenant(id),
  title varchar(255) not null,
  qcm_file_id varchar(255) not null references files(id),
  correction_file_id varchar(255) references files(id),
  status varchar(20) not null check (status in ('EXTRACTING','DRAFT','EXTRACTION_FAILED','PUBLISHED')),
  extraction_error text,
  extraction_run varchar(255),           -- id of the current extraction run (stale results are ignored)
  published_at timestamptz,
  key_published_at timestamptz,
  created_by varchar(255) not null,
  created_at timestamptz not null);
create index idx_exam_tenant_status on exam (tenant_id, status);

create table exam_question (
  exam_id varchar(255) not null references exam(id) on delete cascade,
  question_no integer not null check (question_no >= 1),
  source_no integer,                     -- the number printed in the PDF (may skip or repeat)
  context text,
  stem text not null,
  options jsonb not null check (jsonb_array_length(options) between 2 and 6),
  primary key (exam_id, question_no));

create table answer_key (
  exam_id varchar(255) not null references exam(id) on delete cascade,
  question_no integer not null,
  correct_options varchar(6) not null,   -- sorted letters, '' only when cancelled
  cancelled boolean not null,
  primary key (exam_id, question_no),
  check (cancelled or correct_options <> ''));

create table submission (id …, tenant_id …, exam_id … references exam(id), student_id … references users(id),
  answers jsonb not null default '{}', status varchar(16) check (status in ('IN_PROGRESS','GRADED')),
  score integer, total integer, started_at timestamptz not null, graded_at timestamptz,
  unique (exam_id, student_id));
create table practice_attempt ( …same columns, no unique… );
create unique index ux_practice_one_open on practice_attempt (exam_id, student_id) where status = 'IN_PROGRESS';
```

Hibernate validates V2 like V1; the offline DDL check from D5 is repeated.

**1b. Entities and core logic**
- `Exam extends TenantOwned`; `questionCount` is a read-only `@Formula` (count of `exam_question`), not a column (D-34).
- `ExamQuestion` (`@IdClass(exam_id, question_no)`); `options` mapped as
  `@JdbcTypeCode(SqlTypes.JSON) List<String>`.
- `AnswerKey`; `BaseAttempt` (`@MappedSuperclass extends TenantOwned`) with `answers`
  (`@JdbcTypeCode(SqlTypes.JSON) Map<String,String>`); `Submission`, `PracticeAttempt`;
  enums `ExamStatus`, `AttemptStatus`.
- `AnswerNormaliser`: uppercase, dedupe, sort, reject letters beyond the question's options → 400.
- `GradingService.grade(answers, key)`: pure, shared by both attempt kinds.
- `RegradeService`: in the same transaction as a key write while `key_published_at` is set.

**1c. Endpoints** (tenant via `CurrentUser.tenantId()`; another formation's exam → 404; a STUDENT
gets 404 for an exam that isn't PUBLISHED)

| Endpoint | Who | What |
|---|---|---|
| `POST /api/v1/exams` (multipart `title`, `file`) | OWNER, ASSISTANT | stores the PDF as a QCM file. Slice 1: status DRAFT with no questions; slice 2: EXTRACTING + extraction |
| `GET /api/v1/exams` | all members | staff: every exam with its status; student: PUBLISHED ones, with their own submission state |
| `GET /api/v1/exams/{id}` | all members | the exam and its questions (no key) |
| `PUT /api/v1/exams/{id}/questions` | OWNER, ASSISTANT | the whole list `[{from?, context, stem, options}]` in its new order; `from` (the old number) moves the key row with its question; 409 once a submission exists |
| `POST /api/v1/exams/{id}/publish` | OWNER, ASSISTANT | DRAFT → PUBLISHED; needs ≥ 1 valid question |
| `PUT /api/v1/exams/{id}/test-pdf` (multipart `file`) | OWNER, ASSISTANT | before publishing only; re-runs the extraction (slice 2) |
| `DELETE /api/v1/exams/{id}` | OWNER, ASSISTANT | before publishing only (409 otherwise; a published one waits for E-1), with its questions, key and PDFs |
| `PUT /api/v1/exams/{id}/answer-pdf` (multipart `file`) | OWNER, ASSISTANT | the answer PDF, stored as the correction document (kind CORRECTION). Slice 4 adds the draft key from its highlights |
| `GET /api/v1/exams/{id}/test-pdf` | members | inline PDF; staff always; a student if the exam is PUBLISHED |
| `GET /api/v1/exams/{id}/answer-pdf` | members | inline PDF; staff always; a student once their own submission is GRADED (rule 9, 403 before; 404 if not uploaded) |
| `GET /api/v1/exams/{id}/key` | members | staff always; a student once the key is published and their own submission is GRADED |
| `PUT /api/v1/exams/{id}/key` | OWNER, ASSISTANT | `{rows: [{questionNo, correctOptions, cancelled}]}`, the whole key; once published every question needs a row, and the graded attempts are re-graded |
| `POST /api/v1/exams/{id}/key/publish` | OWNER, ASSISTANT | needs the exam PUBLISHED and a row for every question; one-way |
| `GET /api/v1/exams/{id}/submission` | STUDENT | own submission (404 if not started) |
| `PUT /api/v1/exams/{id}/submission/answers` | STUDENT | `{answers: {"1":"AC"}}`, the whole map; creates the submission on first save; 409 once GRADED |
| `POST /api/v1/exams/{id}/submission/grade` | STUDENT | 409 until the key is published; freezes it |
| `POST /api/v1/exams/{id}/practice` | STUDENT | needs a GRADED submission; returns the open attempt if there is one |
| `GET /api/v1/exams/{id}/practice` | STUDENT | own attempts |
| `PUT /api/v1/practice/{attemptId}/answers`, `POST …/grade` | STUDENT (own) | as for the submission |

Autosave is last-write-wins on the whole map. The client sends saves one at a time, debounced, so an
older save never lands after a newer one.

**1d. Tests:** `GradingServiceTest` and `AnswerNormaliserTest` (exact match, blank, cancelled,
`total = 0`, letters beyond a question's options); `RegradeTest`; web-layer `ExamAccessTest`
(roles, cross-tenant 404, a student sees only PUBLISHED, key and correction only after their own
GRADED submission, practice never visible to staff, the one-submission rule); a DB test of the
partial unique index (compose Postgres, like `contextLoads`).

### Slice 2 — extraction, review screen, publish

Progress: **2a ✅ backend** (`QcmText`, `QcmExtractionService` on `extractionExecutor`, V3, `POST
…/extraction`; a failed reading can be replaced by questions entered by hand, which makes the exam
DRAFT; `PUT …/questions` is a 409 while EXTRACTING). The answer PDF's reader (`AnswerPdfKeyReader`,
slice 4's first item) came with it: it finds the exam's own stems and options in the answer PDF's
lines by their text, so no layout rule, and reads Word's yellow shapes and readers' Highlight
annotations; it fills the draft key on upload, or at the end of the reading when the answer PDF came
first. Tests: `QcmTextTest`, `QcmExtractionServiceTest` (mocked `ChatModel`), `AnswerPdfKeyReaderTest`,
`ExamFlowTest` (real PDF → questions → answer PDF → key). **2b ✅** review screen (`ExamEditor`: the cards next to the PDF on a wide screen, a sheet on a phone;
warnings; topics; publish), with the key tab (answer PDF, ticks, cancel, publish) of slice 4.

**2a. `QcmExtractionService`** (`@Async` on its own small executor), started **after** the exam is
committed (`@TransactionalEventListener(AFTER_COMMIT)`):
1. PDFBox text of the QCM, pages in order (`setSortByPosition(true)` if two-column layouts need it).
2. Scan check: fewer than ~100 letters per page on average → `EXTRACTION_FAILED`
   "PDF scanné non pris en charge : exportez le fichier Word en PDF".
3. `AnswerLineFilter`: drops lines like "Réponse(s) :", "Rép. :", "Corrigé :", "Bonne(s) réponse(s) :",
   "Solution :" (kept in a list for the review screen).
4. `ChatModel.call` with `OpenAiChatOptions.builder().model("gpt-4o-mini").temperature(0.0)
   .responseFormat(new ResponseFormat(Type.JSON_SCHEMA, schema))`, the prototype's system prompt
   (exact wording, labels removed, shared context, never answers, ignore headers and footers), and a
   strict schema `{questions: [{no, context|null, stem, options[]}]}`, parsed with Jackson.
5. `AnswerMarkStripper` on stems and options ("(bonne réponse)", "(vrai)", "✓", "✔", trailing "*"),
   also listed for review.
6. `QcmValidator`: 2–6 options, a non-empty stem; questions numbered by order (printed-number gaps are warnings if E-7 is approved). Invalid → one retry, then
   `EXTRACTION_FAILED` with the reason in French ("La question 7 n'a qu'une option", …).
7. `VerbatimChecker`: each stem, option and context must appear in the source (whitespace and
   apostrophes normalised); `CoverageChecker`: each option line of the source must appear in the
   output. Misses are warnings on the review screen, not failures.
8. Saves the questions and sets DRAFT, only if `extraction_run` still matches (a re-run started
   meanwhile wins). A truncated answer (`finish_reason = length`, ≈ 150+ questions) fails with
   "Sujet trop long : découpez-le en plusieurs tests" (page batching only if the real samples need it).

9. **Topic** (D-46): the schema has `topic` per question; the prompt gives the formation's existing
   topics to reuse. Trimmed to 80 characters; never a failure.
10. The warnings (steps 3, 5, 7, numbering gaps, highlights) are stored in `exam.extraction_warnings`
   (jsonb list of French sentences) for the review screen.

**Migration V3:** `exam_question.topic varchar(80)`, `exam.extraction_warnings jsonb`.

`POST /api/v1/exams/{id}/extraction` re-runs it (DRAFT or EXTRACTION_FAILED only; replaces the
questions and deletes any key rows, after a confirmation in the UI).

**2b. Review screen** (`/tests/:id/revue`, OWNER and ASSISTANT): desktop has the PDF (react-pdf, page
by page) on the left and the question cards on the right; mobile has two tabs ("Questions" /
"Sujet"). Per card: edit context, stem and options; add or remove an option; delete; move up and
down; "add a question" between cards. Banners show the extraction warnings (text not verbatim,
removed answer lines and marks, stems mentioning a figure or a diagram, which the original PDF
shows). Saves go through `PUT …/questions`, then **"Publier le test"**. The status is polled every
3 s while EXTRACTING.

**2c. Tests:** extraction unit tests with a **mocked `ChatModel`** and an **invented** sample QCM
(text fixture in `src/test/resources/qcm/`): parsing, validation and retry, answer-line filter, mark
strip, verbatim check, scan detection, stale-run guard. Never a real trainer file in the repo.

### Slice 3 — student tabs, report, progress (D-42 to D-44)

**3a. Backend** ✅ (STUDENT, own attempts only; `AttemptService`, `Reports`):

| Endpoint | What |
|---|---|
| `GET /api/v1/exams/{id}/submission/report` | the graded submission's report: per question context, stem, options, topic, given and correct letters, outcome RIGHT / WRONG / BLANK / CANCELLED (409 before grading) |
| `GET /api/v1/practice/{attemptId}/report` | the same for a graded practice attempt |
| `GET /api/v1/me/progress` | per published exam: the submission (status, score, total, graded at) and the graded practice attempts (count, best, last, every score in order) |
| `POST /api/v1/practice/random` | an open attempt on a random graded exam, not the last one practised when there is a choice; 409 if no exam is graded yet |

**3b. UI** ✅, tabs in the student navigation (a bottom bar on a phone): **Examens**, **Entraînement**,
**Ma progression** (`my-react-app/src/exams/`).

- **Tests list** (`/tests`): published exams with "à faire / en cours / corrigé (score)".
- **Exam screen** (`/tests/:id`): one card per question (context, stem, checkboxes A…), a sticky
  progress bar "12/30 répondues", a question navigator (a sheet with the numbers, answered ones
  filled), "Voir le sujet original" (react-pdf page). Saves happen on each change (debounced) with a
  saved / saving indicator. "Me corriger" stays disabled until the key is published.
- **Result view**: every question with the student's choices and the correct options highlighted;
  cancelled questions shown as such; the score; the correction document.
- **Practice tab**: the graded exams, each with "S'entraîner" (a blank attempt) and its past scores;
  "Au hasard" at the top.
- **Progress tab**: one card per exam (official score, practice best / last / count, a bar trend) and
  the overall average of the official scores.

### Slice 4 — answer PDF and key, results, CSV

- **Key from the answer PDF** (D-40): `AnswerPdfKeyReader` collects the yellow filled shapes with a
  `PDFGraphicsStreamEngine` and the option lines with `PDFTextStripper` (an option is highlighted when
  most of its characters sit on yellow; stems ignored), matches the answer PDF's questions to the
  exam's by `source_no`, then order, and writes a **draft** key (not published). The response lists
  warnings: questions with no highlight, unmatched questions. The test PDF goes through the same
  reader in slice 2 for the "looks like an answer PDF" warning.
- Tests: invented answer PDFs with drawn highlights (one highlighted word in a stem, one question with
  no highlight, one option whose letter is not highlighted).

- **Key entry** (`/tests/:id/corrige`): the same cards, ticking the correct options, "Annuler la
  question"; "Publier le corrigé", with a note that published changes re-grade everyone.
- **Results** (`/tests/:id/resultats`): score per student, "en cours" or "non commencé"; a student's
  answers next to the key; the error rate per question (GRADED submissions only) with the question's
  text, worst first.
- UI ✅ `ExamResults` (`/tests/:id/resultats`), `ReportPage` for a student's copy, `Dashboard`.
- **Dashboard** (`/tableau-de-bord`, D-45): per exam (participation, average, questions worst first
  with % wrong and the most chosen wrong option) and per topic across exams.

Backend ✅ (`ResultsController`, `ResultsService`, `Reports`; tests `ReportsTest`, `ExamFlowTest`):

| Endpoint (OWNER, ASSISTANT) | What |
|---|---|
| `GET /api/v1/exams/{id}/results` | every student of the formation: status, score, total, graded at |
| `GET /api/v1/exams/{id}/results/{studentId}` | that student's submission as a report (answers next to the key) |
| `GET /api/v1/students/{id}/results` | one student across the published exams |
| `GET /api/v1/exams/{id}/analytics` | graded count, student count, average; per question the % wrong, blanks, each option's share, the most chosen wrong answer |
| `GET /api/v1/analytics` | the formation: per exam (participation, average), per topic (% wrong), the worst questions |
| `GET /api/v1/exams/{id}/results.csv` | as below |
- **CSV**: `GET /api/v1/exams/{id}/results.csv` (UTF-8 with BOM for Excel, `;` separator): one row
  per student (name, e-mail, status, score, total, graded at) and one column per question
  (correct / wrong / blank).
- **Tests:** results arithmetic, CSV content, staff only.

### Slice 5 — dev seed

A `dev-seed` Spring profile (`CommandLineRunner`, never active by default) that inserts into the
"Formation de test" an **invented** published exam: its questions, its key (one cancelled question),
a QCM PDF built from the same text, and a graded submission for `student@gmail.com`. No OpenAI call.
Idempotent: it does nothing if the exam already exists.

Progress: **✅** `seed/DevSeed` (the runner, `@Profile("dev-seed")`) and `seed/DemoExam` (the content
and its PDF). "Test de démonstration (dev-seed)": 10 questions on 6 topics (two of them, Glycémie and
Oxygénation, already used by the demo exams), a clinical case shared by questions 5 and 6, 4 or 5
options, multi-answer questions; question 7 is cancelled in the key (two options give the same
pressure in two units); the student's submission is graded 6 / 9 (6 right, 2 wrong, 1 blank).
The formation, its owner and the student must already exist (`app.dev-seed.formation`,
`app.dev-seed.student`, defaults as above): the seed creates no account, and logs why it did nothing
otherwise. Run it with `SPRING_PROFILES_ACTIVE=dev-seed docker compose up -d backend` (compose passes
the variable through, blank by default). Tests: `DemoExamTest` (the content holds together, the PDF
prints it word for word), `DevSeedTest` (`@Tag("db")`: seeded once only, then seen through the
student's and the owner's endpoints; nothing when the formation or the student is missing).

## 3. Housekeeping (small, first commits of slice 1)

- **H1.** ✅ Frontend images on `node:24-alpine` (npm 11, like the Mac). The dev container's npm 10 drops
  the `"peer": true` flags from `package-lock.json` at every start, so the lockfile always shows as
  modified.
- **H2.** `.env` still holds DocuMind's secrets; slice 2 adds real OpenAI usage, so new values first
  (README.md).
- **H3.** The smoke test (`scripts/smoke-test.sh`) gets an exam section once slice 4 is done.

## 4. Risks

1. **Fidelity of the extraction**: rephrasing, merged or split questions, wrong option boundaries.
   Mitigated by the strict schema, temperature 0, validation, the verbatim check and the human review
   before publishing.
2. **Answers leaking**: mitigated on both sides of the model (D-32); the review lists every removal.
   Answers given only by layout (bold, colour, a highlighted cell) are invisible in the text and
   cannot leak.
3. **Layouts**: two columns, tables, figures. Text only in v1; figures are flagged and the original
   PDF is one tap away.
4. **Long exams**: one call up to ~150 questions; beyond that a clear failure, or page batching if
   the real samples need it.
5. **OpenAI cost and time**: about a cent and 1–2 minutes for 100 questions; re-runs are limited by
   the existing rate limiter (a few per minute per user).
6. **Renumbering**: the key moving with its question on reorder is covered by tests; it is impossible
   once a submission exists.
7. **Deleting a student who has submissions** (D-24): the `submission.student_id` FK makes it fail.
   It needs a decision (§5).

## 5. To decide

Decided 2026-11-22: **later** (D-41). The recommendations stay for when they come up.

| # | Question | Recommendation |
|---|---|---|
| E-1 | Deleting an exam | Only while it has no submission (409 otherwise). |
| E-2 | Deleting a student who has submissions (revisits D-24) | Refuse with a clear message; offer "désactiver le compte" later if needed. |
| E-3 | Who publishes the exam and the key | OWNER and ASSISTANT, as in the matrix (Q4). |
| E-4 | Exams longer than ~150 questions | Fail clearly in v1; page batching only if the samples show it is needed. |
| E-5 | Questions that rely on a figure | Text only, flagged on review; the student opens the original PDF. |
| E-6 | Base branch for this work | `exams` from `main-clean` (done). Say if you prefer `strip-documind`. |
