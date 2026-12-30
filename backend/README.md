# Pixle API

FastAPI with SQLAlchemy and PostgreSQL. All gameplay state is server-side; there
is no endpoint accepting a claimed score, guess count, win, or arbitrary outcome.
Daily games persist in PostgreSQL; practice games are held in memory and lost
on API restart. A practice game also expires 24 hours after its last guess or
skip, and each player keeps at most 20; starting another drops their least
recently active game. Finishing a daily game records exactly one score.
For production container deployment and backup/restore procedures, see
[`DEPLOYMENT.md`](../DEPLOYMENT.md).

## Architecture

The backend is one FastAPI process, organized by feature. Each request goes through
a thin route to the feature that answers it, and the feature reads and writes the
database. The code is in `app/`, next to `migrations/` and `tests/`; paths in this
section are relative to `app/`.

```text
Browser
   |
main.py            builds the app and turns errors into responses
   |
routes.py          one short function per URL, no game logic
   |
   +-- games/          daily, practice, leaderboard, rules
   +-- players/        sign_in, player_sessions, usernames
   +-- catalogue.py    people, aliases, puzzle import
   |
database.py        tables

Used throughout:   context.py, schemas.py, errors.py
Command line:      manage.py
```

`games/` asks `players/` who is playing. `players/` never imports from `games/`.
The features read the request and build the response themselves; there is no separate
service layer.

| Module | Job |
|---|---|
| `games/daily.py` | Daily puzzles and games, scores, the daily record |
| `games/practice.py` | Practice games, held in memory |
| `games/leaderboard.py` | Ranks signed-in players by total score |
| `games/rules.py` | Rules shared by the games: won or lost, visible level, win streak |
| `players/player_sessions.py` | The session cookie, and which player a request plays as |
| `players/sign_in.py` | Google sign-in, sign-out, deleting a signed-in player |
| `players/usernames.py` | Random usernames, renaming, the blocklist |
| `catalogue.py` | Matches guesses to people, verifies and imports puzzles |
| `context.py` | Settings, people, portraits and verified puzzles, loaded at startup |
| `schemas.py`, `errors.py` | Request and response formats, error codes |

What happens to a guess in the daily game:

1. `routes.py` receives `POST /api/puzzles/YYYY-MM-DD/guesses`, and `schemas.py` checks the body.
2. `games/daily.py` checks that the date is today and asks `players/player_sessions.py`
   for the player, whose row stays locked until the guess is saved.
3. `catalogue.py` finds the person the guess names.
4. If the request ID was already used for the same guess, the current game is returned unchanged.
5. Otherwise the guess is counted, and `games/rules.py` decides whether the game is won, lost or
   still going.
6. The guess and any score are saved in one transaction, and the updated game is returned.

## Set up PostgreSQL and assign a daily puzzle

Create a PostgreSQL database and user, then run from the project root:

```powershell
python -m pip install -r requirements-api.txt
$env:DATABASE_URL = "postgresql+psycopg://USER:PASSWORD@localhost:5432/pixle"
python -m backend.app.manage migrate
$env:COOKIE_SECURE = "false"
python -m uvicorn backend.app.main:create_app --factory --host 127.0.0.1 --port 8000
```

All daily boundaries are **UTC**. Missing dates are auto-assigned on first access
using a deterministic shuffled cycle over all available targets: one unique portrait
per day for the full cycle length (currently 200), then a new shuffled cycle begins.
Future puzzles are never returned, and guesses are accepted only for the current UTC
date. Optional environment variables:

- `PUZZLE_CYCLE_START_DATE=YYYY-MM-DD` to pin cycle day 1 (defaults to the earliest
  configured puzzle date; if none exists, the first auto-assigned date).
- `PUZZLE_CYCLE_SEED=<string>` to control shuffle deterministically across deploys.

`configure-puzzle` remains available as an explicit override for a specific date.
Repeating an identical assignment is safe; changing a date's puzzle or changing
existing catalogue identities is rejected.

`migrate` runs Alembic: it applies every pending migration, so it creates an
empty database and updates a versioned one. A Pixle schema without
`alembic_version` is not supported: `migrate` stops with "table already exists".
PostgreSQL rolls the migration back; SQLite keeps an empty `alembic_version` table.

Management commands:

```powershell
python -m backend.app.manage migrate
python -m backend.app.manage make-migration --message "add foo" --autogenerate
python -m backend.app.manage rename-player "old username" "new username"
```

`rename-player` gives a signed-in player a new username, for example one that slipped past
the blocklist. It finds the player by username ignoring case and checks the new one with
the same rules as `POST /api/me/username`.

Explicit puzzle configuration imports the private offline manifest and reviewed catalogue,
verifies public asset hashes and provenance, and stores the target reference and
ordered levels in PostgreSQL. At startup, the API reads catalogue metadata and
`puzzles\private\targets.json`, and checks every target's public files against
its private record the same way. It refuses to start on a mismatch, so automatic
assignment only ever uses verified levels.
Original portraits are used for pixelated practice and served through
`/api/people/{person_id}/portrait`; that route is public. The source directories
are not mounted as static files.

## Routes and gameplay contract

| Route | Purpose |
|---|---|
| `GET /api/health` | Database connectivity |
| `POST /api/session` | Create or reuse a player session; returns `{status, signed_in, username}` |
| `GET /api/sign-in/google` | Start a Google sign-in (a browser navigation, answered with a redirect) |
| `GET /api/sign-in/google/callback` | Finish a Google sign-in; Google redirects the browser here |
| `POST /api/sign-in/google/token` | Sign in with an ID token, for the Android app; returns `{status, signed_in, username, first_sign_in}` |
| `POST /api/sign-out` | Play as the browser's anonymous player again (204) |
| `POST /api/me/username` | Change the signed-in player's username; returns `{status, signed_in, username}` |
| `POST /api/me/delete` | Delete the signed-in player with their games, linked identity and username (204) |
| `GET /api/people` | Full catalogue of `{id, name}` suggestions, no target flags |
| `GET /api/people/{person_id}/portrait` | Public original portrait by person ID |
| `GET /api/puzzles/daily` | Today's puzzle and this player's persisted progress |
| `GET /api/puzzles/YYYY-MM-DD` | Available puzzle and this player's progress |
| `POST /api/puzzles/YYYY-MM-DD/guesses` | Validate a guess and advance the game |
| `POST /api/puzzles/YYYY-MM-DD/skip` | Use up one guess and reveal the next level |
| `POST /api/practice/pixelated` | Start an unscored pixelated practice game |
| `POST /api/practice/mosaic` | Start an unscored mosaic practice game on a random pre-generated puzzle |
| `GET /api/practice/{practice_id}` | Retrieve the current practice game state |
| `POST /api/practice/{practice_id}/guesses` | Submit a practice guess |
| `POST /api/practice/{practice_id}/skip` | Skip to the next practice level |
| `GET /api/practice/{practice_id}/level-{n}.jpg` | Authenticated practice mosaic image |
| `GET /api/daily-record` | This player's daily record: finished games, wins, total score |
| `GET /api/leaderboard` | All-time leaderboard of signed-in players: the top 50 and this player's own row |

Puzzle, guess, daily record, and leaderboard routes require the session cookie. Session creation
sets an opaque, HttpOnly, SameSite=Lax cookie scoped to `/api`, retained for one
year. Only its SHA-256 hash is stored; no IP address is used as an identifier.
Keep the cookie between requests and reloads. Clearing it loses access to that
anonymous history. A signed-in player's history comes back by signing in again.
An invalid existing cookie returns 401; clear it before creating a new session.

Cookies default to Secure. For local HTTP development only:

```powershell
$env:COOKIE_SECURE = "false"
```

Deploy behind same-origin HTTPS, with `/api/*` proxied to FastAPI and `/puzzles/*`
mapped to **`puzzles\public\` only**. Static asset serving is the reverse proxy's
responsibility; this service does not mount the repository. Public manifests and
guessable finer-level URLs are not a cheat-proof reveal boundary.
Keep linked image credits accessible in the UI.

## App versions

The Android app sends its version code as `X-Pixle-App-Version` with every request.
Below `MIN_APP_VERSION` in `backend/app/main.py`, the API answers 426 with
`app_outdated`. Requests without the header, such as the website's, or with an
unreadable one are never refused.

## Sign-in with Google

Signing in attaches a Google account to a player as its linked identity, so the
player can be reached from any browser. `docs/adr/0001-sign-in-switches-player.md`
has the rules: a new linked identity claims the browser's anonymous player and
gives it a random username, a known one switches the browser to its player, and
sign-out switches back to the browser's anonymous player. Signing in replaces
the session cookie's token. Only Google's account ID (`sub`) is stored, no email
or name.

A signed-in player can change their username with `POST /api/me/username`. The
server trims and collapses spaces, then accepts 3 to 20 letters, digits and single
spaces that are not on the blocklist in `backend/app/players/usernames.py` and that no other
player has, ignoring case. The blocklist also catches digits used as letters, as in "sh1t".

`POST /api/me/delete` deletes the signed-in player: their games with guesses and
scores, their linked identity and their username, which becomes free again.
Every browser signed in as them plays as its anonymous player again. Signing in
later with the same Google account claims that browser's anonymous player, as a
first sign-in does.

Set all three variables to turn sign-in on:

- `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET` from the Google OAuth client.
- `PUBLIC_URL`, the address players open, such as `http://localhost:5173` for the
  Vite dev server. Google must list `PUBLIC_URL` + `/api/sign-in/google/callback`
  as an authorized redirect URI.

With none of them set, signing in fails with `sign_in_unavailable`. With only some
set, the API refuses to start.
The website's two sign-in routes never answer with JSON: every outcome is a redirect
to `/`, with `?signed_in=new` after a first sign-in or `?sign_in_error=<code>` after
a failure.

The Android app gets an ID token from Google itself and sends it to
`POST /api/sign-in/google/token` as `{"id_token": "..."}`. It needs a player session
and must ask Google for the token with:

- `GOOGLE_CLIENT_ID` as the server client ID, so the token has the audience the API checks.
- The SHA-256 of its session cookie's value, as lowercase hex, as the nonce. Signing in
  replaces the cookie, so an ID token works once and only for the installation that asked for it.

The answer is JSON: the fields of `POST /api/session` plus `first_sign_in`, or an error
with `sign_in_failed` or `sign_in_unavailable`.

Example request body (use a new UUID for every distinct guess):

```json
{"guess": "Beyonce", "request_id": "42ab56ce-d9cb-4864-a95f-d50d655b061e"}
```

Use the suggested name or ID. Matching ignores case, accents, punctuation, and
spacing, and also accepts the catalogue's Wikipedia title. No fuzzy matching or
ambiguous surname matching is performed. Unknown names return 422 and do not
use up a guess. Repeating a person with a different UUID returns 409. Replaying
the same UUID and person is idempotent and returns current progress; reusing the
UUID for a different person returns 409. Extra request fields are rejected.

Each incorrect guess advances one level. The skip endpoints also advance exactly
one level without requiring a typed name, and record that guess as `Skipped`.
There is one guess per level (five for the sample). A correct guess earns
`(max_guesses - guesses_used + 1) * 100`;
using every guess without naming the target earns zero. The server derives every
value. The score is saved atomically with the final guess. Further guesses return 409.
The target and score appear only after this player's game is finished.
Responses are not cacheable. Database errors are logged and return 503.

Error responses carry a human-readable `detail` and a stable `code`, for example
`{"detail": "Practice game not found", "code": "practice_not_found"}`. Clients
should choose their messages by `code`; the codes are listed in `backend/app/errors.py`.

Practice games are unscored and do not update `/api/daily-record`. Mosaic practice reuses
pre-generated `/puzzles/.../level-*.jpg` puzzles chosen at random from the local puzzle set.
Pixelated practice shows the selected portrait at progressively finer block sizes. Every
practice game lists these pixelated levels in `pixelated_levels`, so the Android app can show
one game in both picture styles. The API makes each pixelated image when it is requested, and
only for the player of that game.

PostgreSQL row locks on the player serialize concurrent guesses, including the
first guess, and uniqueness constraints enforce one game per player/date, one
request ID per game, one guess per person/game, and one score per game.
Anonymous users can still reset cookies to start another identity; this MVP
does not claim to prevent that. Rate limiting and deployment hardening belong
with deployment work, not client-side score validation.

## Validation

```powershell
python -m pip install -r requirements-dev.txt
python -m unittest discover -s backend\tests -v
```

Without a database setting, tests explicitly use temporary SQLite databases.
They exercise the HTTP gameplay path, catalogue import, PostgreSQL DDL compilation,
guess matching, scoring, dates, player isolation, persistence, invalid input,
replays, and duplicate scores. SQLite does not implement PostgreSQL row locks.
To run the same suite including concurrency against a dedicated PostgreSQL database:

```powershell
$env:PIXLE_TEST_DATABASE_URL = "postgresql+psycopg://USER:PASSWORD@localhost:5432/pixle_test"
python -m unittest discover -s backend\tests -v
```

Tests create uniquely named schemas and drop only those schemas afterwards. The
test database user needs schema creation rights. Never point tests at production.
Four concurrency checks require PostgreSQL and are skipped unless
`PIXLE_TEST_DATABASE_URL` is configured.
For an explicitly local smoke test without PostgreSQL, set `DATABASE_URL` to
`sqlite:///pixle-local.db`; this is not the production backend or a concurrency
substitute.
