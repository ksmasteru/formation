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
tests (QCM). Students answer and are graded against the trainer's answer key.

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
| Upload / replace / delete an exam and its correction; enter, publish and edit the key | | ✓ | ✓ | |
| See submissions (scores, error rate per question, CSV) | | ✓ | ✓ | own only |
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

1. The trainer (or an assistant) uploads an exam: a QCM file (PDF/DOCX), the number of questions,
   and the number of options (default 5, A–E). Students can take it immediately, and it stays available.
   The exam screen shows the QCM PDF next to the answer grid, on phones too (rendered in the page with
   react-pdf, because Android Chrome does not render PDFs in an iframe).
2. **Submission** = a student's FIRST attempt at an exam. Exactly one per student per exam.
   The student ticks answers on a grid (several options allowed per question). Every change autosaves.
   "Grade me" stays disabled until the answer key is published.
3. Later, the trainer or an assistant uploads the correction document and enters the answer key per
   question. Any question can be marked cancelled. A student sees the key **only once it is published
   AND their own submission is GRADED** (otherwise they could copy the key into their official submission).
4. "Grade me" on a submission grades it, freezes it (no more edits), shows the student's answers vs the
   key, and unlocks the correction document for that student. The submission score is the student's
   official score.
5. **PracticeAttempt** = unlimited retakes, available only once the student's submission is GRADED.
   Each attempt starts blank, autosaves, and is graded with "Grade me". Only the student sees their
   practice attempts; the trainer never does.
6. Grading is all-or-nothing. A question is correct only if the selected options exactly match the key.
   Blank = wrong. Cancelled questions are left out.
   `score = correct count`, `total = question_count − cancelled count`.
   If every question is cancelled (`total = 0`), the UI shows "—" instead of a score.
7. If the key changes after publication (a fix or a cancellation), every graded submission and practice
   attempt of that exam is re-graded automatically.
8. The trainer and assistants see submissions only: score per student, "in progress" (started, not
   graded, no score) or "not attempted"; the error rate per question, computed over GRADED
   submissions only; and a CSV export.
9. OWNER and ASSISTANT can always open the correction document. A student can open it only once
   their submission is graded.
10. Changing an exam once students have started:
    - the QCM file can be replaced until the first submission exists;
    - `question_count` and `option_count` are locked once any submission exists;
    - publishing the key is one-way (no unpublish). The key itself stays editable (rule 7).
11. AI-generated QCMs come later.

## 4. Domain model (to implement in the next task)

Naming:
- The entity is `Exam`, not `Test`, to avoid clashing with JUnit's `@Test`. The UI can still say "Test".
- Option sets are stored as **sorted letter strings** (`"AC"`), so exact-match grading is plain string
  equality. Normalise on every write: uppercase, remove duplicates, sort, reject letters beyond
  `option_count`. A missing key or `""` means blank.

```
Exam(id, tenant_id, title, qcm_file_id, question_count, option_count = 5,
     correction_file_id?, key_published_at?, created_by, created_at)

AnswerKey(exam_id, question_no, correct_options "AC", cancelled boolean)
  PK (exam_id, question_no)

Submission(id, tenant_id, exam_id, student_id, answers jsonb {"1":"AC"},
           status IN_PROGRESS|GRADED, score, total, started_at, graded_at)
  UNIQUE (exam_id, student_id)

PracticeAttempt(id, tenant_id, exam_id, student_id, answers jsonb,
                status IN_PROGRESS|GRADED, score, total, started_at, graded_at)
  at most one IN_PROGRESS per (exam_id, student_id)   -- partial unique index
```

Column notes (types follow the existing codebase, see §5.5):
- `id`, `tenant_id`, `exam_id`, `student_id`, `created_by`, `*_file_id`: varchar UUID strings, like every id today.
- `question_count > 0`. `option_count` defaults to 5. `question_no` runs from 1 to `question_count`.
- `correct_options`: at least one letter, unless `cancelled = true`.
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
- Every new table follows the tenant-isolation pattern (§5.1).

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
but never chunked or embedded, so their content can never reach the Q&A. The document list and the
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
