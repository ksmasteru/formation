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
| `controller/` | `AuthController` (`/api/auth/**`), `UserController` (`/api/v1/users`), `MemberController` (`/api/v1/members`), `FormationController` (`/api/admin/formations`), `DocumentController` (`/api/v1/files`), `AskController` (`/api/v1/ask`), `ExamController` (`/api/v1/exams`), `ExamImageController` (a test from photos, D-70; "Vérifier avec Google", D-73), `RagController` (`/api/rag`, the Google Drive sync, D-73), `AnswerKeyController` (`/api/v1/exams/{id}/key`), `AttemptController` (submissions, practice, reports, progress), `ResultsController` (results, analytics, CSV; the Students tab: `/api/v1/students`, `/api/v1/students/{id}/results`) |
| `services/` | `UserService`, `MemberService`, `FormationService`, `DocumentService`, `IngestionService`, `ChunkingService`, `AskService`, `AnalysisServiceClient`, `CustomUserDetailsService`; exams: `ExamService`, `QcmExtractionService` (the reading of a PDF or a Word file (`DocxText`): the standard format by `QcmFormat`, any other layout by the model, `QcmText` for both), `AnswerPdfKeyReader` (key from yellow highlights), `ExamImageService` + `QcmImageReader` + `AiAnswerService` (a test from photos read by a vision model, its answers proposed by the AI, D-70), `GeminiPhotoReader` + `GeminiAnswerService` (the same with Gemini, answering from the Google Drive documents, D-73), `AnswerKeyService`, `AttemptService`, `ResultsService` + `Reports`, `GradingService`, `RegradeService`, `AnswerNormaliser` |
| `security/` | `JwtService`, `JwtAuthenticationFilter`, `AuthUser`, `CurrentUser`, refresh tokens (`RefreshToken*`), login links (`LoginLink*`) |
| `config/` | `GoogleAiConfig` (the OpenAI models `@Primary`, the `geminiChatClient`, the Drive store; D-73), `GeminiKeyDefaults` (a blank Gemini key becomes `not-set`), `SecurityConfig`, `RateLimiter`, `PasswordChangeInterceptor`, `WebMvcConfig`, `AsyncConfig`, `RedisCacheConfig`, `CacheResetOnStartup`, `AnalysisServiceHealthIndicator` |
| `rag/` | the Google Drive reference documents (D-73): `DriveRagIngestionService` (the sync), `DriveVectorStore` (a `SimpleVectorStore` in one JSON file, with an index of its files), `BatchedEmbeddingModel` (Gemini's embeddings in batched calls), `DriveSource` / `GoogleDriveSource` (the folder and its sub-folders, read with a service account), `DriveTexts` (PDF, Word, Google Docs, text), `DriveSyncJob` (a sync every 6 hours, on its own thread; D-74) |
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
| `POST /api/admin/formations/{id}/students` | SUPER_ADMIN | a student account in that formation (D-54) |
| `GET/POST /api/v1/members`, `GET/PUT/DELETE /{id}`, `POST /{id}/password`, `POST/DELETE /{id}/login-link` | OWNER | the formation's assistants and students; creates assistants only (a student: 403, D-54) |
| `GET /api/v1/files?q=` | members of a formation | the COURSE documents |
| `GET /api/v1/files/id/{id}`, `/preview/id/{id}` | members of a formation | download / inline (students: COURSE files only; an exam's PDFs go through `/api/v1/exams`) |
| `POST /api/v1/files/upload`, `DELETE /delete/id/{id}` | OWNER, ASSISTANT | a course document (an exam's PDF: 409, it goes with the exam) |
| `/api/v1/exams/**`, `/api/v1/practice/**` | OWNER, ASSISTANT, STUDENT | exams, key, submissions (`…/submission/submit` sends it, D-57), practice: the table in [EXAM_PLAN.md](EXAM_PLAN.md) slice 1c and slice 7. `GET …/test-pdf` and `…/answer-pdf` are OWNER, ASSISTANT only (D-51) |
| `GET/POST /api/v1/courses`, `GET /api/v1/courses/{id}/file`, `DELETE /api/v1/courses/{id}` | members (upload, delete: OWNER, ASSISTANT) | the "Cours" tab: PDFs by branch and theme, downloaded (D-61) |
| `GET /api/v1/themes` | OWNER, ASSISTANT | the formation's themes per branch, for the suggestions (D-62) |
| `GET /api/v1/bank`, `GET /api/v1/bank/themes/{id}`, `POST /api/v1/bank/generate` | OWNER, ASSISTANT | the question bank by branch and theme, a test generated from it, per theme or mixed (D-65) |
| `GET /api/v1/bank/unclassified`, `POST /api/v1/bank/questions/classify` | OWNER, ASSISTANT | the bank's unclassified questions, one by one; one put in a branch and theme by hand, with its copies in the formation's tests (D-65) |
| `GET /api/v1/bank/platform/{branch}?q=&page=&size=` | OWNER, ASSISTANT | the platform's bank (D-66), a branch's questions not already in the formation's own bank, with the answer the formation gave them, else the platform's; `generate` takes `picks [{themeId, count}]` and `platformPicks [{branch, count}]`, or `mixed {branches: [{branch, themeIds, platform, count}]}` (a count per branch) |
| `POST /api/v1/exams/photos`, `POST`/`GET`/`DELETE /api/v1/exams/{id}/photos[/{page}]`, `POST …/photos/finish` | OWNER, ASSISTANT | a test from photos: collected until "Terminer", then read and its answers proposed (D-70) |
| `POST /api/v1/exams/{id}/photos/verify-google` | OWNER, ASSISTANT | "Vérifier avec Google": the same as `…/finish`, read and answered by Gemini with the Drive documents (D-73); 409 without `GEMINI_API_KEY` |
| `POST /api/v1/exams/{id}/photos/verify-neon` | OWNER, ASSISTANT | "Vérifier avec Gemini Neon": the same as `…/verify-google`, read and answered by `gemini-4-neon` (D-75); 409 without `GEMINI_API_KEY` |
| `POST /api/rag/sync-drive` | SUPER_ADMIN, OWNER | reads the Google Drive folder and its sub-folders again (also done every 6 hours): `{files, added, updated, unchanged, removed, chunks, skipped}` (D-73, D-74); 409 when Gemini or Drive isn't configured, the folder isn't shared with the service account, or a sync is running |
| `POST /api/v1/exams/{id}/classify` | OWNER, ASSISTANT | a whole test's questions put in a branch and their themes (D-65) |
| `POST /api/v1/exams/{id}/publish`, `PUT /api/v1/exams/{id}/results` | OWNER, ASSISTANT | publishing takes the test's title, given last (D-72: until then, its file's name); when the results go out: now or at a date (D-64); `ResultsReleaseJob` releases them every minute |
| `GET /api/v1/notifications`, `…/unread`, `POST …/{id}/read`, `POST …/read-all` | members of a formation | the caller's own notifications (D-60) |
| `GET/POST /api/v1/announcements`, `DELETE /api/v1/announcements/{id}` | members (write, delete: OWNER, ASSISTANT) | announcements to the formation, told through the bell (D-63) |
| `POST /api/v1/ask` | OWNER, ASSISTANT, rate-limited (hidden from students, D-55) | `{question, fileId?}` → an answer from the course documents |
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
  filter `tenant_id` by hand. A row of another formation is a 404. One global table on purpose:
  `platform_question` (D-66), read-only to the formations.
- **Login links** (`LoginLinkService`): for students only, one live link each, single use, 72 h. Only
  the SHA-256 of the token is stored. Signing in with one sets `must_change_password`, and
  `PasswordChangeInterceptor` answers 403 `PASSWORD_CHANGE_REQUIRED` to every call except
  `/users/me` and `/users/me/first-password` until a password is chosen.
- **Rate limits** (`RateLimiter`, Redis, fixed window per minute; calls pass if Redis is down): login
  10 per address and per e-mail, ask 20 per user (`app.rate-limit.*`). Past the limit → 429.

### 2.3 Data

The schema is created by **Flyway** (`backend/src/main/resources/db/migration/`: `V1__baseline.sql`, `V2__exams.sql`, … `V13__exam_images.sql`) and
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
| `exam` | a test: `status` (EXTRACTING / DRAFT / EXTRACTION_FAILED / PUBLISHED), `qcm_file_id` (the test PDF, often with its RÉPONSES section), `correction_file_id` (a highlighted answer PDF, optional), `key_published_at`. Both PDFs are staff-only |
| `exam_question` | PK (`exam_id`, `question_no` 1..n in the PDF's order), `source_no` (printed number), `context`, `stem`, `options` jsonb (2 to 6), `theme_id`, `platform_question_id` (drawn from the platform's bank) |
| `platform_question` | the platform's bank (D-66), **global, no `tenant_id`**: `branch`, `source`, `stem`, `options` jsonb, `correct_options` (null: unknown), `wording` (hash, unique); filled at startup from `resources/platform-bank/*.json` by `PlatformBankImport` |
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

The Google Drive reference documents (D-73) are apart: Gemini embeds them (`gemini-embedding-001`,
768 dimensions) into a JSON file (`app.rag.vector-store-path`, the `rag_data` volume), global to the
platform, used only by "Vérifier avec Google", never by the Q&A. `gemini-helium` reads the photos and
proposes the answers, 10 questions a call, the calls side by side (D-74).

QCM and CORRECTION files are never embedded, so they can't reach the Q&A. They are stored by
`ExamService` (PDF only) and read through the exam endpoints, which check the rules: a student gets
the test PDF once the exam is published, the answer PDF once their own submission is graded.

## 3. Frontend (`my-react-app/src/`)

| File | What |
|---|---|
| `main.jsx`, `App.jsx` | entry; routes and `ProtectedRoute` (sign-in, password-due redirect, `roleTabs.canOpen`) |
| `AuthContext.jsx`, `apiClient.js` | session: access token in memory, refresh token in `localStorage`. On 401, one shared refresh (rotation), retried with another tab's newer token, then the request is replayed |
| `roleTabs.js` | role labels, each role's pages in order of use (a phone shows the first ones), the left menu's groups; STUDENT is the locked role (own pages only) |
| `Layout.jsx`, `AppShell.jsx`, `PhoneNav.jsx` | the frame of every page, for every role (D-76): the header, the left menu from 1024 px (reducible, Ctrl+B), the bar at the bottom under it; pages 1600 px wide at most |
| `HeaderSearch.jsx`, `useWords.js` | the header's search, over the lists the API already gives; it opens a list on its words (`?q=`) |
| `todoCounts.js` | the numbers on the menu's links (tests to check, tests not sent), read every minute from `GET /api/v1/exams` |
| `ConnectionStatus.jsx`, `done.js` | the « Hors connexion » pill; `done("…")`, the « done » messages (one Toaster, in `App.jsx`) |
| `useMinWidth.js` | `useMinWidth(DESK)`: from 1280 px a page shows tables or two panes |
| `LoginPage.jsx`, `LinkLogin.jsx` (`/t/:token`), `FirstPassword.jsx` (`/bienvenue`), `Account.jsx` (`/compte`) | auth and the own account |
| `Courses.jsx` (`/cours`) | everyone: the courses by branch and theme, downloaded; staff upload and delete |
| `NotificationBell.jsx` (in the header) | the caller's notifications, unread count polled every 30 s |
| `Announcements.jsx` (`/annonces`) | everyone: the announcements; staff write and delete them |
| `Formations.jsx` (`/formations`) | SUPER_ADMIN: formations and their owner; new students, each assigned to a formation |
| `Members.jsx` (`/members`), `MemberProfile.jsx` (`/members/:id`) | OWNER: assistants (created here) and students (created by the SUPER_ADMIN), password reset, login links, deletion |
| `SearchPage.jsx` (`/documents`), `FilesList.jsx`, `FileItem.jsx`, `UploadPage.jsx` (`/upload`) | course documents: list, viewer (iframe/blob), download, upload |
| `Ask.jsx`, `AskChat.jsx` (`/ask`) | the Q&A |
| `components/ui/*` | shadcn/ui primitives; `components/page.jsx` (title, back link, errors, empty lists), `components/filters.jsx` (the filters' frame), `components/DeskTable.jsx` (a list as a table), `components/panel.jsx`, `lib/format.js` shared parts |

The UI is in French. Its look and layout follow PHOVA Rapports (D-76); `index.css` holds the theme and the
rules for touch screens: 44 px to touch, 16 px fields, and what sits at the bottom of the screen
(`--bottom-bar`, `--float-bottom`, `.sticky-actions`). A grid with columns only from a breakpoint takes
`grid-cols-1` too, or a long line makes the phone's page wider than the screen. `react-pdf` / `pdfjs-dist` are configured (worker URL in `App.jsx`) for the
coming exam screen (Android Chrome doesn't render PDFs in an iframe, DESIGN D-23). The document
viewer still uses an iframe.

### 3.1 Exams (`my-react-app/src/exams/`, shared parts in `components/exam.jsx`, `lib/exams.js`)

Students: `StudentExams` (/examens), `AttemptPage` (answering, for the
submission and practice; autosave one save at a time; no PDF), `ReportPage` (the report after "Me corriger",
also the trainer's view of a student's copy, with the PDFs for staff only; the student's "Télécharger en PDF",
made by `ReportPdfWriter` on the server, D-67), `PracticePage` (/entrainement, "Au hasard"),
`ProgressPage` (/progression). Trainer and assistants: `Students` (/etudiants) and `StudentPage` (/etudiants/:id: a
student's tests and copies), `ReviewTests` (/resultats, the "Tests" tab: the published tests, then
`ExamResults` /resultats/:id and a copy /resultats/:id/:studentId; the drafts to check on top), `StaffExams`
(/tests, "Importer des tests": upload only, with a branch and a theme, no title (D-72); a file or photos, `PhotoExam` collecting them, D-70), `QuestionBank` (/tests/banque),
`GenerateTest` (/tests/generer), `ExamEditor`
(/tests/:id: the answers as a list with "Réviser les réponses", each question with its ticked answer next to the PDF, "J'ai vérifié" before publishing), `ExamResults` (/tests/:id/resultats), `Dashboard`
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
| `QcmFormatTest`, `QcmTextTest`, `QcmExtractionServiceTest`, `AnswerPdfKeyReaderTest`, `DocxTextTest` | the standard format and its RÉPONSES section, section titles, headers and footers, the model's path (mocked; never the RÉPONSES section), the key from highlights; Word files (automatic numbering, tables, tracked deletions, no DTD) |
| `AccountRulesTest` (web layer, real security chain) | students created by the SUPER_ADMIN only, assistants by the OWNER; the assistant (Q&A) refused to students |
| `ExamFlowTest` (`@Tag("db")`, HTTP against `formation_test`) | the exam flow, roles, cross-tenant 404, the key after grading and no PDF for students, a standard-format upload with no model call, practice, re-grade, question locks, concurrent first saves |
| `DemoExamTest`, `DevSeedTest` (`@Tag("db")`) | the dev seed's content and PDF; seeded once only, seen through the student's and the owner's endpoints |
| `GoogleVerificationTest`, `DriveRagIngestionServiceTest`, `DriveVectorStoreTest`, `DriveTextsTest` | "Vérifier avec Google" (Gemini mocked): the same outcome as OpenAI's, the photos inline, the Drive excerpts and their source in the answer prompt, the warning without documents, the schemas Gemini's SDK accepts, the batches asked side by side (a failed one loses only its questions), every question's best excerpt first and a passage once, the answering model; the sync (sub-folders and their paths, a file or folder in two folders once, the depth limit, only what changed, what left the folder, a failed embedding keeps the old chunks, a busy Gemini waited for, saved as it goes, the 404 naming the service account), batched embeddings, the JSON file after a restart |
| `GoogleAiConfigTest`, `ChatModelMockOverrideTest` | the real auto-configurations of both providers: the app starts with no or a blank Gemini key, the existing services keep OpenAI; `@MockitoBean ChatModel chatModel` still replaces the one they get |
| `BackendApplicationTests.contextLoads` (`@Tag("db")`) | the whole context, Flyway and Hibernate's validation against real Postgres + Redis, database `formation_test` (README, Tests) |

End to end: `scripts/smoke-test.sh` ([SMOKE_TEST.md](SMOKE_TEST.md)).

## 6. Known limits (next tasks)

- Exams: built (EXAM_PLAN.md slices 1 to 6). Open: E-1 to E-6 (deleting a published exam or a student who took one, long exams, figures). A question's topic can't change once a student has started (it goes with the question edits).
- Scanned PDFs are not read (no OCR): the trainer exports the Word file to PDF, or enters the questions by hand.
- The document viewer uses an iframe (no PDF on Android Chrome); use react-pdf there and on the exam screen.
- Deleting a member deletes the account; a student who has a submission can't be deleted (409) until
  blocking vs anonymising is decided (DESIGN.md D-24, EXAM_PLAN.md E-2).
- No vector index on `document_chunks.embedding` (fine at this size; add HNSW when a formation has thousands of chunks).
- Spring AI 1.1.8 is built against Spring Boot 3.5; it runs on 3.4.5 here (the tests pass). The milestone
  repositories in `pom.xml` are no longer needed by it.
- The Drive store (D-73) is held in memory and rewritten whole every 10 files of a sync and at its end:
  fine for a few hundred documents; past that, a global pgvector table. Scanned PDFs are not read.
  A file moved to another Drive folder keeps the path it was indexed with until it changes.
- `spring.jpa.open-in-view` is on (Spring Boot's default).
