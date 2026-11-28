# formation-app

An exam-prep platform for Moroccan nursing exam trainings ("formations"). A trainer runs a formation
with its students: course documents, a Q&A over them, and soon multiple-choice tests (QCM) graded
against the trainer's answer key. One formation = one tenant.

*Working name: "formation-app" until the product gets its own.*

- Product, roles, domain model, decisions: [docs/DESIGN.md](docs/DESIGN.md)
- How the code is organised: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)
- How it was stripped down from DocuMind: [docs/REFACTOR_PLAN.md](docs/REFACTOR_PLAN.md)
- End-to-end check: [docs/SMOKE_TEST.md](docs/SMOKE_TEST.md)

**Status:** accounts, formations, members, login links, course documents and the Q&A work, and so do
the exams: the trainer uploads the test PDF (its questions are read by the app, then checked and
published) and the answer PDF (its yellow highlights fill the key); students answer in the app, get
graded with a report of their mistakes, practise again, and follow their progress; the trainer sees
each student's answers and a dashboard of where students fail. A `dev-seed` profile adds an invented
demo exam. Still to do: the decisions E-1 to E-6 (EXAM_PLAN.md §5).

## Stack

Spring Boot 3.4 (Java 17), Spring AI 1.0.0-M6 with OpenAI, PostgreSQL 16 + pgvector, Flyway, Redis 7,
React 19 + Vite 8 + Tailwind 4, a FastAPI side service, Prometheus + Grafana. Everything runs with
Docker Compose.

## Run it locally

1. **Secrets.** Copy `.env.example` to `.env` and fill it with **new** values. Don't reuse DocuMind's:
   tokens signed with the same `JWT_SECRET` would be valid in both apps.
   ```bash
   cp .env.example .env
   openssl rand -base64 32   # JWT_SECRET
   openssl rand -hex 32      # ADMIN_KEY
   openssl rand -hex 24      # POSTGRES_PASSWORD, and the same value in DB_PASSWORD
   # OPENAI_API_KEY: preferably a separate key or project, to see this app's costs apart
   # GRAFANA_ADMIN_PASSWORD: optional (blank = admin)
   ```
2. **Start** (Docker Desktop running):
   ```bash
   docker compose up -d --build
   ```
   | | URL |
   |---|---|
   | Web app | http://localhost:5273 |
   | API | http://localhost:8180 (health: `/actuator/health`) |
   | Grafana | http://localhost:3101 |
   | Prometheus | http://localhost:9190 |
   | Postgres | `localhost:5533`, database and user `formation` |
   | Redis | `localhost:6479` |
   | FastAPI | http://localhost:8101/health |

   The ports are DocuMind's + 100, and the compose project is `formation-app`, so both apps run
   side by side on the same Mac.
3. **First account** (the platform owner, SUPER_ADMIN):
   ```bash
   curl -X POST localhost:8180/api/auth/register-admin -H 'Content-Type: application/json' \
     -d '{"admin_key":"<ADMIN_KEY from .env>","firstName":"…","lastName":"…","email":"…","password":"…"}'
   ```
   Then log in at http://localhost:5273. **Formations** creates a formation with its trainer
   (OWNER), who creates the students and assistants (**Membres**).
4. **Demo exam** (optional, no OpenAI call): with a formation named "Formation de test", its owner
   and a student `student@gmail.com`, start the backend once with the `dev-seed` profile:
   ```bash
   SPRING_PROFILES_ACTIVE=dev-seed docker compose up -d backend
   ```
   It adds "Test de démonstration (dev-seed)": published, its key published (one question
   cancelled), and the student's submission graded. Later starts with the profile add nothing
   more; the backend log says `dev-seed:` and what it did (EXAM_PLAN.md slice 5).

## Tests

```bash
# unit and web-layer tests: no database needed
cd backend && ./mvnw test -DexcludedGroups=db

# everything: the tests tagged "db" run against the compose Postgres and Redis, in a database of
# their own (formation_test, never the dev data). Create it once:
docker compose up -d postgres redis
docker compose exec postgres psql -U formation -d formation -c "create database formation_test"
set -a; . ./.env; set +a          # the secrets the application needs
cd backend && ./mvnw test

# frontend
cd my-react-app && npm ci && npm run lint && npm run build

# end to end (stack up)
./scripts/smoke-test.sh
```

## Deploying (nothing is set up)

Every deployment link of DocuMind was removed on purpose (Vercel and Railway configs, the PHOVA
server's compose file, scripts and addresses), so this repo can never deploy over DocuMind. To deploy
it, recreate:

- [ ] **A host** for the backend + database (a VPS with Docker Compose, or managed services) and for
      the frontend (the `my-react-app/Dockerfile` final stage serves the build with `serve`).
- [ ] **A domain and HTTPS** (a reverse proxy such as Caddy or nginx in front of both).
- [ ] **`FRONT_END_URL`**: the web app's public address. It is the extra CORS origin, and login links
      are built with it.
- [ ] **New production secrets**: `JWT_SECRET`, `ADMIN_KEY`, `POSTGRES_PASSWORD`/`DB_PASSWORD`, an
      `OPENAI_API_KEY`, and a `GRAFANA_ADMIN_PASSWORD`. Never the local ones.
- [ ] **Restrict `/actuator/**`.** It is public today (`SecurityConfig`): health details and the
      Prometheus metrics must not be reachable from the internet. Keep `/actuator/health` for the
      proxy if needed, and the rest on the internal network only.
- [ ] **Don't expose** Postgres, Redis, Prometheus, Grafana or FastAPI publicly (bind them to
      `127.0.0.1` or the internal network).
- [ ] **Backups** of the Postgres volume.
- [ ] **A production compose file** (`backend/Dockerfile.prod` builds a JRE image; the dev compose
      runs Maven and the Vite dev server).
- [ ] A **real `X-Forwarded-For` setup** if the rate limits must count clients behind the proxy
      (`RateLimiter` counts per remote address).
