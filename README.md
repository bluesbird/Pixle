# Pixle

Guess the famous person hidden in a photo mosaic. Five guesses; each wrong guess or skip reveals more detail.

<p align="center">
  <img src="puzzles/public/bbde88819742bd384112a358/level-01.jpg" alt="Einstein mosaic at detail level 1" width="30%">
  <img src="puzzles/public/bbde88819742bd384112a358/level-03.jpg" alt="Einstein mosaic at detail level 3" width="30%">
  <img src="puzzles/public/bbde88819742bd384112a358/level-05.jpg" alt="Einstein mosaic at detail level 5" width="30%">
  <br>
  <em>Albert Einstein at detail levels 1, 3, and 5.</em>
</p>

**Tip:** Step back to see the face formed by the tiles, not the individual portraits.

One shared puzzle every day at midnight UTC. Solve earlier for more points, or try unscored mosaic and pixelated practice games. No signup required.

**Play the game**: https://pixle.duckdns.org

## Application architecture

<p align="center">
  <img src="docs/assets/pixle-architecture.png" width="100%" alt="Self-hosted Pixle architecture: Caddy routes HTTPS traffic to the React frontend, FastAPI backend, and public puzzle assets; the API accesses PostgreSQL and private puzzle metadata">
</p>

Caddy serves public mosaics; FastAPI handles guesses and game state. The API also reads private puzzle metadata and generates pixelated practice images from original portraits.

## Core gameplay flow

1. Browser opens the daily puzzle (`/api/puzzles/daily`) and current progress.
2. Player submits a guess (`/api/puzzles/{date}/guesses`) or skips (`/api/puzzles/{date}/skip`) with an idempotency UUID.
3. Backend validates and persists the guess atomically in PostgreSQL.
4. UI advances to the next level until win/loss, then shows the target and score.
5. Optional practice games run via `/api/practice/*` without affecting the daily record.

## Technology stack

| Area | Technologies |
| --- | --- |
| Frontend | React, TypeScript, Vite |
| Android app (in development) | Kotlin, Jetpack Compose |
| Backend | Python, FastAPI, SQLAlchemy, Alembic |
| Data | PostgreSQL |
| Image generation and curation | Pillow, NumPy, OpenCV |
| Delivery | Docker Compose, Caddy, GitHub Actions |

## Key decisions

- **Generate daily mosaics offline:** daily games need no image processing. The files are public, so players can bypass reveals by opening finer-level URLs.
- **Keep scoring in the API:** the final guess and score are saved in one database transaction; retrying the same request UUID does not use up another guess.

## App demo

Each guess reveals a more detailed mosaic while keeping guesses and skips visible.

<p align="center">
  <img src="docs/assets/pixle-daily-level-01.png" width="49%" alt="Pixle daily game at detail level 1">
  <img src="docs/assets/pixle-daily-level-02.png" width="49%" alt="Pixle daily game at detail level 2 after one skipped guess">
</p>

<p align="center">
  <img src="docs/assets/pixle-daily-level-03.png" width="49%" alt="Pixle daily game at detail level 3 after two skipped guesses">
  <img src="docs/assets/pixle-daily-level-04.png" width="49%" alt="Pixle daily game at detail level 4 after an incorrect guess">
</p>

After the game, the original portrait, target, score, and guess history are shown.

<p align="center">
  <img src="docs/assets/pixle-daily-result.png" width="100%" alt="Finished daily puzzle revealing George Clooney, with 200 points earned in four guesses">
</p>

_See [photo credits](puzzles/public/bbde88819742bd384112a358/credits.md)._

## Local development

### Prerequisites

- Python 3.13, the version the container image and CI use
- Node.js 22+
- PostgreSQL (for full backend behavior)

### 1) Start backend

```powershell
python -m pip install -r requirements-api.txt
$env:DATABASE_URL = "postgresql+psycopg://<user>:<password>@localhost:5432/pixle"
python -m backend.app.manage migrate
$env:COOKIE_SECURE = "false"
python -m uvicorn backend.app.main:create_app --factory --host 127.0.0.1 --port 8000
```

### 2) Start frontend

```powershell
Set-Location frontend
npm ci
npm run dev
```

Open the printed Vite URL. Vite proxies `/api/*` to FastAPI and serves `/puzzles/*` from local public assets.

## Project structure

- [`frontend/`](frontend/README.md) — browser game UI and Playwright tests
- [`android/`](android/README.md) — native Android app, in development
- [`backend/`](backend/README.md) — API, session/game logic, persistence, migrations
- [`people/`](people/README.md) — reviewed portrait dataset and provenance metadata
- [`puzzles/`](puzzles/README.md) — generated public/private puzzle assets and versioning
- [`deploy/`](deploy/) — Caddy snippets and backup/restore scripts

## Quality and validation

- Backend tests: `python -m unittest discover -s backend\tests -v`
- Frontend build + tests (from `frontend`):
  - `npm run build`
  - `npx playwright install chromium`
  - `npm test`
- Android tests, lint + build (from `android`): `.\gradlew testDebugUnitTest lintDebug assembleDebug`

CI runs backend tests, frontend build, Playwright checks, and the Android checks on pushes/PRs.

## Production deployment

Docker Compose runs PostgreSQL, FastAPI, and the static frontend on a VPS. Caddy terminates HTTPS and routes `/` to the frontend, `/api/*` to the API, and `/puzzles/*` to public mosaic assets.

GitHub Actions deploys `main` after backend and frontend checks pass. The API applies Alembic migrations on startup.

See [`DEPLOYMENT.md`](DEPLOYMENT.md) for setup, secrets, backups, and restore steps.
