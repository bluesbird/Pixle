# Pixle

Daily guessing game: name the famous person hidden in a photo mosaic within five guesses.
FastAPI + PostgreSQL backend, React + TypeScript + Vite frontend, a native Android app, and an
offline Python pipeline that generates the mosaics. Start with README.md, then the README in each directory.

## Layout

- `backend/`: the FastAPI code is in `app/`, next to `migrations/` and `tests/`. `main.py` builds the app. `routes.py` stays thin. Code is grouped by feature, not by layer: `games/` holds `daily.py`, `practice.py`, `leaderboard.py` and the `rules.py` they share, and `players/` holds player sessions, sign-in and usernames. `players/` never imports from `games/`. Models live in `database.py`. A leading `_` marks functions and methods that only their own file uses.
- `frontend/src/`: `api.ts` is the only network layer and validates every response with zod. `game.ts` holds the game rules with no React code. `hooks/` own state. `components/` render it.
- `android/`: the Android app, Kotlin and Jetpack Compose. In `app/src/main/java/org/bluesbird/pixle/`, `api/` holds `PixleApi`, the only network code, `game/` the game rules without Android or Compose code, `reminder/` the daily reminder, and `ui/` the screens and ViewModels. It shares only the HTTP API with the website (`docs/adr/0002-native-android-app.md`); `docs/plans/android-app.md` has the open steps.
- `tools/`: offline people curation and mosaic generation.
- `people/`: person metadata collected by scraping scripts and manually curated. Preserve existing manual corrections when updating or regenerating the data.
- `puzzles/`: generated mosaic assets. Regenerate them with `tools/`; never edit generated assets by hand because their hashes are verified on import.

## Architectural constraints

- The server calculates all game state, including guesses, score, and target. Never accept a result from the client.
- Only `puzzles/public/` reaches the browser as static files. Never serve `puzzles/private/` or `people/` as static files, and never import them into the frontend. The one exception is the original portraits, which the API serves through `/api/people/{id}/portrait`.
- Guesses and skips are idempotent by `request_id`. Retries reuse the same UUID.
- Daily boundaries are UTC.
- Practice games live in process memory, so the API runs as a single process.

## Changes that span layers

- Response shape: `backend/app/schemas.py`, `gameSchema` in `frontend/src/api.ts` (including its URL regexes), the mocks in `frontend/tests/mockApi.ts`, and the response models in `android/.../api/Responses.kt` must match. The app ignores fields it does not know.
- Error codes: a new `ErrorCode` in `backend/app/errors.py` needs a message in `MESSAGES_BY_CODE`, both in `frontend/src/api.ts` and in `android/.../api/ErrorMessages.kt`.
- Schema: a change to tables, columns, types, constraints, or indexes in `backend/app/database.py` needs an Alembic migration. With `DATABASE_URL` set to a dev database, run `python -m backend.app.manage migrate`, then `python -m backend.app.manage make-migration --message "..." --autogenerate`. Review the generated file. Autogenerate misses CHECK constraint changes and writes renames as drop + add. `MigrationTests` fails when the migrated schema differs from the models, but like autogenerate it cannot see CHECK constraint changes.

## Commands

From the repository root:

```
python -m unittest discover -s backend/tests          # SQLite; 4 PostgreSQL-only tests skip
python -m unittest discover -s tools -p "test_*.py"
```

From `frontend/`:

```
npm run build                        # tsc type-check + Vite build
npm test                             # Playwright: unit, desktop, mobile (mocked API)
npx playwright test --project=unit   # fast loop for game.ts and api.ts
```

From `android/`:

```
./gradlew testDebugUnitTest lintDebug assembleDebug   # needs the Android SDK, no device
```

For local dev setup, PostgreSQL tests (`PIXLE_TEST_DATABASE_URL`), and the live E2E test (`PIXLE_LIVE_API`), see `backend/README.md`, `frontend/README.md` and `android/README.md`. No linter or formatter is configured, apart from Android's lint.

## Working principles

- Read the code you change and follow the patterns around it before you write anything new.
- Name domain concepts with the terms in `GLOSSARY.md`, in code, comments, docs, and UI text, never with a term from its _Avoid_ lists. The one exception: UI text calls a signed-in player's data an "account" (e.g. "Delete account"), because players look for that word.
- Make the smallest change that solves the problem. Do not add abstractions, layers, or options for cases that do not exist yet.
- For non-trivial tasks, investigate first, write a short plan, and then implement in small steps. Verify each step.
- Keep each module and component focused on one job. Extend an existing module before you create a new one.
- Ask before you add a dependency or make a significant architectural change.
- Handle errors at boundaries. The backend raises `ApiError` with an `ErrorCode`, and the frontend picks its message by code. Skip checks for states that types or database constraints already rule out.
- When you refactor, keep behavior unchanged. Existing tests must pass without edits to their assertions.
- Write tests that check behavior a player or API client can observe. Add or update a test with each behavior change.
- Change only the code the task needs. Match the surrounding style, and leave lines you did not change as they are.
- Order each Python and TypeScript module as imports, then constants, then code. Keep each helper next to the code that uses it, not grouped by visibility. In Python, put an `if __name__ == "__main__"` entry point last.
- When a change touches cookies, browser storage, logging, or analytics, update the privacy text in `frontend/src/AboutPage.tsx`.
- Before you finish, run the backend tests for `backend/` changes, `npm run build && npm test` for `frontend/` changes, and the Gradle command above for `android/` changes. Then review the full diff for unintended changes.
- When explicitly asked to work on an item from a checklist, audit, review, or TODO list, mark it completed (`[x] **Done**`) in the source document once it is implemented and verified, and only then.

## Safety

- Never commit or push unless explicitly asked by the user.
- A push to `main` deploys to production through CI. Never push to `main` unless explicitly asked.
- Never read or print `.env.production`. Never point tests or scripts at the production database.
