# formation-app — Architecture

How the code is organised **today**, after the DocuMind strip-down (2026-11-22). The target product
and its domain model are in [DESIGN.md](DESIGN.md); read that first. The history of the strip-down
is in [REFACTOR_PLAN.md](REFACTOR_PLAN.md).

## 1. The pieces

| Service (compose) | What | Host port | In the network |
|---|---|---|---|
| `backend` | Spring Boot 3.4.5, Java 17 (`backend/`) | 8180 | `backend:8080` |
| `front_end` | React 19 + Vite 8 dev server (`my-react-app/`) | 5273 | — |
| `postgres` | PostgreSQL 16 + pgvector (`postgres/`), database `formation` | 5533 | `postgres:5432` |
| `redis` | Redis 7: caches and rate limits | 6479 | `redis:6379` |
| `analysis-service` | FastAPI skeleton (`analysis-service/`): `/health` only | 8101 | `analysis-service:8001` |
| `prometheus` | scrapes `backend:8080/actuator/prometheus` | 9190 | — |
| `grafana` | the "formation-app - RAG Pipeline" dashboard (`grafana/`) | 3101 | — |

The compose project is `formation-app` (containers `formation-app-<service>-1`, volumes
`formation-app_<volume>`), so it runs next to DocuMind on the same machine. In development the
browser only talks to Vite (5273), which proxies `/api` to the backend.

## 2. Backend (`backend/src/main/java/com/docuMind/backend/`)

The Java package keeps DocuMind's name (`com.docuMind`, decision TD-11).

| Package | Contents |
|---|---|
| `controller/` | `AuthController` (`/api/auth/**`), `UserController` (`/api/v1/users`), `MemberController` (`/api/v1/members`), `FormationController` (`/api/admin/formations`), `DocumentController` (`/api/v1/files`), `AskController` (`/api/v1/ask`), `ExamController` (`/api/v1/exams`), `AnswerKeyController` (`/api/v1/exams/{id}/key`), `AttemptController` (submissions, practice, reports, progress), `ResultsController` (results, analytics, CSV) |
| `services/` | `UserService`, `MemberService`, `FormationService`, `DocumentService`, `IngestionService`, `ChunkingService`, `AskService`, `AnalysisServiceClient`, `CustomUserDetailsService`; exams: `ExamService`, `QcmExtractionService` + `QcmText` (questions from the test PDF), `AnswerPdfKeyReader` (key from the answer PDF's highlights), `AnswerKeyService`, `AttemptService`, `ResultsService` + `Reports`, `GradingService`, `RegradeService`, `AnswerNormaliser` |
| `security/` | `JwtService`, `JwtAuthenticationFilter`, `AuthUser`, `CurrentUser`, refresh tokens (`RefreshToken*`), login links (`LoginLink*`) |
| `config/` | `SecurityConfig`, `RateLimiter`, `PasswordChangeInterceptor`, `WebMvcConfig`, `AsyncConfig`, `RedisCacheConfig`, `CacheResetOnStartup`, `AnalysisServiceHealthIndicator` |
| `model/` | entities `Tenant`, `User`, `FileEntity`, `FileContent`, `DocumentChunks`, `AskInteraction`, `Exam`, `ExamQuestion`, `AnswerKey`, `Submission`, `PracticeAttempt`; superclasses `TenantOwned`, `BaseAttempt`; DTOs `AccountForms`, `ExamForms`, `ResultForms`, `FileResponse`, `AuthResponse`, `AiResponse`, `AskRequest`, `LoginLinkResponse`; enums `UserRole`, `FileKind`, `AskOutcome`, `Verdict`, `ExamStatus`, `AttemptStatus` |
| `repository/` | Spring Data repositories, every lookup scoped by tenant |
| `exception/` | `GlobalExceptionHandler` maps the app's exceptions to HTTP codes (`ErrorFormat` body: `message`, `errors` for field errors) |
| `metrics/` | `RagMetrics` (Prometheus counters and timers), cache hit/miss through `MetricsCacheManager` |
| `seed/` | `DevSeed` (profile `dev-seed` only: the invented `DemoExam`, published with its key and a graded submission, in an existing formation; EXAM_PLAN.md slice 5) |

### 2.1 Endpoints

| Endpoint | Who | What |
|---|---|---|
| `POST /api/auth/register-admin` | holder of `ADMIN_KEY` | creates a SUPER_ADMIN |
| `POST /api/auth/login` | public, rate-limited | `{email, password}` → `{accessToken, refreshToken, Role, mustChangePassword}` |
| `POST /api/auth/link` | public | `{token}` of a login link → the same, `mustChangePassword: true` |
| `POST /api/auth/refresh` | public | `{refreshToken}` → new access **and** refresh token (rotation) |
| `POST /api/auth/logout` | public | `{refreshToken}` → that session ends |
| `GET /api/v1/users/me`, `POST /me/password`, `POST /me/first-password` | any signed-in user | own account; password change; first password after a login link |
| `GET /api/v1/users` | SUPER_ADMIN | every account |
| `GET/POST /api/admin/formations` | SUPER_ADMIN | formations; a new formation with its owner |
| `GET/POST /api/v1/members`, `GET/PUT/DELETE /{id}`, `POST /{id}/password`, `POST/DELETE /{id}/login-link` | OWNER | the formation's assistants and students |
| `GET /api/v1/files?q=` | members of a formation | the COURSE documents |
| `GET /api/v1/files/id/{id}`, `/preview/id/{id}` | members of a formation | download / inline (students: COURSE files only; an exam's PDFs go through `/api/v1/exams`) |
| `POST /api/v1/files/upload`, `DELETE /delete/id/{id}` | OWNER, ASSISTANT | a course document (an exam's PDF: 409, it goes with the exam) |
| `/api/v1/exams/**`, `/api/v1/practice/**` | OWNER, ASSISTANT, STUDENT | exams, key, submissions, practice: the table in [EXAM_PLAN.md](EXAM_PLAN.md) slice 1c |
| `POST /api/v1/ask` | members of a formation, rate-limited | `{question, fileId?}` → an answer from the course documents |
| `GET /actuator/health`, `/actuator/prometheus` | public (restrict before deploying) | health (db, redis, analysisService), metrics |

### 2.2 Security

- **Access token** (jjwt, HS256, `JWT_SECRET`), 15 minutes. Claims: `sub` (e-mail), `role`
  (`ROLE_<UserRole>`), `uid` (users.id), `tid` (tenant id, absent for SUPER_ADMIN), `pwd` (a password
  is due). `JwtAuthenticationFilter` turns them into an `AuthUser` principal on each request, with
  no database lookup.
- **Refresh token**: 32 random bytes, 7 days, one per session, several sessions per user. Rotated on
  every refresh. A rotated token presented again more than 30 s later revokes all of the user's
  sessions (`RefreshTokenService`).
- **Roles**: `@EnableMethodSecurity` + `@PreAuthorize` on controllers; `/api/admin/**` is also
  SUPER_ADMIN-only in `SecurityConfig`. Forbidden → 403.
- **Tenant isolation** (DESIGN.md §5.1): services read the tenant only through
  `CurrentUser.tenantId()`, which is 403 for an account with no formation. Tenant-owned entities
  extend `TenantOwned`. Repositories query with `…AndTenantId`, and the pgvector native queries
  filter `tenant_id` by hand. A row of another formation is a 404.
- **Login links** (`LoginLinkService`): for students only, one live link each, single use, 72 h. Only
  the SHA-256 of the token is stored. Signing in with one sets `must_change_password`, and
  `PasswordChangeInterceptor` answers 403 `PASSWORD_CHANGE_REQUIRED` to every call except
  `/users/me` and `/users/me/first-password` until a password is chosen.
- **Rate limits** (`RateLimiter`, Redis, fixed window per minute; calls pass if Redis is down): login
  10 per address and per e-mail, ask 20 per user (`app.rate-limit.*`). Past the limit → 429.

### 2.3 Data

The schema is created by **Flyway** (`backend/src/main/resources/db/migration/`: `V1__baseline.sql`, `V2__exams.sql`, `V3__topics_and_warnings.sql`) and
checked by Hibernate at startup (`ddl-auto=validate`). An entity change needs a new migration.

| Table | Notes |
|---|---|
| `tenant` | a formation |
| `users` | `tenant_id` (null for SUPER_ADMIN), `role`, `must_change_password`, password audit (`password_set_by/at`) |
| `refresh_tokens`, `login_links` | sessions and links, FK to `users` |
| `files` | metadata; `tenant_id`, `kind` (COURSE / QCM / CORRECTION), `uploaded_by` |
| `file_contents` | the bytes (`bytea`), same id as `files` |
| `document_chunks` | COURSE files only: 500-word chunks (100 overlap), `embedding vector(1536)`, `tenant_id` |
| `ask_interaction`, `ask_interaction_source` | each Q&A question: answer, outcome, the chunks given and which ones were used |
| `exam` | a test: `status` (EXTRACTING / DRAFT / EXTRACTION_FAILED / PUBLISHED), `qcm_file_id` (test PDF), `correction_file_id` (answer PDF), `key_published_at` |
| `exam_question` | PK (`exam_id`, `question_no` 1..n in the PDF's order), `source_no` (printed number), `context`, `stem`, `options` jsonb (2 to 6) |
| `answer_key` | PK (`exam_id`, `question_no`), `correct_options` sorted letters ("AC"), `cancelled` |
| `submission` | a student's first attempt, unique (`exam_id`, `student_id`); `answers` jsonb, `status`, `score`/`total` |
| `practice_attempt` | retakes after a graded submission; at most one IN_PROGRESS per student and exam (partial unique index) |

Ids are UUID strings (varchar).

### 2.4 Documents and the Q&A

1. `DocumentService.store(file, title, kind)`: checks the type (pdf, plain, markdown, 20 MB max),
   stores the metadata and bytes in the caller's tenant.
2. For **COURSE** files only, `IngestionService.ingest` runs `@Async` (`ingestionExecutor`): PDFBox
   text → `ChunkingService` → one OpenAI embedding call (`text-embedding-3-small`) → `document_chunks`.
   A scanned PDF with no text is logged and stays unsearchable.
3. `AskService.answerWithAiRag`: embeds the question (cached 30 days in Redis), takes the 12 closest
   chunks of the formation (cosine `<=>`), and asks `gpt-4o-mini` to answer from them only. The model
   ends with `sources : …` and `chunks : …`; the chunks line is cut and marks the sources used.
   `null` means the documents don't cover the question. Answers are cached 15 minutes. Caches are
   cleared at startup.

QCM and CORRECTION files are never embedded, so they can't reach the Q&A. They are stored by
`ExamService` (PDF only) and read through the exam endpoints, which check the rules: a student gets
the test PDF once the exam is published, the answer PDF once their own submission is graded.

## 3. Frontend (`my-react-app/src/`)

| File | What |
|---|---|
| `main.jsx`, `App.jsx` | entry; routes and `ProtectedRoute` (sign-in, password-due redirect, `roleTabs.canOpen`) |
| `AuthContext.jsx`, `apiClient.js` | session: access token in memory, refresh token in `localStorage`. On 401, one shared refresh (rotation), retried with another tab's newer token, then the request is replayed |
| `roleTabs.js` | role labels, each role's tabs, sidebar sections; STUDENT is the locked role (own pages only) |
| `Layout.jsx`, `AppShell.jsx` | top bar (STUDENT, SUPER_ADMIN), sidebar frame (OWNER, ASSISTANT) |
| `LoginPage.jsx`, `LinkLogin.jsx` (`/t/:token`), `FirstPassword.jsx` (`/bienvenue`), `Account.jsx` (`/compte`) | auth and the own account |
| `Formations.jsx` (`/formations`) | SUPER_ADMIN: formations and their owner |
| `Members.jsx` (`/members`), `MemberProfile.jsx` (`/members/:id`) | OWNER: assistants and students, password reset, login links, deletion |
| `SearchPage.jsx` (`/documents`), `FilesList.jsx`, `FileItem.jsx`, `UploadPage.jsx` (`/upload`) | course documents: list, viewer (iframe/blob), download, upload |
| `Ask.jsx`, `AskChat.jsx` (`/ask`) | the Q&A |
| `components/ui/*` | shadcn/ui primitives; `components/page.jsx`, `components/panel.jsx`, `lib/format.js` shared parts |

The UI is in French. `react-pdf` / `pdfjs-dist` are configured (worker URL in `App.jsx`) for the
coming exam screen (Android Chrome doesn't render PDFs in an iframe, DESIGN D-23). The document
viewer still uses an iframe.

### 3.1 Exams (`my-react-app/src/exams/`, shared parts in `components/exam.jsx`, `lib/exams.js`)

Students (a bottom tab bar on a phone): `StudentExams` (/examens), `AttemptPage` (answering, for the
submission and practice; autosave one save at a time), `ReportPage` (the report after "Me corriger",
also the trainer's view of a student's copy), `PracticePage` (/entrainement, "Au hasard"),
`ProgressPage` (/progression). Trainer and assistants: `StaffExams` (/tests), `ExamEditor`
(/tests/:id: questions next to the PDF, key tab), `ExamResults` (/tests/:id/resultats), `Dashboard`
(/tableau-de-bord). PDFs are shown with react-pdf (`PdfPages`), fetched with the bearer token.

## 4. FastAPI (`analysis-service/`)

`main.py` serves `GET /health` only. The backend calls it through `AnalysisServiceClient` (2 s
timeouts), and Actuator reports it as `analysisService`: UNKNOWN when unreachable, so the backend
stays UP. It will parse DOCX QCM files later.

## 5. Tests (`backend/src/test/`)

| Test | Covers |
|---|---|
| `MemberAccessTest` (web layer, real security chain) | 403 for STUDENT/ASSISTANT on members, 404 across formations |
| `DocumentAccessTest` (web layer + real `DocumentService`) | 403 upload/delete for students, cross-tenant 404, correction hidden, only COURSE ingested, password-pending 403, SUPER_ADMIN has no documents |
| `RefreshTokenServiceTest`, `LoginLinkServiceTest`, `RateLimiterTest`, `AskServiceTest` | rotation and reuse detection, link rules, rate limits, the citation line |
| `AnswerNormaliserTest`, `GradingServiceTest` | answer letters, exact-match grading, cancelled questions |
| `ExamFlowTest` (`@Tag("db")`, HTTP against `formation_test`) | the exam flow, roles, cross-tenant 404, rule 9, practice, re-grade, question locks, concurrent first saves |
| `DemoExamTest`, `DevSeedTest` (`@Tag("db")`) | the dev seed's content and PDF; seeded once only, seen through the student's and the owner's endpoints |
| `BackendApplicationTests.contextLoads` (`@Tag("db")`) | the whole context, Flyway and Hibernate's validation against real Postgres + Redis, database `formation_test` (README, Tests) |

End to end: `scripts/smoke-test.sh` ([SMOKE_TEST.md](SMOKE_TEST.md)).

## 6. Known limits (next tasks)

- Exams: built (EXAM_PLAN.md slices 1 to 5). Open: E-1 to E-6 (deleting a published exam or a student who took one, long exams, figures). A question's topic can't change once a student has started (it goes with the question edits).
- Scanned PDFs are not read (no OCR): the trainer exports the Word file to PDF, or enters the questions by hand.
- The document viewer uses an iframe (no PDF on Android Chrome); use react-pdf there and on the exam screen.
- Deleting a member deletes the account; a student who has a submission can't be deleted (409) until
  blocking vs anonymising is decided (DESIGN.md D-24, EXAM_PLAN.md E-2).
- No vector index on `document_chunks.embedding` (fine at this size; add HNSW when a formation has thousands of chunks).
- Spring AI is the 1.0.0-M6 milestone; upgrading to GA renames the starters.
- `spring.jpa.open-in-view` is on (Spring Boot's default).
