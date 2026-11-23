# formation-app — Design

Target design of the app. **Read this before building any feature.**

Status (2026-11-22): approved. The strip-down is done ([REFACTOR_PLAN.md](REFACTOR_PLAN.md)): tenants,
roles, members, login links, course documents and the Q&A exist ([ARCHITECTURE.md](ARCHITECTURE.md)).
The exam / submission / practice features below are **not implemented yet**: they are the next task.
If you change a decision, update this file and its Decisions log in the same commit.

---

## 1. Product

A multi-tenant exam-prep platform for Moroccan nursing exam trainings ("formations").
A trainer runs a formation with about 100 students. They share course documents and multiple-choice
tests (QCM). The app extracts the questions from the QCM PDF; students answer each question in the
app (its text and checkboxes), and are graded against the trainer's answer key.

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
| Manage students and assistants (create, login link, reset password, remove) | | ✓ | | |
| Upload / delete course documents | | ✓ | ✓ | |
| Read course documents, ask the Q&A | | ✓ | ✓ | ✓ |
| Upload / delete an exam and its correction | | ✓ | ✓ | |
| Review and edit the extracted questions, re-run the extraction, publish the exam | | ✓ | ✓ | |
| Enter, publish and edit the answer key (incl. cancelling a question) | | ✓ | ✓ | |
| See exams | | all | all | PUBLISHED only |
| See submissions (scores, each student's answers, error rate per question with its text, CSV) | | ✓ | ✓ | own only |
| Dashboard: where students fail (per question, per topic) | | ✓ | ✓ | |
| See own progress (score per exam, practice history) | | | | ✓ |
| Take an exam (submission), practice | | | | ✓ |
| See practice attempts | | | | own only |
| See the answer key and open the correction document | | ✓ (always) | ✓ (always) | once own submission is GRADED |

### 2.1 Accounts and onboarding

- Public sign-up is closed. SUPER_ADMIN creates a formation together with its OWNER account.
- The OWNER creates the accounts of the formation's students and assistants.
- **Login links** let the OWNER onboard a student without sending a password. The links are sent
  over WhatsApp and get forwarded, so:
  - one link per student (creating a new one revokes the previous one);
  - single-use: it stops working once it has signed the student in;
  - it expires 72 hours after creation;
  - signing in with a link forces the student to set a password before doing anything else.

## 3. Product rules

1. The trainer (or an assistant) uploads an exam: a title and the **test PDF**, the version without
   answers (a Word file is exported to PDF; DOCX parsing and OCR come later). The app **extracts the questions** in the
   background (§4.1): the exam is `EXTRACTING`, then `DRAFT`, or `EXTRACTION_FAILED` with a readable
   reason. The trainer **reviews** the questions next to the original PDF, edits them if needed, and
   **publishes** the exam (§4.2). **Students only see `PUBLISHED` exams**; a published exam stays
   available.
2. **Submission** = a student's FIRST attempt at an exam. Exactly one per student per exam.
   The student answers **each question as rendered in the app**: its context (a shared case), its
   stem, and one checkbox per option, lettered A, B, C… in order (several options allowed per
   question). Every change autosaves. "Grade me" stays disabled until the answer key is published.
   The original PDF stays one tap away ("Voir le sujet original").
3. Later, the trainer or an assistant uploads the **answer PDF**: the same QCM with the correct options
   highlighted in yellow. The app reads the highlights and fills a **draft key** (§4.4); the trainer
   checks it on the same question cards (ticks, unticks, marks a question cancelled) and publishes it.
   The answer PDF is also the correction document (rule 9). The key can also be entered by hand. A student sees the key
   **only once it is published AND their own submission is GRADED** (otherwise they could copy the
   key into their official submission).
4. "Grade me" on a submission grades it, freezes it (no more edits), shows the **report**: the score,
   then every question with the student's choices and the correct ones, marked right, wrong, blank or
   cancelled (a filter shows the mistakes only); it unlocks the correction document for that student.
   The submission score is the student's official score. The exam then moves to the practice tab.
5. **PracticeAttempt** = unlimited retakes, available only once the student's submission is GRADED.
   Each attempt starts blank, autosaves, and is graded with "Grade me", which shows the same report.
   The student picks the exam to practise, or taps **"Au hasard"**: the app picks one of their graded
   exams at random (not the one just practised when there is a choice). Only the student sees their
   practice attempts; the trainer never does, and they never count in the trainer's figures.
6. Grading is all-or-nothing. A question is correct only if the selected options exactly match the key.
   Blank = wrong. Cancelled questions are left out.
   `score = correct count`, `total = question_count − cancelled count`.
   If every question is cancelled (`total = 0`), the UI shows "—" instead of a score.
7. If the key changes after publication (a fix or a cancellation), every graded submission and practice
   attempt of that exam is re-graded automatically.
8. The trainer and assistants see submissions only: score per student, "in progress" (started, not
   graded, no score) or "not attempted"; **each student's answers** next to the key; the error rate
   per question, computed over GRADED submissions only and **shown with the question's text** and the
   most chosen wrong option; a CSV export. A **dashboard** shows where students fail: per exam
   (participation, average, questions worst first: "60 % des étudiants se sont trompés") and per
   topic across the formation's exams, so the trainer knows which lessons to reinforce.
9. OWNER and ASSISTANT can always open the correction document. A student can open it only once
   their submission is graded.
10. Changing an exam:
    - before publishing: everything (questions, QCM file, re-run the extraction);
    - after publishing, until the first submission exists: the questions can still be edited by hand;
    - **once any submission exists, the questions (and the QCM file) are locked**. A wrong question
      is then handled by **cancelling it in the key** (rule 7 re-grades);
    - publishing the exam and publishing the key are one-way (no unpublish). The key itself stays
      editable (rule 7).
11. AI-generated QCMs come later.
12. **Student tabs:** "Examens" (published exams not graded yet: à faire, en cours, en attente du
    corrigé, or "Me corriger" once the key is out), "Entraînement" (the exams they were graded on:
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
                status IN_PROGRESS|GRADED, score, total, started_at, graded_at)
  at most one IN_PROGRESS per (exam_id, student_id)   -- partial unique index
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
   embedded).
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
   test PDF's options are flagged too ("ce fichier ressemble à un corrigé").

### 4.2 Review and publishing

- OWNER / ASSISTANT review screen: the extracted questions next to the original PDF (react-pdf).
  They can edit the stem, the context and the options; add or remove an option; add, delete or
  reorder a question; re-run the extraction (while the exam is not published); then
  **"Publier le test"**.
- Publishing needs at least one question, and every question valid (as in §4.1.5). The answer key
  can be entered before or after publishing.

### 4.4 Key from the answer PDF

- A separate upload (OWNER / ASSISTANT): the answer PDF, stored as the exam's CORRECTION file (never
  embedded, never shown to a student before their own GRADED submission).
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
  allowed; a sticky progress bar ("12/30 répondues"); a question navigator; a
  "Voir le sujet original" link to the PDF.
- **Key entry:** the same question cards; the trainer ticks the correct options and can mark a
  question cancelled.
- **Result view (report):** the score, then every question with the student's choices and the
  correct ones highlighted, marked right / wrong / blank / cancelled; "Mes erreurs" shows the wrong
  and blank ones only. Same view after a practice attempt.
- **Student tabs** (bottom bar on mobile): Examens, Entraînement (exam list + "Au hasard"), Ma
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
Q&A show COURSE files only. QCM and CORRECTION files are reached through their exam, and file download
checks rule 9 for CORRECTION files.

DOCX is not accepted yet (allowed types: pdf, markdown, plain text). DOCX QCM files will be parsed by
the FastAPI service later.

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
- D-11. AI-generated QCMs come later. The FastAPI service will parse DOCX QCM files later.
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
