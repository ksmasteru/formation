# formation-app — Design

Target design of the app. **Read this before building any feature.**

Status (2026-11-29): approved and built: tenants, roles, members, login links, course documents,
the Q&A ([REFACTOR_PLAN.md](REFACTOR_PLAN.md)) and the exams ([EXAM_PLAN.md](EXAM_PLAN.md), slices
1 to 6), as described in [ARCHITECTURE.md](ARCHITECTURE.md).
If you change a decision, update this file and its Decisions log in the same commit.

---

## 1. Product

A multi-tenant exam-prep platform for Moroccan nursing exam trainings ("formations").
A trainer runs a formation with about 100 students. They share course documents and multiple-choice
tests (QCM). The trainer uploads one PDF per test, ideally in the standard format: the questions,
then a RÉPONSES section. The app reads the questions and the key from it, the trainer checks them;
students answer each question in the app (its text and checkboxes), never see the PDF, and are graded
against the key.

One formation = one tenant. The UI is in French; it says "Formation" and "Test".
The code says `tenant` and `Exam`.

## 2. Roles

| Role | Who | Scope |
|---|---|---|
| `SUPER_ADMIN` | The platform owner | Platform only. Creates formations, assigns their owner. Never acts inside a formation. |
| `OWNER` | The trainer | One formation. Manages members and assistants, documents, exams, answer keys. |
| `ASSISTANT` | Helps the trainer | One formation. Course documents, exams, corrections, answer keys, results. |
| `STUDENT` | A trainee | One formation. Reads documents, takes exams, practices, sees only their own results. |

### Permission matrix

| Action | SUPER_ADMIN | OWNER | ASSISTANT | STUDENT |
|---|:-:|:-:|:-:|:-:|
| Create a formation, assign its owner | ✓ | | | |
| Create a student account, assigned to a formation (so to its trainer) | ✓ | | | |
| Create assistants; a member's login link, password reset, removal | | ✓ | | |
| Upload / delete course documents | | ✓ | ✓ | |
| Read course documents | | ✓ | ✓ | ✓ |
| Upload / delete courses (PDF, by branch and theme), tag tests with themes | | ✓ | ✓ | |
| The question bank; generate a test from it | | ✓ | ✓ | |
| List and download courses (no viewer) | | ✓ | ✓ | ✓ |
| In-app notifications (own only) | | ✓ | ✓ | ✓ |
| Write / delete announcements to the formation | | ✓ | ✓ | |
| Read announcements | | ✓ | ✓ | ✓ |
| Ask the Q&A (the assistant) | | ✓ | ✓ | (hidden, D-55) |
| Upload / delete an exam and its correction | | ✓ | ✓ | |
| A test from photos read by Gemini with the Drive documents ("Vérifier avec Google", D-73) | | ✓ | ✓ | |
| The same with Gemini's Neon model ("Vérifier avec Gemini Neon", D-75) | | ✓ | ✓ | |
| Sync the platform's Google Drive reference documents (`POST /api/rag/sync-drive`, D-73) | ✓ | ✓ | | |
| Review and edit the extracted questions, re-run the extraction, publish the exam | | ✓ | ✓ | |
| Enter, publish and edit the answer key (incl. cancelling a question) | | ✓ | ✓ | |
| See exams | | all | all | PUBLISHED only |
| See submissions (scores, each student's answers once **sent**, error rate per question with its text, CSV) | | ✓ | ✓ | own only |
| Students tab: each student's tests, scores and sent copies (D-58) | | ✓ | ✓ | |
| Dashboard: where students fail (per question, per topic) | | ✓ | ✓ | |
| See own progress (score per exam, practice history) | | | | ✓ |
| Download own graded report as a PDF (made by the app, D-67) | | | | ✓ |
| Take an exam (submission), practice | | | | ✓ |
| See practice attempts | | | | own only |
| See the answer key | | ✓ (always) | ✓ (always) | once own submission is GRADED (in the report); one question at a time once it is published ("Corriger", D-69) |
| Open an exam's PDFs (the test PDF, a highlighted answer PDF) | | ✓ | ✓ | never (D-51) |

### 2.1 Accounts and onboarding

- Public sign-up is closed. SUPER_ADMIN creates a formation together with its OWNER account.
- The SUPER_ADMIN creates the students' accounts, each one assigned to a formation (so to its
  owner); the OWNER creates the assistants' accounts (D-54). The OWNER still manages every member of
  the formation: names, passwords, login links, removal.
- **Login links** let the OWNER onboard a student without sending a password. The links are sent
  over WhatsApp and get forwarded, so:
  - one link per student (creating a new one revokes the previous one);
  - single-use: it stops working once it has signed the student in;
  - it expires 72 hours after creation;
  - signing in with a link forces the student to set a password before doing anything else.

## 3. Product rules

1. The trainer (or an assistant) uploads an exam: **one file** (its title comes last, D-72), a PDF or a Word file
   (.docx, D-53), ideally in the **standard format** (§4.1.1): the questions, then a `RÉPONSES`
   section (OCR of scanned PDFs comes later). The app **reads the questions and the answers** in the
   background (§4.1): by code for the standard format, by the AI for any other layout. The exam is
   `EXTRACTING`, then `DRAFT`, or `EXTRACTION_FAILED` with a readable reason. The trainer **checks
   each question with its answer** next to the original PDF, corrects any mistake, ticks "J'ai
   vérifié" and **publishes** the exam (§4.2). **Students only see `PUBLISHED` exams**; a published
   exam stays available.
2. **Submission** = a student's FIRST attempt at an exam. Exactly one per student per exam.
   The student answers **each question as rendered in the app**: its context (a shared case), its
   stem, and one checkbox per option, lettered A, B, C… in order (several options allowed per
   question). Every change autosaves. At the end of the exam, **"Envoyer mes réponses"** (D-57)
   freezes the submission (`SUBMITTED`) and only then does the trainer see it. Students never get the
   PDF (D-51): it may hold the answers, and the app shows every question.
3. The **draft key** comes from the PDF's `RÉPONSES` section. Without one, from an **answer PDF**
   uploaded apart (the same QCM with the correct options highlighted in yellow, §4.4), or from such
   highlights in the uploaded PDF itself, or it is ticked by hand (D-50). The trainer checks it on the
   question cards (ticks, unticks, marks a question cancelled) and publishes it, as a step of its
   own after the exam, so they choose when students can be graded. A student sees the key **only
   once it is published AND their own submission is GRADED** (otherwise they could copy the key
   into their official submission), in their report. **Revised by D-69**: once the key is published,
   "Corriger" shows one question's answer during the exam, and that question is then locked.
4. A sent submission is **graded** at once if the key is published, else as soon as the trainer
   publishes it (D-57); the student then sees the **report**: the score, then every question with the
   student's choices and the correct ones, marked right, wrong, blank or cancelled (a filter shows the
   mistakes only). The submission score is the student's official score. The exam then moves to the
   practice tab. A submission goes `IN_PROGRESS → SUBMITTED → GRADED`.
5. **PracticeAttempt** = unlimited retakes, available only once the student's submission is GRADED.
   Each attempt starts blank, autosaves, and is graded with "Grade me", which shows the same report.
   The student picks the exam to practise, or taps **"Au hasard"**: the app picks one of their graded
   exams at random (not the one just practised when there is a choice). **"S'entraîner sur mes
   erreurs"** gives an attempt on only the questions wrong or blank in their latest correction (D-68).
   Before grading, a **"Corriger"** button on each question card shows that question's answer and
   locks it (D-69), as in the exam.
   Only the student sees their practice attempts; the trainer never does, and they never count in the
   trainer's figures.
6. Grading is all-or-nothing. A question is correct only if the selected options exactly match the key.
   Blank = wrong. Cancelled questions are left out.
   `score = correct count`, `total = question_count − cancelled count`.
   If every question is cancelled (`total = 0`), the UI shows "—" instead of a score.
7. If the key changes after publication (a fix or a cancellation), every graded submission and practice
   attempt of that exam is re-graded automatically.
8. The trainer and assistants see submissions only: score per student, "sent" (waiting for the key),
   "in progress" (started, not sent: no answers shown) or "not attempted"; **each student's answers**
   next to the key once the student has sent them (D-57), from a test's results or from the
   **Students** tab (each student's tests, D-58); the error rate
   per question, computed over GRADED submissions only and **shown with the question's text** and the
   most chosen wrong option; a CSV export. A **dashboard** shows where students fail: per exam
   (participation, average, questions worst first: "60 % des étudiants se sont trompés") and per
   topic across the formation's exams, so the trainer knows which lessons to reinforce.
9. OWNER and ASSISTANT can always open the exam's PDFs. A student never opens them: once graded,
   their report shows the correct answers (D-51).
10. Changing an exam:
    - before publishing: everything (questions, QCM file, re-run the extraction);
    - after publishing, until the first submission exists: the questions can still be edited by hand;
    - **once any submission exists, the questions (and the QCM file) are locked**. A wrong question
      is then handled by **cancelling it in the key** (rule 7 re-grades);
    - publishing the exam and publishing the key are one-way (no unpublish). The key itself stays
      editable (rule 7).
11. AI-generated QCMs come later.
12. **Student tabs:** "Examens" (published exams not graded yet: à faire, en cours (to send), sent
    and waiting for the key), "Entraînement" (the exams they were graded on:
    pick one or "Au hasard"), "Ma progression" (official score per exam, practice attempts with their
    count, best and last score, and the trend). A published exam is assigned to every student of the
    formation (no per-student assignment).

## 4. Domain model (to implement in the next task)

Naming:
- The entity is `Exam`, not `Test`, to avoid clashing with JUnit's `@Test`. The UI can still say "Test".
- Option sets are stored as **sorted letter strings** (`"AC"`), so exact-match grading is plain string
  equality. Normalise on every write: uppercase, remove duplicates, sort, **reject letters beyond that
  question's number of options** (`options.size()`: A–D for 4 options, A–E for 5…). A missing key or
  `""` means blank.

```
Exam(id, tenant_id, title, qcm_file_id, status, extraction_error?,
     correction_file_id?, published_at?, key_published_at?, created_by, created_at)
  status: EXTRACTING | DRAFT | EXTRACTION_FAILED | PUBLISHED
  question_count = number of ExamQuestions (computed, not stored)

ExamQuestion(exam_id, question_no, context?, stem, options jsonb ["texte A", "texte B", …])
  PK (exam_id, question_no)

AnswerKey(exam_id, question_no, correct_options "AC", cancelled boolean)
  PK (exam_id, question_no)

Submission(id, tenant_id, exam_id, student_id, answers jsonb {"1":"AC"},
           status IN_PROGRESS|GRADED, score, total, started_at, graded_at)
  UNIQUE (exam_id, student_id)

PracticeAttempt(id, tenant_id, exam_id, student_id, answers jsonb,
                status IN_PROGRESS|GRADED, score, total, started_at, graded_at,
                question_nos jsonb)                   -- null = the whole exam; else my mistakes (D-68)
  at most one IN_PROGRESS per (exam_id, student_id, question_nos is not null)   -- partial unique index
```

`ExamQuestion` also keeps `source_no`: the number printed in the PDF (may skip or repeat). The app's
`question_no` follows the PDF's order, 1..n.

Column notes (types follow the existing codebase, see §5.5):
- `id`, `tenant_id`, `exam_id`, `student_id`, `created_by`, `*_file_id`: varchar UUID strings, like every id today.
- There is no `option_count` any more: each question has its own `options` (2 to 6, usually 4 or 5),
  lettered A, B, C… by their order.
- `question_no` runs from 1 to `question_count` with no gaps. `ExamQuestion` and `AnswerKey` share it:
  when questions are added, deleted or reordered (only before the first submission), the key rows are
  renumbered with them, in the same transaction.
- `correct_options`: at least one letter, within that question's options, unless `cancelled = true`.
  Publishing the key requires a row for every question.
- `score` and `total` are null while `status = IN_PROGRESS`.
- `qcm_file_id` points to a `files` row of kind `QCM`, and `correction_file_id` to one of kind `CORRECTION` (§5.2).
- Partial unique index (raw SQL in a Flyway migration; JPA annotations cannot express it):
  `CREATE UNIQUE INDEX ux_practice_one_open ON practice_attempt (exam_id, student_id) WHERE status = 'IN_PROGRESS';`
- Creating a PracticeAttempt requires the student's Submission for that exam to be `GRADED`.

Code shape:
- `BaseAttempt` (`@MappedSuperclass`, extends `TenantOwned`) holds the shared fields of Submission and
  PracticeAttempt: id, tenant_id, exam_id, student_id, answers, status, score, total, started_at, graded_at.
- One `GradingService.grade(answers, key)` serves both. It is a pure function:
  ```
  total = count(key where !cancelled)
  score = count(key where !cancelled && normalise(answers[q]) == correct_options)
  ```
- Status moves one way only: `IN_PROGRESS → GRADED`. A GRADED attempt is frozen; autosave rejects it.
- Re-grade (rule 7): whenever any `AnswerKey` row of an exam is written while `key_published_at` is set,
  recompute `score` and `total` for every GRADED Submission and PracticeAttempt of that exam, in the
  same transaction. IN_PROGRESS attempts are not touched; they are graded with the current key later.
- `qcm_file_id` and `correction_file_id` reference the existing file entity (§5.2), so the upload
  pipeline is reused.
- Every new table follows the tenant-isolation pattern (§5.1). `exam_question` and `answer_key` have no
  `tenant_id`: they are reached only through an `Exam` loaded with the tenant filter.

**Topic** (`exam_question.topic`, optional, ≤ 80 characters): the area a question tests
("Cardiologie", "Pharmacologie"…). The extraction proposes one per question, reusing the formation's
existing topics when one fits; the trainer corrects it on the review screen. It feeds the dashboard's
per-topic view. It is metadata, not wording: the "exact wording" rule doesn't apply to it.

**Reports, progress and analytics are computed on read** from the attempts and the key; no table
stores them. A re-grade (rule 7) therefore keeps them right with nothing else to update, and the
sizes are small (a formation: tens of students, tens of exams).

### 4.1 Question extraction (async, like ingestion)

1. **Text:** PDFBox reads the QCM PDF directly (never from RAG chunks; QCM files are still never
   embedded). Lines repeated at the top or bottom of the pages (headers, footers) and page numbers
   are dropped, and the text is cut at the `RÉPONSES` heading: what follows is the key's source and
   never reaches the model.
   - **Standard format first (D-48):** `QcmFormat` reads the questions by code, with no AI call
     (§4.1.1). If anything doesn't fit, the steps below read them with the model instead (D-49), and
     the review's first warning says so and names what didn't fit.
2. **Scanned PDF:** if the PDF has almost no text, the exam fails with
   "PDF scanné non pris en charge : exportez le fichier Word en PDF". OCR comes later.
3. **Structure:** the existing Spring AI chat model (`gpt-4o-mini`) turns the text into JSON with a
   strict schema (structured output):
   `[{ "no": 1, "context": "optional case text shared by several questions", "stem": "...", "options": ["...", "..."] }]`
   - the source wording is kept **exactly**: no rephrasing, no corrections;
   - options are lettered by their order (A, B, C…); their number can differ between questions.
4. **Never any answer in the output.** The model is told so, but that is not enough (the prototype
   kept "(bonne réponse)" on an option). So it is also enforced in code: answer lines
   ("Réponse : …", "Corrigé : …") are removed from the text **before** it reaches the model, and known
   answer marks ("(bonne réponse)", "✓", trailing "*"…) are stripped from the output. Whatever was
   removed is shown on the review screen.
5. **Validation:** questions kept in the PDF's order and numbered 1..n by the app (the printed number is
   kept as `source_no`; a gap or a repeat in it is a review warning), 2–6 options per question, a
   non-empty stem. Invalid
   output is retried once; still invalid → `EXTRACTION_FAILED` with a readable reason (in French).
   Text that cannot be found word for word in the source, and option lines of the source missing from
   the output, are not failures: they are flagged on the review screen. Yellow highlights found on the
   test PDF's options, with no `RÉPONSES` section, fill the draft key (D-50).

#### 4.1.1 The standard format (D-48)

```
Bloc II — Cardiologie                        optional: a section title ("Partie", "Chapitre"…) is a topic
Thème : Cardiologie                          optional, for the questions that follow
1- La fréquence cardiaque normale … :        "1." and "1)" too; the numbers go up
a) 40 à 50 par minute                        a) to f), in order, 2 to 6; long lines may wrap
b) 60 à 100 par minute
Cas clinique (questions 2 et 3) : …          a shared case ("questions 2 à 4" too)
2- …
RÉPONSES                                     the heading alone on its line ("Corrigé", "Tableau des
                                             bonnes réponses" too)
1 : b
2 : a, c                                     several correct options
4 : annulée                                  a cancelled question
```

Lines before question 1 (title, instructions) are ignored, and so are the headers, footers and page
numbers repeated at the page edges. No tables or columns in a PDF (their text comes out in an
unpredictable order); in a Word file the `RÉPONSES` section may be a two-column table (n°, answers),
since a table row reads as one line, and Word's automatic numbering ("1.", "a)") counts as typed.
The answers are matched to the questions by their printed number. A letter the question doesn't have,
an unknown number or a question without its line is a review warning, never a guess; an answers
section in another layout (the first real sample has a three-column table "Question 01 / Réponse :
B") gives one warning and an empty key to tick by hand. A long exam has no length limit on this
path.

### 4.2 Review and publishing

- OWNER / ASSISTANT review screen (D-52): one card per question next to the original PDF
  (react-pdf), with the question's text and options **and its answer** (the correct options ticked),
  "Annuler la question", its status (answer, no answer, cancelled) and what the reading flagged about
  it. They can edit the stem, the context and the options; tick the correct ones; add or remove an
  option; add, delete or reorder a question (its answer moves with it); re-run the extraction
  (while the exam is not published). One "Enregistrer" saves the questions and the key.
- Above the cards, **"Réponses"** lists the key at a glance, one line per question ("1) a, b, c",
  "sans réponse", "annulée"), to check against the trainer's own answers from a phone;
  **"Réviser les réponses"** turns each line into its letters to tap, and a tap on the number shows
  the question (and "Annuler la question"). It edits the same draft as the cards (D-71).
- **"Publier le test"** stays disabled until "J'ai vérifié chaque question et sa réponse avec le PDF"
  is ticked; any edit unticks it. Publishing needs at least one question, and every question valid
  (as in §4.1.5). The key can still be completed after publishing; "Publier le corrigé" needs every
  question answered or cancelled.
- **The title is the last thing set** (D-72): none is asked at upload, the file's name stands in
  (from photos, the time the test was created), and "Publier le test" asks for it (filled with the
  current one), before when the results go out.

### 4.4 Key from the answer PDF

Optional since D-50: the `RÉPONSES` section of the standard format is the usual source of the key.

- A separate upload (OWNER / ASSISTANT): the answer PDF, stored as the exam's CORRECTION file (never
  embedded, never shown to a student, D-51).
- PDFBox only, no AI: the yellow filled shapes of each page are collected, and an option counts as
  highlighted when most of its characters sit on them. Highlights in a question's text are emphasis
  and are ignored.
- The answer PDF's questions are matched to the exam's by their printed number, then their order;
  a mismatch is a warning. The highlighted letters fill a **draft** key (not published). A question
  with no highlighted option stays empty, with a warning. The trainer confirms and publishes.
- Prototype on the real answer PDF (2026-11-22): 25/25 questions read as highlighted, stem highlights
  ignored, the question without a highlight left empty.

### 4.3 Screens (mobile first, 360 px wide)

- **Student exam screen:** one card per question (context, stem, checkboxes A, B…), several answers
  allowed; a sticky progress bar ("12/30 répondues"); a question navigator. No PDF (D-51).
- **Key entry:** on the review cards (§4.2); the trainer ticks the correct options and can mark a
  question cancelled.
- **Result view (report):** the score, then every question with the student's choices and the
  correct ones highlighted, marked right / wrong / blank / cancelled; "Mes erreurs" shows the wrong
  and blank ones only. Same view after a practice attempt. It replaces the correction document.
  "Télécharger en PDF" saves the whole report (every question, whatever the filter) as a PDF (D-67).
- **Student tabs** (icons in a bar at the bottom of a phone, a left menu on a computer, D-76): Examens, Entraînement (exam list + "Au hasard"; per exam
  "S'entraîner" and "S'entraîner sur mes erreurs", D-68), Ma
  progression (a card per exam: official score, practice best / last / count, a small bar trend).
- **Trainer results:** score per student; a student's answers next to the key; the error rate per
  question shown with the question text.
- **Trainer dashboard:** per exam (participation, average, questions worst first with the % wrong
  and the most chosen wrong option) and per topic across exams.

## 5. Fit with the codebase

Stack as found: Spring Boot 3.4.5, Java 17, Hibernate ORM 6.6.13.Final, Jackson 2.18.3,
Spring AI 1.0.0-M6 (OpenAI `gpt-4o-mini`, `text-embedding-3-small`, 1536 dimensions), Postgres 16 + pgvector,
Redis 7, PDFBox 2.0.30, jjwt 0.12.5. Frontend: React 19, Vite 8, Tailwind 4, react-router 7, axios, react-pdf.

### 5.1 Tenant isolation

DocuMind had no tenant concept (files were isolated per uploader e-mail, and a manager "owned"
technicians through a `team` table). The strip-down introduces this pattern, and every table follows it:

- A `tenant` table (UI: "Formation"): `id`, `name`, `created_at`.
- Every tenant-owned table has `tenant_id varchar NOT NULL REFERENCES tenant(id)`. Its indexes start
  with `tenant_id`.
- Tenant-owned entities extend a `TenantOwned` `@MappedSuperclass`, where `tenant_id` is set on insert
  and not updatable. `BaseAttempt extends TenantOwned`.
- **Tenancy model (B): one formation per account.** `users.tenant_id` (null for SUPER_ADMIN) and
  `users.role`.
- **The tenant id comes only from `CurrentUser.tenantId()`.** Services never call `user.getTenantId()`
  and never take a tenant id from the request body, path or a header. `CurrentUser` reads the JWT
  claims `tid` (tenant), `uid` (user id) and `role`, which are set at login from the `users` row.
  If accounts can later belong to several formations (model C, a `tenant_member` table), only
  `CurrentUser` and the login code change.
- Repositories always filter by tenant: `findByIdAndTenantId(...)`, `findAllByTenantId(...)`.
  Native queries (the pgvector search) add `AND tenant_id = :tenantId` by hand. An id from another
  tenant answers 404, not 403, so it does not reveal that the row exists.
- `SUPER_ADMIN` has no tenant and only uses `/api/admin/**`.
- One global table, on purpose: `platform_question`, the platform's question bank (D-66), the same
  for every formation and written only by the import at startup. What a formation adds to it (the
  answers given in its keys) stays in its own `exam_question` / `answer_key` rows.
- One global store, on purpose and outside the database: the chunks of the Google Drive reference
  documents (D-73), a JSON file the same for every formation, filled only from the configured folder.
  No formation's data goes there (its course documents stay in its own chunks).
- Applied to the new tables:
  - `exam.tenant_id` is the current user's tenant.
  - `answer_key` has no `tenant_id`. It is reached only through an `Exam` already loaded with the
    tenant filter (PK `exam_id, question_no`).
  - `submission.tenant_id` and `practice_attempt.tenant_id` are copied from the exam on the server.
    They are stored so that "all submissions of this formation" queries need no join.
- Alternative considered: Hibernate 6's `@TenantId` discriminator filters HQL automatically, but it
  does not filter native queries such as the pgvector search. Not chosen, so the filter stays explicit.

### 5.2 Which entity the exam file columns reference

`FileEntity` (`model/FileEntity.java`, table `files`). Its `id` is a UUID string assigned in the
constructor. The bytes live in `FileContent` (`file_contents`, same id), and the text chunks with
their embeddings live in `DocumentChunks` (`document_chunks.file_id`).
`exam.qcm_file_id` and `exam.correction_file_id` are FKs to `files(id)`.

`files` carries `tenant_id`, `kind` (`COURSE | QCM | CORRECTION`) and `uploaded_by` (user id).

Upload path: `POST /api/v1/files/upload` → `DocumentService.uploadFile` (MIME check, save metadata +
bytes) → for `COURSE` files only, `@Async IngestionService.ingest` (PDFBox text → `ChunkingService`,
500 words with a 100-word overlap → OpenAI embeddings → `document_chunks`).

**Only COURSE files are ingested.** QCM and CORRECTION files are stored (`files` + `file_contents`)
but never chunked or embedded, so their content can never reach the Q&A. A QCM's text is read directly with PDFBox
for the question extraction (§4.1), never through the RAG chunks. The document list and the
Q&A show COURSE files only. QCM and CORRECTION files are reached through their exam, by staff only
(D-51).

A test may be a PDF or a Word file (.docx), read in Java (`DocxText`, D-53); an old binary .doc is
refused with how to convert it. Course documents stay pdf, markdown or plain text.

### 5.3 JSONB mapping

Hibernate ORM 6.6.13.Final has native JSON support, and Jackson is already on the classpath, so no
extra library is needed:

```java
@JdbcTypeCode(SqlTypes.JSON)            // org.hibernate.annotations.JdbcTypeCode, org.hibernate.type.SqlTypes
@Column(columnDefinition = "jsonb", nullable = false)
private Map<String, String> answers = new HashMap<>();   // {"1":"AC","2":""}
```

Keys are question numbers as strings.

### 5.4 Which RBAC mechanism enforces the permissions

Spring Security method security: `@EnableMethodSecurity` in `config/SecurityConfig.java`, with
`@PreAuthorize("hasRole(...)")` / `hasAnyRole(...)` on controller methods. Authorities are
`ROLE_<UserRole>`. They are rebuilt from the JWT `role` claim in `security/JwtAuthenticationFilter.java`,
with no database lookup per request. `SecurityConfig` restricts `/api/admin/**` to `SUPER_ADMIN` by URL.

How the permissions in §2 are enforced:
- **Role gates:** `@PreAuthorize`, e.g. `hasAnyRole('OWNER','ASSISTANT')` on documents, exams and
  results, `hasRole('OWNER')` on member management, `hasRole('STUDENT')` on submission and practice.
- **Tenant and ownership checks in services** (a role annotation cannot express them): every row is
  loaded with `CurrentUser.tenantId()`, and `submission.student_id` / `practice_attempt.student_id`
  equals `CurrentUser.userId()`.
- Practice is reachable only through the caller's own endpoints. No OWNER/ASSISTANT endpoint reads
  `practice_attempt`.
- The answer key and the correction document (rules 3 and 9) are checked in the service, not by a role
  annotation.

### 5.5 Other fit notes

- **Ids** are `String` UUIDs, stored as varchar. New tables do the same, so FKs to `files.id` and
  `users.id` match.
- **User identity:** the JWT subject is the user's e-mail (`Authentication.getName()`), but tables
  reference `users.id`, available as `CurrentUser.userId()` (`uid` claim).
- **Sessions:** the access token lasts 15 minutes. Refresh tokens rotate on every `/api/auth/refresh`,
  a reused (revoked) refresh token revokes every session of that user, and a user can have several
  sessions (phone + laptop).
- **Schema management:** Flyway (`backend/src/main/resources/db/migration`), with Hibernate
  `ddl-auto=validate`. The exam tables come as the next migration.

## 6. Proposed changes from the audit (all approved 2026-11-22)

| # | Conflict found in DocuMind | Change |
|---|---|---|
| PC-1 | No multi-tenancy. | `tenant` + `tenant_id` pattern of §5.1, model (B). |
| PC-2 | Every upload was embedded and searchable by RAG, and any logged-in user could download any file. The answer key could leak through the Q&A or a download before grading. | `files.kind` + `files.tenant_id`. **Only COURSE files are ingested**; QCM/CORRECTION files are never embedded. File download checks rule 9. |
| PC-3 | Identity was the e-mail (JWT subject, `files.user_id`, `document_chunks.user_email`). | `uid` / `tid` JWT claims; tables store `users.id`. |
| PC-4 | Refresh tokens were not rotated, one session per user, 24 h access token. | Rotation with reuse detection, several sessions, 15-minute access token. |
| PC-5 | `ddl-auto=update` cannot express the partial unique index or CHECK constraints. | Flyway baseline, `ddl-auto=validate`. |
| PC-6 | Role names differed (`ADMIN`, `MANAGER`, `USER` + 9 workshop roles). | The four design roles. |

### 6.1 After the first real QCM (2026-11-22)

The proposals P-E7 to P-E9 were answered by the owner: see D-38 to D-40. The sample was an answer PDF
(the test PDF has no highlights).

## 7. Decisions log

### 2026-11-22 — from the product brief
- D-1. One formation = one tenant. Four roles: SUPER_ADMIN, OWNER, ASSISTANT, STUDENT.
- D-2. The entity is `Exam`, not `Test` (JUnit `@Test` clash). The UI may say "Test".
- D-3. Option sets are sorted letter strings (`"AC"`); grading is plain string equality.
- D-4. One Submission per (exam, student) = the first attempt and the official score.
- D-5. PracticeAttempt: unlimited, only after the submission is GRADED, at most one IN_PROGRESS per
  (exam, student) via a partial unique index, never visible to OWNER/ASSISTANT.
- D-6. All-or-nothing grading. Blank = wrong. Cancelled questions are excluded.
  `total = question_count − cancelled`.
- D-7. A key change after publication re-grades every graded submission and practice attempt of the exam.
- D-8. Submission and PracticeAttempt share a `BaseAttempt` `@MappedSuperclass` and one
  `GradingService.grade(answers, key)`.
- D-9. `qcm_file_id` / `correction_file_id` reference the existing file entity (`FileEntity`, table
  `files`), reusing the upload pipeline.
- D-10. Every new table follows the tenant-isolation pattern.
- D-11. AI-generated QCMs come later. The FastAPI service will parse DOCX QCM files later. *(DOCX:
  replaced by D-53.)*
- D-12. `answers` is JSONB, mapped with `@JdbcTypeCode(SqlTypes.JSON)` (Hibernate 6.6, no extra library).

### 2026-11-22 — approved after the audit
- D-13. PC-1 to PC-6 approved (§6). Ids stay varchar UUID strings.
- D-14. PC-2, stricter: only COURSE files are ingested (chunked + embedded). QCM and CORRECTION files
  are stored but never embedded, so their content can never reach the Q&A.
- D-15. A student sees the answer key and the correction document only once their own submission is
  GRADED (and the key is published).
- D-16. Results: "in progress" shows no score; the error rate per question counts GRADED submissions only.
- D-17. `question_count` / `option_count` are locked once any submission exists; the QCM file can be
  replaced until the first submission exists; publishing the key is one-way.
- D-18. ASSISTANT can upload and delete course documents, exams and corrections, enter keys and see
  results. Only OWNER manages members and assistants.
- D-19. SUPER_ADMIN uses platform endpoints only.
- D-20. All questions cancelled (`total = 0`): the UI shows "—".
- D-21. Tenancy model (B): one formation per account (`users.tenant_id`). Services read the tenant only
  through `CurrentUser.tenantId()`, never `user.getTenantId()`, so moving to a membership table later
  touches one place.
- D-22. Login links: one per student, single-use, expire after 72 h, and the student must set a
  password at first login (the links are sent over WhatsApp and get forwarded).
- D-23. react-pdf / pdfjs-dist stay: the exam screen renders the QCM PDF next to the answer grid on
  phones, where Android Chrome does not render PDFs in an iframe.

### 2026-11-22 — taken while executing the strip-down (owner asked not to stop for approval)
- D-24. Removing a member (`DELETE /api/v1/members/{id}`) deletes the account, with its sessions and
  login links; their documents and Q&A log stay. **Revisit in the exam task:** once submissions
  exist, deleting a student must either be refused or anonymise them, so results and CSV exports
  stay consistent.
- D-25. No self-registration (an account outside any formation could do nothing). The SUPER_ADMIN is
  created with `POST /api/auth/register-admin` and `ADMIN_KEY`; formations and their owner by the
  SUPER_ADMIN; assistants and students by the owner.
- D-26. Login links are for STUDENT accounts only (assistants get a password from the owner), and
  live under the member endpoints: `POST/DELETE /api/v1/members/{id}/login-link`.
- D-27. A pending password (after a login link) is enforced on the server: a `pwd` claim in the access
  token, and every call except `/users/me` and `/users/me/first-password` answers 403
  `PASSWORD_CHANGE_REQUIRED`.
- D-28. A STUDENT never gets a CORRECTION file from the generic file endpoint. Rule 9 (the correction
  after their own graded submission) will be served through the exam endpoints.
- D-29. File bytes are stored as `bytea` (`file_contents.data`), not as PostgreSQL large objects.

### 2026-11-22 — design change: questions extracted from the QCM (owner's decision)
- D-30. Students no longer answer on a bare A–E grid next to the PDF. The app extracts the questions
  from the QCM PDF (§4.1) and students answer each question rendered in the UI (context, stem,
  checkboxes). **Replaces the screen part of D-23** (react-pdf stays, for the review screen and
  "Voir le sujet original").
- D-31. Extraction: PDFBox text (never the RAG chunks), then `gpt-4o-mini` with structured JSON
  output; wording kept exactly; options lettered by order, their number per question (2–6);
  validated (1..n, 2–6 options, non-empty stem), retried once, else `EXTRACTION_FAILED` with a
  readable reason; a scan fails with "PDF scanné non pris en charge : exportez le fichier Word en
  PDF" (OCR later).
- D-32. Answers never reach the output, enforced in code as well as in the prompt: answer lines are
  removed before the model, answer marks stripped after it. (Prototype run 2026-11-22: the model
  alone kept "(bonne réponse)" on an option.)
- D-33. Exam status `EXTRACTING → DRAFT (or EXTRACTION_FAILED) → PUBLISHED`; students see PUBLISHED
  exams only, which replaces "available immediately" (rule 1). Publishing is one-way.
- D-34. `ExamQuestion(exam_id, question_no, context?, stem, options jsonb)`. `Exam.option_count` is
  removed; normalisation rejects letters beyond the question's own options. `question_count` is
  computed (number of questions), not stored. AnswerKey, Submission, PracticeAttempt and grading are
  unchanged (`{"1":"AC"}`).
- D-35. Questions are editable before publishing, and by hand after it until the first submission;
  then locked, and a wrong question is cancelled in the key. **Replaces D-17** (no `option_count`;
  re-running the extraction only before publishing). Key rows move with their question when
  questions are reordered or deleted.
- D-36. Trainer results show the error rate per question with the question's text; the result view
  shows every question with the student's choices and the correct ones.
- D-37. **Text only, then a human check.** The questions come from the PDF's text layer (PDFBox);
  page images are not sent to the model. A test (2026-11-22, invented highlighted QCM) showed images
  add transcription errors ("Sècheresse" for "Sécheresse" after 2 pages), misread highlighted answers,
  and cost about 37 times more. The safeguard is the trainer's review of the draft next to the
  original PDF before "Publier le test". Scanned PDFs still fail with the §4.1 message.
  **Revised by D-70** (2026-12-19): a test can now be made from photos of its pages, read by a vision
  model, because a trainer often has only the paper; PDFs and Word files keep the text path.
- D-38. Questions keep the PDF's order and are numbered 1..n by the app; the printed number is kept
  (`exam_question.source_no`) and shown next to it. Gaps or repeats in the printed numbers are review
  warnings, not failures (the real sample skips n° 15).
- D-39. The test PDF students open ("Voir le sujet original") is the version without answers; no
  restriction on it. If highlights are found on its options, the review warns that it looks like an
  answer PDF.
- D-40. The answer key comes from a separate upload: the answer PDF with the correct options
  highlighted in yellow (§4.4). PDFBox reads the highlights (no AI) into a draft key the trainer
  confirms before publishing; the answer PDF is the correction document. 25/25 right on the real sample.
- D-41. E-1 to E-6 of EXAM_PLAN.md (deleting exams and students, who publishes, long exams, figures,
  base branch) are decided later.

### 2026-11-23 — student tabs, reports, progress, dashboard (owner's request, no approval asked)
- D-42. Students get three tabs: Examens, Entraînement, Ma progression (rule 12). "Assigned by the
  tutor" means published to the formation: every student of a formation takes its published exams,
  so there is no assignment table. Per-student or per-group assignment can come later.
- D-43. "Grade me" (submission or practice) shows a report: every question with the student's
  choices, the correct ones and right / wrong / blank / cancelled (rule 4). Practice is graded like
  the exam and has the same report.
- D-44. Practice: the student picks an exam or "Au hasard" picks one of their graded exams at
  random, avoiding the last one practised when there is a choice (rule 5).
- D-45. The trainer sees each student's submission answers next to the key, and a dashboard of the
  error rate per question (with its text and the most chosen wrong option) and per topic (rule 8).
  Official submissions only: practice stays private and never counts.
- D-46. `exam_question.topic` (optional, ≤ 80 characters) for the per-topic view; proposed by the
  extraction from the formation's existing topics, corrected by the trainer (migration V3).
- D-47. Reports, progress and analytics are computed on read, not stored (§4): re-grades need no
  extra bookkeeping, and the sizes are small. A summary table can come if a formation grows large.

### 2026-11-29 — the standard format (owner's idea and decisions)
- D-48. **One PDF in a standard format**, read by code with no AI call (§4.1.1): numbered questions
  (`1-`), options `a)` to `f)`, optional `Thème :` and `Cas clinique (questions …) :` lines, then a
  `RÉPONSES` section, one line per question (`2 : a, c`, `4 : annulée`). Instant and exact (no
  rephrasing to check), no length limit, and one file instead of two.
- D-49. A PDF not in the format is read by the AI as before (§4.1), automatically; the `RÉPONSES`
  section is cut off first, so D-32 holds (the model never sees the answers). The review's first
  warning says the AI read it and why the format didn't fit.
- D-50. The draft key comes from the `RÉPONSES` section; without one, from the highlighted answer PDF
  uploaded apart (D-40, kept), else from yellow highlights in the uploaded PDF itself, else by hand.
  It is always a draft: the trainer checks it and publishes it as its own step. **Replaces** D-39's
  warning that a highlighted test PDF "looks like an answer PDF".
- D-51. **Students never get a PDF**: not the test PDF (which may hold the answers), not the answer
  PDF after grading; `GET …/test-pdf` and `…/answer-pdf` are staff-only. A graded student still
  sees the key, in the report. **Replaces** "Voir le sujet original" (rule 2, D-30, D-39) and the
  student side of rule 9 and D-15 (the key after one's own grading stays). Taken to cover the answer
  PDF as well: the owner said "do not give students pdf".
- D-52. **Checked before publishing:** the review shows each question with its answer on the same
  card, everything editable; "Publier le test" needs "J'ai vérifié chaque question et sa réponse
  avec le PDF" ticked (a screen rule; the server checks the questions as before).

### 2026-11-29 — Word files, accounts, the assistant (owner's requests)
- D-53. **A test can be a Word file (.docx)**, uploaded with its own button ("Importer un Word") next
  to "Importer un PDF", and read exactly like a PDF (the standard format first, else the AI). Read
  in Java with the JDK only (`DocxText`: the zip's XML, Word's automatic numbering written out, table
  rows as lines, no DTD ever read, parts size-capped), not by the FastAPI service (replaces D-11's
  DOCX part). The review shows the text read from it, with a download of the file, since there is no
  PDF to show. Highlights in a Word file don't fill the key (PDF only, D-50).
- D-54. **Students are created by the SUPER_ADMIN**, each one assigned to a formation and so to its
  owner (`POST /api/admin/formations/{id}/students`). The OWNER creates assistants only (a student
  role is refused, 403), and still manages every member (names, passwords, login links, removal).
  Revises D-25 for students.
- D-55. **The assistant (the Q&A over the course documents) is hidden from students**: no tab, and
  `POST /api/v1/ask` answers OWNER and ASSISTANT only. Students keep the course documents.
- D-56. The standard format, after the first real QCM read with it (a 50-question decree QCM): a
  section title between questions ("Bloc II — …", "Partie 2 : …") is the topic of the questions that
  follow, instead of being glued to the last option; an answers heading may be "Tableau des bonnes
  réponses" or "Grille des réponses", and the questions end at the first one after question 1.

### 2026-11-29 — sending the exam, the Students tab (owner's requests)
- D-57. **"Envoyer mes réponses" at the end of the exam.** The submission goes `IN_PROGRESS →
  SUBMITTED → GRADED` (`submission.submitted_at`, migration V4). Sending freezes it and makes it
  visible to the trainer: answers still being written are the student's own (the trainer's copy of
  them answers 409, the results show "en cours" without them). A sent copy is graded at once if the
  key is published, else every sent copy is graded when the trainer publishes the key. Replaces "Me
  corriger" for the official submission (rule 4); practice keeps "Me corriger". The old
  `…/submission/grade` route still sends and grades at once, once the key is published.
- D-58. **A Students tab** for OWNER and ASSISTANT (`/etudiants`, `GET /api/v1/students`): each
  student with the published tests they sent and their average; a student's page lists every test
  with its status and score, and a sent test opens the student's answers next to the key.
- D-59. **Two tabs for the trainer's tests**: "Importer des tests" (`/tests`, the former Tests tab:
  upload, check the questions and the key, publish) and **"Tests"** (`/resultats`): the published
  tests, searched and filtered by their key's status; a test opens its stats, the students who sent
  it (each one opens their copy next to the key) and, folded away, those who haven't sent it yet.
  The old addresses `/tests/:id/resultats…` redirect there.

### 2026-11-30 — notifications, courses, branches and themes (owner's requests)
- D-60. **In-app notifications** (no e-mail): an icon in the header (an inbox since D-76) with the unread count (checked
  every 30 s while the page is visible), a panel of the latest 50, a click opens the page and marks
  it read; "Tout marquer comme lu". Written in the same transaction as their event (`notification`,
  V5): to the **students**, a test published, their copy graded (with the score), a key fix that
  changed their score, a new course; to the **trainer and assistants**, the copies sent, **one
  notification per test growing while unread** ("12 copies envoyées"); to the **uploader**, the AI's
  reading done or failed (the standard format is read at once: nothing to tell). A notification
  about a test goes with it, a user's with the account. The SUPER_ADMIN has none.
- D-61. **A "Cours" tab**: the trainer (or an assistant) uploads a PDF with a title, a branch and a
  theme; every member lists them and **downloads** them. No viewer, never chunked nor embedded
  (`files.kind = LESSON`, apart from the Q&A's documents). A new course notifies the students.
- D-62. **Two branches, Commun and Spécialité, each with its themes**, per formation (`theme`, V6):
  a theme is typed once (when uploading a course, or tagging a test), created in its branch, then
  suggested; the same name in another case is the same theme. A test is tagged with **any mix of
  themes of the two branches** (`exam_theme`); the Tests tab filters by branch and theme. These
  themes classify courses and tests; the per-question topics of the dashboard (D-46) stay separate.
- D-63. **Announcements to the whole formation** (session dates, reminders): the trainer or an
  assistant writes a title and a message (`announcement`, V7); every other member, students and
  staff, gets a notification; everyone reads them all on the Annonces page (`/annonces`, a tab
  for staff, reached from the notifications by students, whose bottom bar is full). Deleting one takes its
  notifications with it. No editing: delete and write again.

### 2026-12-03 — when the results go out (owner's request)
- D-64. **The trainer chooses when the results go out**, and the choice is **required once the key is
  complete**: when publishing a test whose answers came with it (RÉPONSES, highlights, ticks), or on
  the test's "Résultats" card as soon as answers uploaded later complete the key. Two choices:
  **"À une date et une heure"** (`exam.key_release_at`, V8: at that time a job, every minute,
  publishes the key, grades the copies sent and tells their students; the date can change, or
  "Publier maintenant", until then) or **"Dès maintenant"** (each copy graded when sent). While a
  release is set, the key must stay complete and the questions keep their structure, like a published
  key. Students see "Résultats le …" on their exam. Replaces the "Publier le corrigé" button (the
  `…/key/publish` route stays, as "now"). Revises rule 3's "publishes it, as a step of its own".

### 2026-12-03 — the question bank (owner's goal: generate random tests)
- D-65. **Every question in its branch and theme**, the base of a **question bank**. The "Importer
  des tests" tab is only for bringing tests in: a title, a **branch** and optionally a **theme**,
  then the file. Each question takes the theme of its own label in the file ("Thème :", "Bloc …",
  or the AI's topic) in that branch, else the upload's theme (`exam_question.theme_id`,
  `exam.branch`, `exam.default_theme_id`, V9); the trainer reclassifies a question on its card
  (until students start the test). The tests themselves, drafts included, are listed in the "Tests"
  tab. The **bank** (`/tests/banque`) holds every question of the formation's drafts and published
  tests **once per wording** (case, spaces and apostrophes aside), with its answer when a test's key
  has it. **"Générer un test"** (`/tests/generer`) draws at random, by default only questions with
  their answer, either **per theme** (so many of each, each theme's questions together, each branch's
  total shown) or as a **mix**, with **a number of questions per branch** (in each branch, the themes
  ticked and how many questions of that branch, drawn from them and mixed; each branch's questions
  together, Commun first): a new
  **draft** with its key and a PDF in the standard format, checked and published like any test (D-52,
  D-64). A test already uploaded is **classified at once** on its page ("Classer les questions": a
  branch, each question under its label from the file, else a theme), even once students started it,
  The bank also lists **every unclassified question, one by one** ("À classer"), each classified **by
  hand**: a branch and a theme (a new name creates it; the label read in the file and the theme last
  used are offered in one click). A question in several tests is classified in all of them, and only
  its classification changes, so even once students started its tests.

### 2026-12-03 — the platform's bank (owner's request: a starting point, apart from the trainers')
- D-66. **Two banks.** Beside each formation's own bank (D-65), the **platform's bank**: questions
  given by the platform to every formation as a starting point (first file: 1 975 questions of past
  EAP sessions and of two preparation books, 1 927 once exact repeats are counted once), **by branch**
  (the file's `"theme"`: `commun` / `specialty`), with their source and, when the file has it, their
  answer (none yet). It is **global** (`platform_question`, V10: no `tenant_id`, the one exception to
  §5.1), read-only to the formations, filled at startup from `resources/platform-bank/*.json`
  (`PlatformBankImport`: a question is added once, by the hash of its wording; a file's answer
  updates it): adding answers to the file, or a new file, then restarting is how it grows. Formats:
  `PlatformBankFile`. In **"Générer un test"**, the option **"Utiliser aussi d'autres questions, qui
  ne viennent pas de vos tests"** adds, under each branch, a row "Banque de la plateforme": a count
  (per theme) or a tick (mix: part of that branch's pool, drawn and mixed with its ticked themes). "Seulement les questions
  avec leur réponse" applies to both banks; the row says when the platform's questions have no answer
  and offers to include them anyway, the trainer then fills their answers in on the draft. A question
  drawn from the platform **stays linked to it** (`exam_question.platform_question_id`), even when
  its text is corrected: it never joins the formation's own bank, is not reclassified, and shows
  "Banque de la plateforme · Commun" on its card (its topic is its branch). **The answer a trainer
  gives it in a key is remembered for the formation** (the newest test's, else the platform's), so it
  is counted as answered for that formation only. A platform question already in the formation's
  own tests (same wording) is not offered. The bank page has two tabs, "Vos questions" and "Banque de
  la plateforme" (by branch, a search, 50 at a time).

### 2026-12-10 — the report as a PDF (owner's request)
- D-67. **A student downloads their own graded report as a PDF** ("Télécharger en PDF" on the
  report of their submission or of a practice attempt): the score and the counts, then every
  question as on the screen (its case, its text, each option with their tick, the correct ones and
  the wrong choices marked), whatever the "Mes erreurs" filter. Made by the server from the report
  (`ReportPdfWriter`, PDFBox, the Liberation Sans font bundled with it for "β", "≤"…), so it works
  on a phone: `GET /api/v1/exams/{id}/submission/report.pdf` and `…/practice/{attemptId}/report.pdf`,
  the student's own only, 409 before grading like the report. **Refines D-51**: students still never
  get the test's or the answer PDF; this file holds only what their graded report already shows.
  It does make the key easy to pass on to a classmate who hasn't sent their copy yet, as a
  screenshot already could (rule 3's reason): a results date ("À une date et une heure", D-64) is
  what keeps the key back until everyone has sent.

### 2026-12-15 — practising my mistakes (owner's request)
- D-68. **"S'entraîner sur mes erreurs"**, a second button on each exam of the Entraînement tab: a
  practice attempt on only the questions **wrong or blank in the student's latest graded attempt**
  (their submission, or a practice attempt graded after it; cancelled questions never count), so
  repeating it narrows down to what is still wrong. Disabled when there is none, with the count
  shown ("(3)"); `POST /api/v1/exams/{id}/practice/mistakes`, 409 before the submission is graded
  and when nothing is left. `practice_attempt.question_nos` (jsonb, null = the whole exam, V11)
  holds the questions, set once; grading, the report, the saved answers (an answer to another
  question is a 400) and the re-grading after a key change (rule 7) keep to them, so the score is
  out of those questions. **One open attempt per kind**: the partial unique index is now on
  (exam, student, question_nos is not null), so a mistakes session does not get in the way of a
  whole-test attempt left half done. **Refines D-5.** In the progress, "meilleur" and the score
  trend count whole-test attempts only (a 1/1 on one question is not comparable); "dernier" is
  the latest of either kind, labelled "(mes erreurs)". After such a session, its report's button
  is "Continuer sur mes erreurs".

### 2026-12-16 — correcting one question at a time (owner's request)
- D-69. **"Corriger" on each question card, in the exam and in practice**, at the top right: it
  shows that question's correct options and its outcome (juste, fausse, sans réponse, annulée) on the
  card, as in the report, and **locks the question**: the server keeps the answer it had then
  (`corrected_nos` on `submission` and `practice_attempt`, V12; a later save keeps it whatever it
  sends), so the score stays an honest one, the official one included. When the key has no answer
  for it, the card says "Pas de réponse au corrigé" and stays open. Only **once the key is
  published** and while the copy is not sent: a results date (D-64) still keeps the key back until
  then. `POST /api/v1/exams/{id}/submission/questions/{no}/correction` and
  `POST /api/v1/practice/{attemptId}/questions/{no}/correction` → `{no, correct, cancelled}` (the
  first one creates the copy if needed; 404 for a question the attempt is not on, 409 before the key
  is published or once the copy is sent); `GET …/submission/corrections`, `GET
  /api/v1/practice/{attemptId}/corrections` give them back when the page is reopened. **Revises rule
  3** (the owner's choice): a student who has not sent their copy can see a question's answer when
  the key is out, at the price of that question's answer being frozen.

### 2026-12-19 — a test from photos, with the answers proposed by the AI (owner's request)
- D-70. **"Photos du sujet"**, beside the file upload on "Importer des tests": the trainer (or an
  assistant) creates the test with its title, branch and theme, then **adds the photos of its pages,
  in order, as many times as needed** (camera or gallery, several at once, a bad one removed; the
  following pages move up), and nothing is read until **"Terminer et lire le sujet"**. The test waits
  in a new status, **COLLECTING** (V13), listed with the drafts; the trainer can leave and come back.
  At most 20 photos; JPEG, PNG or WebP recognised by their bytes (an iPhone HEIC is refused with what
  to do); the browser shrinks each photo to 2000 px before sending it. The photos are files of kind
  QCM (`exam_image`, page order): never chunked, never in the Q&A, staff only, deleted with the test.
  Such a test has no test file (`exam.qcm_file_id` is now nullable).
  **Reading:** `QcmImageReader` sends every photo in one call to a vision model (`gpt-4o`,
  `app.exam-images.vision-model`) with the strict JSON schema of the text reading plus `unreadable`
  per question (a "Question N : difficile à lire sur la photo (…)" warning on its card); handwritten
  ticks and circled answers are ignored; marks stripped and one retry as for the text (D-49).
  **Answers:** a second call, `AiAnswerService` (`gpt-4o`, `app.exam-images.answer-model`, 30
  questions a call), proposes the correct letters and a one- or two-sentence reason in French for
  each question, on the questions' text alone for now; **later it answers from the formation's
  courses (RAG) behind the same method**. Its letters fill the **draft key**; a letter beyond a
  question's options drops that suggestion; a failed call leaves the questions and a warning to tick
  the key by hand. The suggestion and its reason stay on the question (`exam_question.ai_letters`,
  `ai_explanation`, staff only; they follow the question when the list is edited, unless its options
  no longer have those letters) and show on its card ("Réponse proposée par l'IA : B", "· vous l'avez
  modifiée" once the ticks differ). The trainer reviews the cards next to the photos, ticks "J'ai
  vérifié", then publishes as for any test: **the AI never publishes an answer**. "Relire les photos"
  reads them again; "Autre fichier" is not offered for such a test.
  Endpoints (OWNER, ASSISTANT): `POST /api/v1/exams/photos` `{title, branch?, theme?}`, `POST
  /api/v1/exams/{id}/photos` (multipart `file`, the next page), `DELETE /api/v1/exams/{id}/photos/{page}`,
  `POST /api/v1/exams/{id}/photos/finish`, `GET /api/v1/exams/{id}/photos/{page}`; adding or removing
  a photo after "Terminer" is a 409. **Revises D-37.**

### 2026-12-19 — the answers as a list, the title last (owner's requests)
- D-71. **The key at a glance on the review screen** (§4.2): a "Réponses" list above the cards, one
  line per question in the RÉPONSES section's lowercase ("1) a, b, c"; the printed number too when
  it differs), so a trainer who already has the answers checks them on a phone without opening
  every card. **"Réviser les réponses"** shows each question's letters to tap (several allowed), the
  question's text on a tap on its number, "Annuler la question" there; "Terminé" goes back to the
  list. It edits the same draft as the cards: "Enregistrer" saves it, any change unticks "J'ai
  vérifié", and a change once the key is published re-grades (rule 7) after the usual confirmation.
  Frontend only (`ExamEditor`), through the existing `PUT …/key`.
- D-72. **The test's title comes last** (owner's request, right after D-71): "Importer des tests"
  no longer asks for one, so a test is named after its file at upload ("Concours_blanc 3.pdf" →
  "Concours blanc 3"; no folder, no extension, "_" as a space; "Nouveau test" when nothing is left),
  or, from photos (D-70), after the time it was created ("Photos du 19/12/2026 21:10", Moroccan time),
  and the trainer gives the real title in the "Publier le test" sheet, once the answers are checked:
  the field comes first, filled with the current title, and is required (at most 200 characters).
  `POST …/exams` and `POST …/exams/photos` take `title` as optional, `POST …/publish` takes
  `{title, now | at}` (no title: kept, for older callers). The title is still never null, so no migration and every list, report
  and notification keeps one; a test generated from the bank keeps the title typed there, changeable
  the same way. Revises rule 1, D-65's "a title, a branch…" for the upload and D-70's "with its title".

### 2026-12-19 — "Vérifier avec Google" (owner's request)
- D-73. **"Vérifier avec Google"**, beside "Terminer et lire le sujet" on a test from photos (D-70):
  the same photos, the same steps, the same outcome (the cards, the draft key, each suggestion's
  reason, "J'ai vérifié" before publishing), read and answered by **Google Gemini** instead of OpenAI,
  with the **trainer's reference documents from one Google Drive folder** in the answer prompt.
  "Terminer et lire le sujet", `QcmImageReader`, `AiAnswerService` and every other OpenAI use are
  unchanged; "Relire les photos" still reads with OpenAI.
  **Reading:** `GeminiPhotoReader`, one multimodal call (`gemini-helium` since D-74, the photos inline) with
  `QcmImageReader`'s instructions and JSON. Only the schema's form differs: Spring AI hands it to the
  Gemini SDK's `Schema`, which takes no `"type": [..., "null"]`, so a field that would be null is
  left out instead. Same checks, marks stripped, one retry, "too long" (`MAX_TOKENS`) as with OpenAI.
  **Answers:** `GeminiAnswerService` (`gemini-helium` since D-74), 10 questions a call, the calls
  side by side (D-74). For each question (its text and options as the query, a batch's queries
  embedded together) the 3 closest Drive excerpts scoring at least 0.55 go into the prompt with their
  file's name, at most 20 a call: every question's closest first, then every question's second, one
  passage once even when copies of a file hold it. An answer based on one ends with "(source :
  <file>)" in its reason. With nothing indexed (or a failed search) Gemini answers alone, and the
  key's warnings say so first. A batch that fails leaves only its own questions to tick by hand.
  **The Drive documents:** `POST /api/rag/sync-drive` (SUPER_ADMIN, OWNER), and every 6 hours
  `DriveSyncJob` (D-74), reads the folder (`GOOGLE_DRIVE_FOLDER_ID`) and its sub-folders, 10 levels
  deep (D-74), with a service account's JSON key (`GOOGLE_DRIVE_CREDENTIALS_PATH`, scope
  `drive.readonly`; the folder is shared with the account's e-mail as a reader). A file's name carries
  its sub-folders (`COURS1/Diabète.pdf`), the source an answer cites. Read: Google Docs (exported as
  text), PDF (PDFBox), Word `.docx` (`DocxText`), text and Markdown; not read, and listed in the
  answer with why: other types, scanned PDFs (no text), files over 50 MB.
  Each file's text is cut by `TokenTextSplitter`, embedded by `gemini-embedding-001` (768 dimensions)
  in a few batched calls, and kept in a `SimpleVectorStore` saved as one JSON file
  (`app.rag.vector-store-path`, the `rag_data` volume at `/app/data`), loaded at startup. A sync reads
  again only a file whose `modifiedTime` moved, drops the chunks of a file gone from the folder, and
  keeps a file's previous chunks when Gemini fails on its new version (after waiting and trying again
  when Gemini is only busy or over its quota, D-74). The store is saved every 10 files and at the end.
  One sync at a time (409).
  **Global on purpose**, like `platform_question` (§5.1): the platform's reference documents, the
  same for every formation, outside the database. No formation's data goes there: a formation's own
  course documents stay in its tenant-scoped chunks and the Q&A, and the photos are never indexed.
  Endpoint (OWNER, ASSISTANT): `POST /api/v1/exams/{id}/photos/verify-google`, the twin of `…/finish`
  (409 when Gemini isn't configured: "utilisez « Terminer et lire le sujet »").
  **Technical choices:** Spring AI 1.0.0-M6 → **1.1.8** (the first line with the Google GenAI
  starters; 2.x needs Spring Boot 4), the starters renamed (`spring-ai-starter-model-openai`), the
  Gemini Developer API key (`GEMINI_API_KEY`), never Vertex AI. Both providers' chat and embedding
  models exist, so `GoogleAiConfig` makes the OpenAI ones `@Primary` (every existing service keeps
  OpenAI) and adds the `geminiChatClient`. Gemini is optional: a missing or blank key becomes
  `not-set` (`GeminiKeyDefaults`), the app starts, and the button answers that Gemini isn't set up.
  No Tika (`spring-ai-tika-document-reader`): Tika 3 needs PDFBox 3, and the app's PDF code is
  written for PDFBox 2. The embedding model's property is `…embedding.text.options.model`. Gemini's
  default output limit (2048 tokens) is raised per call for the reading (32 000, thinking level LOW)
  and the answers (24 000).
  **The model** (checked against the API on 2026-12-19, on the server's key): `gemini-2.5-flash` is
  closed to new keys (404), `gemini-3.5-flash` answered 503 "high demand" (Spring AI then retries for
  minutes), `gemini-3.8-flash` read a test photo in 4 to 14 s and answered in about 10 s, citing the
  Drive file where one covered the question. It was the default until D-74, changeable without a
  rebuild (`GEMINI_CHAT_MODEL`). No temperature is set: Gemini 3 runs at its default (1.0), and below it can
  loop until the output limit; the thinking level is LOW for the reading (Pro models refuse MINIMAL).

### 2026-12-20 — Gemini's models, the Drive sub-folders, faster answers (owner's request)
- D-74. Revises D-73. **The models**, measured on 2026-12-20 with a paid key on the same test (12
  questions on two phone-like photos, answered with the Drive documents, each model twice):
  `gemini-helium` read them in 7 s and answered in 12 to 14 s; `gemini-4-carbon` 9 s and 10 to 19 s;
  `gemini-4-neon` 15 s and 24 to 27 s; all twelve right every time, the ten the documents cover cited.
  On the free key, `gemini-3.8-flash` took 3 to 4.5 minutes for the same test. So **`gemini-helium`
  reads** the photos (Google's fast model, the successor of 3.8 Flash; `GEMINI_CHAT_MODEL`) and
  **`gemini-4-carbon` answers** (Google's strongest reasoning model; `GEMINI_ANSWER_MODEL`, set per
  call). On 48 questions (8 photos, the 119-file Drive folder): read in 17-18 s; answered in 28 s by
  Carbon, 17 s by Helium, 44 right with both (the four misses one question whose note had left the
  folder); about $0.51 the test with Carbon (79 000 tokens in, 6 700 out), $0.33 with Helium (which
  thinks three times longer). Carbon for its reasoning, Helium a setting away when speed matters
  more. Neon and Carbon need a paid key (429 on a free one).
  **Then Helium answers too** (the same day): in production Carbon took over 2 minutes to answer the
  questions of one photo, and the owner found it slow and dear. Helium gave the same answers in every
  test, faster and for about 2.7 times less; Carbon stays a setting (`GEMINI_ANSWER_MODEL`).
  **Faster answers:** 10 questions a call instead of 15, and the calls side by side (6 at a time, all
  tests together) instead of one after another: a 60-question test waits for one round of calls.
  More excerpts a call (20 instead of 12), every question's closest first, a passage once.
  **Sub-folders:** the owner moved the documents into a sub-folder (`COURS1`, 119 files), which D-73
  did not read; a sync would have emptied the store. The sync now walks the folder's sub-folders (10
  levels; a file or folder in two folders once), waits and tries again when Gemini answers 429 or 503
  (15 s, 30 s, 60 s, 120 s, then the file is left for the next sync), and saves the store every 10
  files. **Every 6 hours** (`app.rag.drive.sync-cron`, `-` to turn it off) `DriveSyncJob` syncs on a
  thread of its own (the scheduler's single thread also releases the results, D-64), so what changes
  in Drive reaches the answers without anyone asking.

### 2026-12-20 — "Vérifier avec Gemini Neon" (owner's request)
- D-75. A third button on a test from photos, **"Vérifier avec Gemini Neon"**, beside "Vérifier avec
  Google" and "Terminer et lire le sujet", which are unchanged: the same steps and outcome as "Vérifier
  avec Google" (D-73, D-74: the Drive excerpts, the batches side by side, the review before
  publishing), with **`gemini-4-neon`** both reading the photos and proposing the answers
  (`GEMINI_NEON_MODEL`, set per call; reading at thinking level LOW, answers at Neon's default). Google's
  stronger model, slower and about twice Helium's price (measured on 2026-12-20: 12 questions read in
  15 s, answered in 24 to 27 s, all right, as Helium); it needs a paid key (429 on a free one, which the
  trainer sees as answers to tick by hand). Endpoint (OWNER, ASSISTANT):
  `POST /api/v1/exams/{id}/photos/verify-neon`, 409 without a Gemini key like `…/verify-google`.
  Engine `NEON` beside `OPENAI` and `GOOGLE`; its warnings say "Gemini Neon (Google)".

### 2026-12-23 — the interface follows PHOVA Rapports (owner's request)
- D-76. **PHOVA Rapports is the model of the interface**: its look and its layout, as written in the owner's
  UI practices (`github.com/ksmasteru/ui-practices`, private; the P-numbers below are its `PRACTICES.md`).
  The colours and fonts were already its own; the frame and the pages now are too. No endpoint, role or rule
  changes: the same actions send the same requests.
  **One frame for every role** (it was a top bar for students and the SUPER_ADMIN, a sidebar for staff).
  On a **computer** (from 1024 px), a left menu with icons and names, reducible to its icons (Ctrl+B, remembered,
  P11). On a **phone** and a tablet held upright, the pages are icons in a bar at the bottom, the current one named,
  five places then "Plus" (P10); no ☰. The SUPER_ADMIN has one page: no menu, no bar, no search.
  **Search in the header** (P14), from any page: tests, students (staff), courses and documents, accents and case
  ignored, made in the browser from the lists the pages already load. On a phone, a magnifier opens it.
  **What waits is counted** on the menu and the bar: for staff the tests to check before publishing (a draft, or a
  reading that failed), for a student the tests not sent yet.
  **A big screen shows more** (P12): from 1280 px the lists are tables, and answering a test, its report and the
  imports have two panes, with the progress, the question numbers and "Envoyer mes réponses" always in view. Under
  that, cards; a name is written whole, its status under it.
  **Every page:** its title, one short sentence, the filters in one frame, the count, then the list. Forms to add
  something (a course, an announcement) open from a button in the title's row.
  **Fingers** (P1, P2): 44 px to touch without pressing the neighbour, 16 px in a phone's fields (an iPhone zooms
  under that). **Contrast** (P3) at 4.5:1. **The connection's state** is always visible (P6). "Done" messages are
  toasts at the bottom of the screen (P9). The login page and the last messages in English are in French.
  Left as they are, for the owner to decide: "Envoyer mes réponses" stays at the end of the questions on a phone,
  and a test is one page, not sections.
