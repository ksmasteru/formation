# Smoke test

Checks that the stripped app works end to end. The API part is automated in
[`scripts/smoke-test.sh`](../scripts/smoke-test.sh); the UI part is a short manual pass.

## Last run

| Date | Result |
|---|---|
| 2026-11-22 | **Not run yet.** Docker Desktop was not running and `.env` still held DocuMind's secrets, so the stack was not started (REFACTOR_PLAN.md §8). The script was syntax-checked and the test PDF checked with PDFBox. |

Record each run here: date, commit, result.

## 0. Prerequisites

1. Docker Desktop running.
2. `.env` at the repo root with **new** values (not DocuMind's): `JWT_SECRET`, `ADMIN_KEY`,
   `POSTGRES_PASSWORD` = `DB_PASSWORD`, `OPENAI_API_KEY` (see `.env.example` and the README).
3. Start the stack and wait until the backend answers:
   ```bash
   docker compose up -d --build
   docker compose logs -f backend      # until "Started BackendApplication"
   curl -s localhost:8180/actuator/health
   # {"status":"UP","components":{"analysisService":{"status":"UP"},"db":{"status":"UP"},…,"redis":{"status":"UP"}}}
   ```

## 1. API (automated)

```bash
./scripts/smoke-test.sh
```

Each line prints `PASS` or `FAIL`; the last line is `SMOKE TEST PASSED` (exit 0) or the number of
failed checks (exit 1). It creates its own accounts (e-mails `…-<timestamp>@smoke.test`), so it can
run again on the same database.

| Step | Checks |
|---|---|
| Register / login | SUPER_ADMIN created with `ADMIN_KEY`; login → access + refresh token |
| Token refresh | refresh → new tokens; the refresh token changed; the old one → 401 |
| Create a formation | `POST /api/admin/formations` with its owner → 201; the owner logs in |
| Add a student | the owner creates a STUDENT account (as the Membres page does) → 201; a login link signs the student in once (second use → 401); before choosing a password every other call → 403; the first password is set |
| Upload a PDF and open it | the owner uploads `docs/smoke/cours-test.pdf` → 200; downloading it returns the same bytes |
| STUDENT restrictions | the student logs in; upload → 403; `GET`/`POST /api/v1/members` → 403; the document list shows the PDF |
| One RAG question | "Quels sont les signes cliniques de la déshydratation ?" → 200 (it waits up to 60 s for the embedding) |
| Tenant isolation | the owner of a second formation gets 404 on the first one's document and student; a student gets 403 on `/api/admin/**` |

## 2. UI (manual, http://localhost:5273)

1. **Log in** as the owner the script printed (or one you made with the API). You land on **Membres**.
2. **Membres → Nouveau membre**: create a student. Open their card: correct the name, then
   **Créer un lien**. Open the link in a private window: it asks for a password (**/bienvenue**),
   then opens **Documents**. Opening the link again says it no longer works.
3. **Importer**: upload a PDF. **Documents**: it is listed; **Aperçu** shows it; **Télécharger** downloads it.
4. **Assistant**: ask a question about the PDF; the answer ends with its sources.
5. As the **student**: the menu shows only Documents and Assistant; `/upload` and `/members` send you
   back to Documents.
6. **Mon compte**: shows the formation; change the password.
7. Log in as the **SUPER_ADMIN**: **Formations** lists the formations; create one with its owner.
8. Reload a page after 15 minutes: the session continues (silent refresh).
