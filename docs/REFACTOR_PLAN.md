# Refactor plan: strip DocuMind down to the formation-app base

Written 2026-11-22 (Step 1 audit). Target design: [DESIGN.md](DESIGN.md).
Status: **approved 2026-11-22** (decisions in §2.5) and **executed the same day**: every step is
ticked below, in the commit that did it. **Still to do: the checks that need Docker and the new
secrets (§8).**

## 1. What the audit found

- Folder: `~/Desktop/formation-app`, a copy. The original is `~/Desktop/documind`. This repo has **no
  git remote** and no commits yet.
- The codebase is DocuMind **plus the whole PHOVA / GreenSense 4.0 pump-maintenance app** built on top
  of it: alerts, checks, forms and reports, tasks, the workshop flow, clients and pumps, stock,
  notifications, signatures, photos, and QR verification. Size: 273 main Java classes, ~22,300 lines of
  frontend source. About 80% of it is PHOVA-specific, and almost all of it is deleted.
- **No multi-tenancy exists** (see DESIGN.md §5.1). RBAC is `@PreAuthorize` role checks on 12 roles.
- **Refresh tokens are not rotated** on `/api/auth/refresh` (DESIGN.md PC-4).
- **The RAG endpoint is hardwired to PHOVA pumps** (it rewrites pump names to competitor manuals).
  The generic RAG survives only as commented-out code in `AskService.answerWithAiRag`.
- **The only rate limiter** is a Redis counter inside the public QR-verification endpoint, which is deleted.
- **No migrations**: Hibernate `ddl-auto=update` builds the schema.

### Baseline (before any change)

| Check | Result |
|---|---|
| Backend `./mvnw -B test` | Compiles. 54 tests: 52 pass, 1 skipped (`RagEvalTest`, opt-in with `-Deval=true`), **1 error**: `BackendApplicationTests.contextLoads` cannot reach Postgres at host `postgres` (it boots the full app; Docker was not running). Environmental, and it already failed before this work. |
| Frontend `npm run build` | Passes (one chunk > 500 kB warning). The copied `node_modules` was broken (the copy turned `.bin` symlinks into plain files). I reinstalled it with `npm ci` from the lockfile; only `node_modules/` changed. |
| Frontend `npm run lint` | **Fails before any change: 29 errors, 4 warnings.** 15 errors are in files we keep (unused imports/vars, 2 `react-refresh` export warnings, set-state-in-effect in `SearchPage`). The rest are in files we delete. |
| FastAPI | `GET /health` → `{"status":"ok"}`. Checked in a scratch venv on Python 3.13 with current library versions: the pinned `numpy==1.26`/`pandas==2.2.0` do not install on Python ≥ 3.13, and Docker was off. The Dockerfile uses 3.11. |
| `docker compose up` | **Not checked**: the Docker daemon was not running. |

## 2. Keep / Adapt / Delete / To decide

Paths are relative to the repo root. Backend classes live under
`backend/src/main/java/com/docuMind/backend/` (written `…/` below).

### 2.1 Backend

| | Paths | Reason |
|---|---|---|
| **Keep** | `…/security/JwtService.java`, `JwtAuthenticationFilter.java`, `RefreshToken.java`, `RefreshTokenRepository.java`, `RefreshTokenService.java`; `…/services/CustomUserDetailsService.java`; `…/model/AuthResponse.java`; `…/exception/SessionExpiredException.java`, `UserNotFoundException.java`, `InvalidRoleException.java` | JWT auth + refresh tokens (rotation added in D3) |
| **Keep** | `…/model/FileContent.java`, `DocumentChunks.java`, `VectorType.java`, `FileResponse.java`; `…/repository/DocumentRepository.java`, `FileContentRepository.java`; `…/services/ChunkingService.java`; `…/exception/FileNotFoundException.java`, `FileNotSupportedException.java` | Upload, storage, PDFBox extraction, chunking, pgvector column |
| **Keep** | `…/model/AiResponse.java`, `AskRequest.java`, `RetrievedSource.java`, `enums/AskOutcome.java`, `enums/Verdict.java`; `…/repository/AskInteractionRepository.java`; `…/exception/NoAiResultException.java`, `NoChunksException.java` | RAG Q&A (future "explain this answer") |
| **Keep** | `…/config/RedisCacheConfig.java`, `CacheResetOnStartup.java`, `AsyncConfig.java`, `WebMvcConfig.java`; `…/metrics/RagMetrics.java`, `MetricsCache.java`, `MetricsCacheManager.java`; `…/exception/ErrorFormat.java` | Redis cache, async ingestion, Prometheus RAG metrics |
| **Keep** | `…/BackendApplication.java`, `backend/Dockerfile`, `backend/Dockerfile.prod`, `backend/mvnw*`, `backend/.mvn/`, `backend/prometheus.yml` (rename job), `backend/src/test/java/…/BackendApplicationTests.java` | Build, dev/prod images (no deploy target inside), metrics scrape, context test |
| **Adapt** | `…/model/User.java`, `…/model/enums/UserRole.java`, `…/repository/UserRepository.java` | 4 roles; add `tenant_id`; drop `manager_id`, `worksite`, `signatureId` |
| **Adapt** | `…/controller/AuthController.java`, `…/model/ManagerRegisterForm.java`, `…/model/UserResponseWrapper.java` | `register_manager` becomes "create formation + owner"; `uid`/`tid` claims; refresh rotation |
| **Adapt** | `…/controller/UserController.java`, `…/services/UserService.java`, `…/model/UpdateUserRequest.java` | Drop signature and `/technicians` endpoints; `GET /users` only for SUPER_ADMIN; keep `/me` and password change |
| **Adapt** | `…/model/Team.java`, `…/repository/TeamRepository.java`, `…/services/TeamService.java`, `…/controller/TeamController.java`, `…/model/TeamResponse.java`, `TeamTechnicianForm.java`, `…/exception/TeamException.java` | Manager's team → the formation's members (OWNER creates students/assistants, resets passwords, removes). The task and submission statistics are removed |
| **Delete** | `…/model/TechnicianProfile.java`, `…/model/TechnicianResponseWrapper.java` | A technician's task performance and `GET /users/technicians`; they go in A4, when `TeamService` and `UserController` drop the task statistics |
| **Adapt** | `…/config/SecurityConfig.java` | CORS origin on the new port; drop `/api/public/**`; rename roles |
| **Adapt** | `…/controller/DocumentController.java`, `…/services/DocumentService.java`, `…/services/IngestionService.java`, `…/model/FileEntity.java`, `…/repository/ChunkRepository.java` | Drop EDA, csv/xls, `/ask` (hardcoded e-mail), `/scan`, `/filter` (returns null), delete-by-name. Add `tenant_id`, `kind`, `uploaded_by`, role checks, tenant-scoped search |
| **Adapt** | `…/controller/AskController.java`, `…/services/AskService.java`, `…/model/AskInteraction.java` | Restore the generic RAG, scoped by tenant (+ `kind`). Remove the PHOVA pump rewriting and the `pump` column |
| **Adapt** | `…/services/AnalysisServiceClient.java` | FastAPI skeleton client: replace `analyse()` with `health()`, and wire it into a Spring `HealthIndicator` so it has a real caller |
| **Adapt** | `…/exception/GlobalExceptionHandler.java` | Remove the handlers of deleted exceptions |
| **Adapt** | Redis counter in `…/controller/VerificationController.java` | Extract into a reusable `RateLimiter` before verification is deleted; apply it to `POST /api/auth/login` and `POST /api/v1/ask` |
| **Adapt** | `backend/src/main/resources/application.properties` | App name; datasource host/port/name/user from env; drop `verify.*` and `mail.*` |
| **Adapt** | `backend/pom.xml` | Remove unused deps (below); `<name>`/`<description>` rebrand; add Flyway (D5) |
| **Delete** | EDA: `…/model/DataAnalysis.java`, `AnalysisResult.java`, `…/repository/DataAnalysisRepository.java`, `…/services/DataAnalysisService.java` | CSV/Excel EDA + charts |
| **Delete** | Dead code: `…/model/DocumentResponse.java`, `FileData.java`, `FileRequest.java`, `UploadFile.java`, `UserResponse.java`, `TextCopy.java`, `ReportTemplate.java`, `PumpModel.java`, `technicianFeedback.java`, `…/repository/TextRepository.java` | Unreferenced |
| **Delete** | Alerts (18): `…/**/Alert*.java`, `…/model/enums/Alert*.java` | PHOVA |
| **Delete** | Checks (12): `…/controller/CheckController.java`, `…/services/CheckService.java`, `CheckPdfService.java`, `…/model/CheckPoint.java`, `CheckReport.java`, `CheckReportDocument.java`, `CheckView.java`, their repositories, `enums/CheckPointKind`, `CheckResult`, `CheckVerdict` | PHOVA "levée de doute" |
| **Delete** | Forms and reports (45): `…/**/CheckList*.java`, `…/**/Submission*.java`, `…/**/FormDraft*.java`, `DraftController`, `StructuredAnswers`, `Expertise*`, `ControlSheet`, `SharedReport`, `InspectionFormResponse`, `FormCreationDto`, `FormOptionsResponse`, `enums/AnswerType`, `ChecklistType`, `FormLayout`, `SubmissionStatus`, the `Form*`/`*Answer*`/`InvalidForm`/`InvalidResponse`/`CommentRequired` exceptions | PHOVA checklists and reports. Frees the name `Submission` |
| **Delete** | Tasks (30): `…/**/Task*.java`, `ActiveTasks`, `SentTask`, `ReviewTask(s)`, `TicketSummary`, `InvalidTaskException`, `enums/EventType`, `StepStatus`, `StatusReason`, `CannotHandleReason`, `InconclusiveReason`, `FalseAlarmCause`, `FixType`, `TaskPriority`, `TaskStatus`, `TaskType` | PHOVA work orders |
| **Delete** | Workshop (31): `…/**/Intervention*.java`, `…/**/Quote*.java`, `InvalidInterventionException`, `InvalidQuoteException`, `enums/WorkshopStep`, `PumpArrivalState` | PHOVA workshop flow |
| **Delete** | Registry (13): `…/**/Client*.java`, `…/**/Pump*.java` (except `PumpModel`, above), `Registry*`, `RecordNotFoundException`, `DuplicateRecordException` | PHOVA clients and pumps |
| **Delete** | Stock (13): `…/**/Stock*.java`, `…/**/SparePart*.java`, `enums/ReservationStatus` | PHOVA spare parts |
| **Delete** | Notifications (7): `…/**/Notification*.java` (incl. `NotificationMailer`) | All rules are PHOVA events |
| **Delete** | Images (9): `…/**/Image*.java` | Report photos |
| **Delete** | Signatures (4): `…/services/SignatureService.java`, `…/model/UserSignature.java`, `…/repository/UserSignatureRepository.java`, `…/exception/InvalidSignatureException.java` | Report signatures |
| **Delete** | Verification (4): `…/controller/VerificationController.java`, `…/services/VerificationService.java`, `ReportVerification.java`, `…/model/VerificationResponse.java` | Public QR check of reports |
| **Delete** | `backend/src/main/resources/templates/`, `fonts/` (incl. `OTW.pdf`), `static/` | PDF report rendering, PHOVA/OCP/UM6P logos |
| **Delete** | Tests: `backend/src/test/java/…/services/*Test.java` (11 files) + `src/test/resources/assemblage/` | They cover the deleted PHOVA services; deleted with them |
| **Delete** | pom deps: `spring-boot-starter-thymeleaf`, `openhtmltopdf-pdfbox`, `openhtmltopdf-rtl-support`, `zxing core`, `spring-boot-starter-mail`, `spring-ai-pgvector-store-spring-boot-starter` | Only used by deleted code. The pgvector starter is never used: RAG queries `document_chunks` with native SQL (pgvector itself stays) |
| **Delete** | `backend/API.md`, `HELP.md`, `ask_page_screenshot.png`, `upload_page_screenshot.png`, `src/main/Rapport ASS.pdf`, `.vscode/` | Outdated DocuMind/PHOVA docs and files; replaced by docs/ARCHITECTURE.md |
| **Adapt** | Login links (7): `…/security/LoginLink*.java`, `…/controller/LoginLinkController.java`, `…/model/LoginLinkRequest.java`, `LoginLinkResponse.java`, `…/exception/InvalidLoginLinkException.java` | TD-5: one per student, single-use, 72 h, password set at first login |
| **Delete** | `AskController` `/transcribe`, `/transcribeReport`, `/image` and their `AskService` methods | TD-6 |
| **Delete** | `backend/src/test/java/…/resources/eval/RagEvalTest.java`, `src/test/resources/…/eval/cases.json`, `backend/aiRagtest.sh` | TD-7: PHOVA pump cases; deleted with the PHOVA RAG |

### 2.2 Frontend (`my-react-app/`)

| | Paths (under `src/` unless noted) | Reason |
|---|---|---|
| **Keep** | `components/ui/*` (11), `lib/utils.js`, `ThemeContext.jsx`, `ThemeToggle.jsx`, `keepFocusVisible.js`, `index.css`, `FileItem.jsx`, `FilesList.jsx`, `Ask.jsx`, `authOptions.js` | Shared UI, theme, document item/preview, Ask page |
| **Adapt** | `App.jsx`, `Layout.jsx`, `AppShell.jsx`, `roleTabs.js` | Routes, nav and role tabs for the 4 roles; drop the task badge, fleet simulator, alert store and bell |
| **Adapt** | `apiClient.js`, `AuthContext.jsx`, `main.jsx` | Remove the "TEMPORARY" request log and the `alertStore` import; fix lint |
| **Adapt** | `LoginPage.jsx`, `SignupPage.jsx` | Rebrand (no PHOVA logo); lint |
| **Adapt** | `SearchPage.jsx` (document list), `UploadPage.jsx` | Lint; upload hidden for STUDENT |
| **Adapt** | `AskChat.jsx` | Text-only (no voice, TD-6); generic copy, no pump wording |
| **Adapt** | `Account.jsx` | Keep profile and password change; drop the signature section |
| **Adapt** | `Technicians.jsx` → Members page, `AdminPage.jsx` → Formations page | Member management (OWNER) and formation creation (SUPER_ADMIN) |
| **Adapt** | `managerUi.jsx`, `managerUtils.js`, `teamUtils.js`, `dashboard/primitives.jsx`, `dashboard/tokens.js` | Generic UI helpers used by kept pages. Trim the PHOVA parts, move them under `components/`, and cut the `fleetSimulator` import |
| **Adapt** | `index.html`, `vite.config.js`, `package.json`, `Dockerfile`, `public/favicon.svg` | Title, theme storage key, port, remove Railway/ngrok hosts, deps |
| **Delete** | EDA: `DataVisualisor.jsx`, `AnalysisPanel.jsx` | CSV/Excel charts |
| **Delete** | Duplicate or broken: `MyFilesPage.jsx` (broken imports), `FileList.jsx`, `UploadedFiles.jsx`, `SearchContent.jsx` (calls an endpoint that returns null), `SearchUsersPage.jsx` | Dead or duplicates of kept pages |
| **Delete** | Fleet and registry: `Dashboard.jsx`, `dashboard/*` (except the two adapted files), `Pumps.jsx`, `PumpHistory*.jsx`, `PumpPanels.jsx`, `PumpRecord.jsx`, `FleetCards.jsx`, `MaintenanceCards.jsx`, `Clients.jsx`, `ClientPicker.jsx`, `Equipments.jsx`, `fleetSimulator.js`, `pumpStates.js`, `registry.js` | PHOVA |
| **Delete** | Alerts and checks: `AlertDetail.jsx`, `AlertFeed.jsx`, `FieldAlerts.jsx`, `CheckOrder.jsx`, `CheckReport*.jsx`, `RepairCheckCard.jsx`, `alertContent.js`, `alertStore.js`, `checkReport.js` | PHOVA |
| **Delete** | Tasks: `Tasks.jsx`, `TaskScreen.jsx`, `AssignTask.jsx`, `Orders.jsx`, `Review.jsx`, `ReviewReport.jsx`, `TechnicianProfile.jsx`, `taskCounts.js` | PHOVA |
| **Delete** | Forms and reports: `Forms.jsx`, `InspectionForm.jsx`, `ReportForm.jsx`, `ReportWizard.jsx`, `ReportV2Fields.jsx`, `ReportsPage.jsx`, `reportV2.js`, `expertiseForm.js`, `expertiseComplet.js`, `ControlSheets.jsx`, `OpenTickets.jsx`, `DossierButton.jsx`, `photoUtils.js`, `AuthPhoto.jsx`, `SignaturePad.jsx`, `VerifyReport.jsx` | PHOVA |
| **Delete** | Workshop: `Workshop*.jsx` (9), `FinalCheckGuide.jsx`, `RoleHome.jsx`, `workshopUtils.js` | PHOVA |
| **Delete** | Stock: `Stock.jsx` | PHOVA spare parts |
| **Delete** | Notifications: `NotificationBell.jsx`, `notifications.js` | TD-8 |
| **Delete** | Branding and assets: `PhovaLogo.jsx`, `assets/*` (PHOVA logo and banner, `HDX.pdf`, `hes-saqu_stage.pdf`, unused template images), `App.css` (unused), `public/` except `favicon.svg` (pump photos, `expertise/`, `convocation.pdf`, an invoice and a receipt PDF) | PHOVA branding. Personal documents are served publicly by Vite |
| **Delete** | `my-react-app/vercel.json`, `railway.json`, `docker-compose.yml` (front-only, port 5173), `README.md` (Vite template) | Deploy links / duplicate compose / template |
| **Delete** | deps: `recharts`, `react-select`, `tailwind` (a different package from `tailwindcss`, never imported) | Only used by deleted pages / unused |
| **Adapt** | `LinkLogin.jsx` + route `/t/:token` | TD-5: after a link sign-in, the student must set a password |
| **Delete** | `useVoiceInput.js` | TD-6 |
| **Keep** | deps `react-pdf`, `pdfjs-dist` | TD-9: the exam screen will render the QCM PDF on phones |

### 2.3 FastAPI (`analysis-service/`)

| | Paths | Reason |
|---|---|---|
| **Keep** | `analysis-service/dockerfile`, `GET /health` in `main.py` | Skeleton; it will parse DOCX QCM files later |
| **Adapt** | `main.py` → app + `/health` only; `requirements.txt` → `fastapi`, `uvicorn`, `python-multipart` | Drops pandas/numpy/matplotlib/seaborn/openpyxl; also fixes the Python ≥ 3.13 install failure |
| **Delete** | `POST /analyse`, `generate_rich_summary`, `fig_to_base64` | EDA + charts |

### 2.4 Repo and infrastructure

| | Paths | Reason |
|---|---|---|
| **Keep** | `postgres/` (pgvector image + `CREATE EXTENSION vector`), `grafana/` (rename the dashboard title), `docker-compose.override.yml` | Database, metrics dashboard, dev mounts |
| **Adapt** | `docker-compose.yml` | New project name, ports, DB name; no fixed `container_name` (§4); read only `.env` (not `backend/.env.local`, which holds DocuMind's secrets and would override `.env`) |
| **Adapt** | `.claude/settings.local.json` (local, not committed) | Risk 6: the `docker rm *` / `docker volume *` pre-approvals are removed (done 2026-11-22) |
| **Create** | `.gitignore` (root), `.env.example`, `README.md`, `CLAUDE.md`, `docs/ARCHITECTURE.md`, `docs/SMOKE_TEST.md` | Requested deliverables |
| **Delete** | `docker-compose.server.yml`, `docker-compose.prod.yml`, `.env.server.example`, `SERVER_SETUP.md`, `SERVER_ACCESS.md`, `scripts/` (`init-server.sh`, `backup-db.sh`, `restore-check.sh`, seeds, `e2e-reports.mjs`) | The PHOVA production VPS (its IP is hardcoded), project name `documind`, PHOVA accounts |
| **Delete** | `forms/` (PHOVA form JSON; its Postman collection points at the production server), `rapport_ecrans/`, `work_orders.png`, `employees.csv` | PHOVA content / EDA sample data |

### 2.5 Decisions (approved 2026-11-22)

| # | Question | Decision |
|---|---|---|
| TD-1 | APP_NAME (and its slug). | Keep the placeholder names `formation` (DB) / `formation-app` (compose project). The name comes before D4; if it hasn't, D4 uses **"formation-app"**. |
| TD-2 | Tenancy model. | **(B)** `users.tenant_id`: one formation per account. Services read the tenant **only through `CurrentUser.tenantId()`**, never `user.getTenantId()`, so moving to a membership table (C) later touches one place. |
| TD-3 | When to build tenancy. | In this task (D2). |
| TD-4 | Refresh rotation + several sessions + 15-minute access token. | Yes, in D3. |
| TD-5 | Login links. | **Keep**, but: one link per student, single-use, expires after 72 h, and the student must set a password at first login (links are sent over WhatsApp and get forwarded). Step D3b. |
| TD-6 | Voice transcription and photo-question endpoints. | Delete. |
| TD-7 | RAG eval harness with PHOVA cases. | Delete. |
| TD-8 | Notifications. | Delete. |
| TD-9 | `react-pdf` / `pdfjs-dist`. | **Keep**: the exam screen will show the QCM PDF next to the answer grid on phones, and Android Chrome doesn't render PDFs in an iframe. |
| TD-10 | Baseline commit contents. | Exclude `.env*` and the personal/proprietary files listed in A0. **After D6, create an orphan branch `main-clean`** with the final tree as a single commit, so no PHOVA code appears in its history (step E1). Keep the step-by-step branches; delete nothing until confirmed. |
| TD-11 | Java package `com.docuMind.backend`. | Keep. |
| TD-12 | Focused tests. | Yes: STUDENT gets 403 on upload and members, refresh rotation, and a **cross-tenant test**: a user of formation A gets 404 on a document of formation B. |
| Risk 6 | `docker rm *` / `docker volume *` pre-approvals. | Removed from `.claude/settings.local.json`. |
| Risk 3 | Public `/actuator/**`. | Add "restrict /actuator/**" to the README deploy checklist. |

From DESIGN.md (D-13 to D-23): PC-1 to PC-6 approved, with PC-2 stricter: **only COURSE files are
ingested**. ASSISTANT can upload and delete course documents (Q4). Only OWNER manages members.

## 3. Step order (Step 2)

Each step is one commit. **Gate after every step:**
- Backend: `./mvnw -B test` green. Until A2, `contextLoads` is expected to fail the same way as the
  baseline. From A2 on it must pass, with `docker compose up -d postgres redis` running.
- Frontend: `npm run build` green. `npm run lint` errors never go up. From A3 on, kept files have 0
  errors, and **0 errors overall from B14 on**.
- FastAPI: the image builds and `/health` answers (from A2 on, through compose).

The PHOVA backend is one dependency knot: alerts, checks, forms, tasks, workshop, registry, stock,
notifications, images and verification all reference each other in cycles. So it cannot be deleted
feature by feature and still compile. The order is: cut the links from kept code first (A4), remove
each feature's **API and UI** (B5–B14; controllers are leaves), then remove the now-unused **domain
layer** in one commit (C1).
Frontend helper modules (`dashboard/*`, `managerUi`, `workshopUtils`, `alertContent`, …) are deleted in
the step that removes their last importer; the lists below say where that is expected.

| Step | What | Done |
|---|---|:-:|
| **A0** | Root `.gitignore`; baseline commit of the copy on `main`, minus secrets and the TD-10 files (kept on disk until their deletion step, hidden by the local `.git/info/exclude`): the invoice, receipt and `convocation.pdf` in `public/`, `hes-saqu_stage.pdf`, `HDX.pdf`, `fonts/OTW.pdf`, `Rapport ASS.pdf`, the pump photos (`public/*.png`, test `assemblage/`), the screenshots, `rapport_ecrans/`. Rebase `strip-documind` onto it. *Done: `main` = `3de0e35` (525 files); the docs commits were replayed on top* | ✅ |
| **A1** | Remove deployment links: `vercel.json`, `railway.json`, Vite `allowedHosts` (Railway, ngrok), `docker-compose.server.yml`, `docker-compose.prod.yml`, `.env.server.example`, `SERVER_*.md`, `scripts/`, the Postman collection and `server_db_check.sql`. Add `.env.example` (names only). *`forms/quality` + `forms/workshop` JSON stay until C1: `ControlSheetTest`/`FormFilesTest` read them* | ✅ |
| **A2** | Run next to DocuMind: compose `name:`, no `container_name`, new host ports, DB `formation`, datasource from env, CORS + Vite on the new frontend port, Prometheus job name. From here on, `contextLoads` passes. *Config done and `docker compose config` validated; the stack run and `contextLoads` wait for Docker + the new secrets (§8)* | ✅ config / ☐ run |
| **A3** | Fix the 15 baseline lint errors in kept frontend files; remove the `apiClient` debug log. *Also fixed: `SearchPage` searched with the previous keystroke's URL; `FilesList` key on the wrong element. Lint 29 → 14 errors, all in files deleted later* | ✅ |
| **A4** | Cut kept pages loose from PHOVA helper modules: `MicroLabel`/`Panel*` → `components/panel.jsx`, `TONE` → `components/tone.js` (no `fleetSimulator` import; `dashboard/*` re-exports them until deleted), `ROLE_LABEL` → `roleTabs.js`. `Account`, `Technicians`, `TechnicianProfile` no longer import `dashboard/*` or `workshopUtils`. *Changed from the first plan: each B step removes its own hooks from the shell (`AppShell`, `Layout`, `AuthContext`), so the PHOVA pages keep working until their own step; the team code's task statistics are removed in B10* | ✅ |
| **B1** | EDA, end to end: backend classes + endpoint + csv/xls ingestion, FastAPI `/analyse` + requirements, `DataVisualisor`/`AnalysisPanel` + route, `employees.csv`. `AnalysisServiceClient` → `health()` + `HealthIndicator` | ✅ |
| **B2** | DocuMind leftovers: `/files/ask`, `/scan`, `/filter`, `/delete/{name}`, `/user/{id}` (only `UploadedFiles` called it), `IngestionService.answer`, dead DTOs; `SearchContent`, `UploadedFiles`, `MyFilesPage`, `FileList`, `SearchUsersPage` | ✅ |
| **B3** | Generic RAG: restore the generic `answerWithAiRag`, remove the pump rewriting and the `pump` column; TD-6 endpoints; TD-7 eval. *Done: `AskService` rewritten (course-documents prompt, `null` = not covered, the `chunks :` citation kept and unit-tested in `AskServiceTest`); `AskChat` text-only, through `apiClient` so expired tokens refresh. `useVoiceInput.js` stays until its last importers go (B11); their dictation button stops working here* | ✅ |
| **B4** | Extract `RateLimiter` (Redis, fixed window) from `VerificationController`; apply it to login and ask. *Done: `config/RateLimiter` + 429 `TooManyRequestsException`; login 10/min per address and per e-mail, ask 20/min per user (`app.rate-limit.*`); `RateLimiterTest`* | ✅ |
| **B5** | Verification: controller, `/api/public/**` permit, `VerifyReport` + `/verify` routes, `app.verify.max-per-minute` (`app.verify.base-url` stays until C1: `ReportVerification` reads it) | ✅ |
| **B6** | Stock: controller, `Stock.jsx`, nav. *Done after B7* | ✅ |
| **B7** | Workshop: intervention + quote controllers, `Workshop*`, `FinalCheckGuide`, `RoleHome`, the workshop nav links. *Done before B6 (the workshop pages call the stock API). `workshopUtils` stays until its last importers go (B8–B10); the 9 workshop roles keep their forms tabs until B11 and go in D1* | ✅ |
| **B8** | Registry + fleet dashboard: client + pump controllers, `Dashboard`, `dashboard/*` panels, pump/client/equipment pages, `registry.js`. *`fleetSimulator`, `pumpStates`, `dashboard/primitives`/`tokens` stay: the alert pages (B9) still import them* | ✅ |
| **B9** | Alerts: `AlertController`, alert pages (`AlertDetail`, `AlertFeed`, `FieldAlerts`, `CheckOrder`), the alert/fleet hooks in `AppShell` and `AuthContext`, the alert nav links. *The check (levée de doute) API and the check-report components go with the task screens that use them (B10)* | ✅ |
| **B10** | Tasks and checks: task + check controllers, the check-report components and `alertContent`/`alertStore`/`checkReport`/`fleetSimulator`/`pumpStates`/`dashboard/*`, task/order/review/assign pages, `taskCounts` (+ its badges in `Layout`/`AppShell`). Kept team code loses its task statistics: `TeamService` (counts, profile history), `TechnicianProfile.java` → account only, `TechnicianProfile.jsx` keeps account editing / password / removal, `GET /users/technicians` + `TechnicianResponseWrapper` | ✅ |
| **B11** | Forms and reports: checklist, submission and draft controllers; form, report and expertise pages and helpers, `useVoiceInput`; the workshop roles' empty tab lists (they fall back to the technician's until D1). *Lint: 0 problems from here* | ✅ |
| **B12** | Notifications: controller, `NotificationBell`, `notifications.js` (TD-8) | ✅ |
| **B13** | Images: controller (its UI went in B11) | ✅ |
| **B14** | Signatures: `UserController` signature endpoints, the `Account` signature section, `SignaturePad`. Lint must be 0 errors from here | ✅ |
| **C1** | PHOVA domain layer, in one commit: the services, entities, repositories, DTOs, enums and exceptions no endpoint uses any more; their 11 tests; templates, fonts, static; `GlobalExceptionHandler` cleanup; pom deps. *Done: 173 classes, 24 exception handlers, `User.signatureId`, `forms/` JSON, the PHOVA test photos; pom: thymeleaf, openhtmltopdf ×2, zxing, mail. Tests left: `AskServiceTest`, `RateLimiterTest`, `contextLoads`* | ✅ |
| **C2** | Unused deps: npm `recharts`, `react-select`, `tailwind` (`react-pdf`/`pdfjs-dist` stay, TD-9); pom `spring-ai-pgvector-store` starter. Deleted `backend/API.md`, `HELP.md`, the TD-10 files (after checking the original folder has identical copies), the unused assets, `App.css`, the front-only compose file and the Vite template README. *The PHOVA logo stays until the rebrand (D4)* | ✅ |
| **C3** | *Added during execution:* trim the shared frontend helpers to what the pages use: `managerUi` → `components/page.jsx`, `managerUtils` → `lib/format.js`, unused `Panel`/`PanelEmpty`/`tone.js` removed | ✅ |
| **D1** | Roles → `SUPER_ADMIN`, `OWNER`, `ASSISTANT`, `STUDENT` (enum, `@PreAuthorize` strings, JWT default, `roleTabs`, login links) | ✅ |
| **D2a** | Tenant, backend + the pages that use it (so no commit leaves a page broken): `tenant` entity, `users.tenant_id` (drop `manager_id`, `worksite`), `uid`/`tid` JWT claims, `AuthUser` principal + `CurrentUser`; `POST/GET /api/admin/formations` (formation + owner); Team → `/api/v1/members` (OWNER only; 404 across formations); login links scoped to the tenant; self-registration removed (an account outside any formation can't do anything; DESIGN §2.1). Frontend: Members, MemberProfile, Formations pages; sign-up page removed. Test: `MemberAccessTest` | ✅ |
| **D2b** | Documents and RAG scoped by tenant: `TenantOwned`, `files.tenant_id`/`kind`/`uploaded_by`, `document_chunks.tenant_id`, **only COURSE files ingested**, upload/delete for OWNER and ASSISTANT, tenant-checked read (404 across tenants), Q&A over the formation's COURSE chunks; upload hidden for students; French copy on the document pages; tests `DocumentAccessTest` (TD-12, incl. the cross-tenant 404) | ✅ |
| **D2c** | Remaining UI polish. *Folded into D2a (nav labels and sections per role) and D2b (French copy on the document pages)* | ✅ |
| **D3** | Refresh rotation + reuse detection + multi-session + 15-minute access token; tests `RefreshTokenServiceTest` (TD-4, TD-12); tabs sharing the token retry with the one another tab just stored | ✅ |
| **D3b** | Login links (TD-5): one per student, single-use, 72 h, forced password at first login (`users.must_change_password`, `pwd` JWT claim, `PasswordChangeInterceptor` → 403 `PASSWORD_CHANGE_REQUIRED`, `POST /users/me/first-password`). Links move to `POST/DELETE /api/v1/members/{id}/login-link`. Frontend: link section on a student's page (copy, WhatsApp), `/bienvenue` password page. Tests: `LoginLinkServiceTest` + the password-pending case in `DocumentAccessTest` | ✅ |
| **D4** | Rebrand DocuMind / GreenSense / PHOVA → `<APP_NAME>` ("formation-app" if no name yet) (UI text, titles, `index.html`, theme key, `spring.application.name`, pom name, compose, Grafana title, README) (TD-1). *No name was given: "formation-app". New logo mark (`AppLogo.jsx`) and favicon; the palette is kept; the Java package stays (TD-11)* | ✅ |
| **D5** | Flyway `V1__baseline.sql` + `ddl-auto=validate` (§5). *Docker was off, so V1 was generated offline from Hibernate's own DDL for the entities (same naming strategies, PostgreSQL dialect) and checked column by column against it (0 differences); foreign keys added for every `tenant_id`. `file_contents.data` is now `bytea` (an `@Lob` was a PostgreSQL large object that deleting the row left behind). Running it against Postgres waits for Docker (§8)* | ✅ |
| **D6** | Docs: `ARCHITECTURE.md`, `SMOKE_TEST.md` + `scripts/smoke-test.sh` + `docs/smoke/cours-test.pdf`, `CLAUDE.md`, `README.md` (deploy checklist incl. "restrict /actuator/**", items to recreate, secrets to generate); this plan ticked; `DESIGN.md` decisions D-24 to D-29. *The smoke test itself waits for §8* | ✅ |
| **E1** | Orphan branch `main-clean`: the final tree as a single commit (TD-10). `main` and `strip-documind` stay; nothing is deleted until confirmed. *Done from the tree of the commit that ticks this row; if §8 needs fixes, `main-clean` is recreated only with your OK* | ✅ |

## 4. Ports and names (to run next to DocuMind)

DocuMind's compose uses fixed `container_name`s (`backend`, `front_end`, `redis`, `grafana`, …).
Two stacks with the same names cannot run together, so `container_name` is removed and a top-level
`name: formation-app` is set: containers become `formation-app-backend-1`, and volumes
`formation-app_postgres_data`. Inside the compose network the services keep their internal ports
(`backend:8080`, `postgres:5432`), so only the host ports change (+100 each):

| Service | DocuMind (host) | New (host) |
|---|---|---|
| Postgres | 5433 | **5533** |
| Redis | 6379 | **6479** |
| Backend | 8080 | **8180** |
| Frontend (Vite) | 5173 | **5273** |
| FastAPI | 8001 | **8101** |
| Prometheus | 9090 | **9190** |
| Grafana | 3001 | **3101** |

Database: name `formation`, user `formation`, on the new volume. `application.properties` reads
host/port/name/user from env (today only the password comes from env; the rest is hardcoded
`postgres:5432/documind`).

## 5. Database plan

- **There are no migrations to squash or drop.** The schema is created by Hibernate `ddl-auto=update`,
  and `postgres/init/001-enable-vector.sql` enables pgvector.
- The new app gets a **new empty database on a new volume**, so the PHOVA tables never exist there.
  Deleting the entities is enough; no drop migrations are needed.
- **Recommendation: a clean Flyway baseline (D5), after the entities are final.** Add `flyway-core` +
  `flyway-database-postgresql`. `V1__baseline.sql` = `CREATE EXTENSION IF NOT EXISTS vector` + the
  stripped schema, generated once from a fresh `ddl-auto=create` run (`pg_dump --schema-only`) and
  cleaned by hand. Then switch to `ddl-auto=validate`. The exam tables come next as `V2__exams.sql`,
  with the partial unique index and CHECK constraints, which `ddl-auto` cannot manage. `UserRole.java`
  already documents this limit: Hibernate never updates the `users.role` check constraint.
- DocuMind's volumes (`documind_*`) are never touched.

## 6. Risks

1. **Role strings are not compile-checked.** `@PreAuthorize("hasRole('MANAGER')")` (62 uses) and
   `roleTabs.js` keep compiling after a rename and silently deny access. After D1, grep for every old
   role name in the backend and frontend; the smoke test covers each role.
2. **Shared classes.** `GlobalExceptionHandler` references 30+ exceptions. `Verdict` is shared by
   `AskInteraction` (kept) and `CheckReportDocument` (deleted). `dashboard/primitives`/`tokens`,
   `managerUi`/`managerUtils` are used by kept pages and by PHOVA pages. `TeamService` reads tasks
   and submissions. `UserController` uses `SignatureService`. `AuthContext` imports `alertStore`.
   All handled in A4 before any deletion.
3. **Security config and open endpoints today.** Any logged-in user can upload, download any file by
   id, delete any file by id, and delete **every file whose name contains a string**
   (`DELETE /api/v1/files/delete/{name}`). `GET /api/v1/users` lists every account to anyone logged in.
   `/actuator/**` is public (fine locally). Fixed in B2/D2; "restrict /actuator/**" is on the README
   deploy checklist.
4. **Routes.** `ProtectedRoute` relies on `roleTabs.canOpen` and `LOCKED_ROLES`, and an unknown role
   falls back to the technician's tabs. `/uploadedFiles` and `/searchContent` are not protected (deleted in B2).
5. **Cross-module links.** `IngestionService → DataAnalysisService` (csv branch, B1).
   `AskService → DocumentService.searchFile` (pump-manual lookup, B3).
   `AnalysisServiceClient → AnalysisResult` (B1).
6. **Shared Docker daemon.** `.claude/settings.local.json` pre-approved `docker rm *` and
   `docker volume *`, which could remove DocuMind's containers or volumes without a prompt. Those two
   rules are removed. Every docker command in this task is scoped to the `formation-app` compose project.
7. **Copied secrets.** The local `.env` and `backend/.env.local` are DocuMind's (same `JWT_SECRET`,
   `ADMIN_KEY`, DB password, OpenAI key). With the same `JWT_SECRET`, tokens from one app are valid
   in the other. Generate new ones before the first start (README will list them). Never committed.
8. **Docker was off during the audit**, so compose has not been verified yet. Step 2 needs Docker Desktop running.
9. **Only one test survives C1** (`contextLoads`, which needs Postgres + Redis + an `OPENAI_API_KEY` value).
   TD-12 adds focused tests.
10. **Spring AI 1.0.0-M6** is a milestone from `repo.spring.io/milestone`. Kept as is. Upgrading to
    GA (renamed artifacts) is a separate task. Done on 2026-12-19: 1.1.8, for the Google GenAI starters (DESIGN.md D-73).

## 7. Code written during the PHOVA period

Read-only check of the original repo (`~/Desktop/documind`, 103 commits, 2026-06-19 → 2026-11-22;
nothing was modified there).

**Start of the PHOVA period: 2026-10-21 21:27 UTC, commit `a0205a6` ("adding images")**, the first
commit touching `Pump*` / `Task*` files (it adds `PumpModel`, `PumpType`, `TaskController`,
`TaskService`, `TaskRepository`, …). The first `Alert*` file came on 2026-10-28 (`e95b224`), and the
first `Workshop*` file on 2026-11-08 (`fb04eeb`).

### 7.1 KEEP / ADAPT files created after that date (44)

Creation date = the commit that added the file, following renames (`git log --follow --diff-filter=A`).

| Created | Commit | Files | What happens to them here |
|---|---|---|---|
| 2026-10-21 | `a0205a6` | `…/exception/InvalidRoleException.java`, `…/model/ManagerRegisterForm.java` | Kept / rewritten as the formation+owner form (D2a) |
| 2026-10-28 | `e95b224` | `src/AppShell.jsx`, `src/roleTabs.js`, `src/Technicians.jsx`, `src/managerUi.jsx`, `src/managerUtils.js`, `src/ThemeToggle.jsx` | Adapted: nav for 4 roles, Members page, helpers trimmed; `ThemeToggle` kept |
| 2026-10-29 | `7d3bee8` | `…/security/LoginLink.java`, `LoginLinkRepository.java`, `LoginLinkService.java`, `…/controller/LoginLinkController.java`, `…/model/LoginLinkRequest.java`, `LoginLinkResponse.java`, `…/exception/InvalidLoginLinkException.java`, `src/LinkLogin.jsx` | Adapted (TD-5 rules, D3b) |
| 2026-11-09 | `74f86b9` | `src/keepFocusVisible.js` | Kept |
| 2026-11-12 | `d516862` | `components.json`, `jsconfig.json`, `src/components/ui/*` (11; generated by the shadcn/ui CLI), `src/lib/utils.js`, `src/dashboard/primitives.jsx`, `src/dashboard/tokens.js`, `…/controller/VerificationController.java` | shadcn files kept; primitives/tokens trimmed and moved (A4); `VerificationController` deleted (B5), its Redis counter idea re-written as `RateLimiter` (B4) |
| 2026-11-15 | `6779547` | `…/model/Team.java`, `…/repository/TeamRepository.java`, `…/services/TeamService.java`, `…/controller/TeamController.java`, `…/model/TeamResponse.java`, `…/model/TeamTechnicianForm.java`, `…/exception/TeamException.java`, `src/teamUtils.js` | Replaced by the tenant + members code (D2a) |
| 2026-11-16 | `9297909` | `src/Account.jsx`, `src/authOptions.js` | Adapted (signature section removed) / kept |

### 7.2 Created before, modified during the PHOVA period

Number of commits touching the file since 2026-10-21:
`App.jsx` 8, `GlobalExceptionHandler` 6, `Layout.jsx` 5, `UserService` 4, `AuthController` 3,
`User` 3, `LoginPage.jsx` 3, `SignupPage.jsx` 3, `UserRole` 2, `SecurityConfig` 2, `UserRepository` 2,
`UserController` 2, `application.properties` 2, `AuthContext.jsx` 2, `ThemeContext.jsx` 2,
`main.jsx` 2, `index.css` 2, `vite.config.js` 2, `package.json` 2, `AskController` 1, `AskService` 1,
`AskChat.jsx` 1, `apiClient.js` 1, `index.html` 1, `eslint.config.js` 1, `pom.xml` 1.
The other 59 KEEP/ADAPT files have not changed since before 2026-10-21.

### 7.3 Uncommitted changes in the original

12 KEEP/ADAPT files in this copy differ from the original's last commit. They match the original's
working tree, modified 2026-11-21 (uncommitted, so also PHOVA period): `AsyncConfig`, `User`,
`UserRepository`, `UserController`, `GlobalExceptionHandler`, `application.properties`, `pom.xml`,
`App.jsx`, `Layout.jsx`, `AppShell.jsx`, `roleTabs.js`, `Account.jsx`.

## 8. Pending verification (needs Docker + the new secrets)

During the whole execution Docker Desktop was not running, and `.env` still held DocuMind's secrets
(checked by hash, never printed). Following the instruction "if anything is missing, stop and ask",
the stack was never started with them. Everything else was checked at every step: the backend
compiles, 30 unit and web-layer tests pass, and the frontend builds and lints clean. Not yet checked:

| Check | How |
|---|---|
| `docker compose up` starts all 7 services on the new ports | `docker compose up -d --build`, then `docker compose ps` |
| Flyway applies `V1__baseline.sql` and Hibernate validates it | the backend log at startup (`Successfully applied 1 migration`, no `Schema-validation` error) |
| `BackendApplicationTests.contextLoads` passes | the full test command in README.md (Postgres + Redis up) |
| The smoke test passes | `./scripts/smoke-test.sh`, then `docs/SMOKE_TEST.md` §2 by hand; record the run there |
| E1 `main-clean` = the verified tree | recreated only if the checks above need fixes (with your OK, since it replaces the branch) |

Before starting: put new values in `.env` (README.md, "Run it locally"). The copied DocuMind values
are still in `.env` and `backend/.env.local`. The compose file no longer reads `backend/.env.local`,
and you can delete it. The stale `POSTGRES_DB`/`DB_NAME`/`DB_USER`=`documind` lines in `.env` are
overridden by compose and can go too.
