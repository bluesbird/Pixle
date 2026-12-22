# Plan: sign-in with Google, usernames, win streak, leaderboard

Design decisions: `GLOSSARY.md` (Player, Anonymous player, Signed-in player, Browser session, Linked identity, Username, Win streak, Leaderboard) and `docs/adr/0001-sign-in-switches-player.md`.

Each step ships on its own: backend tests and `npm run build && npm test` pass after every step.

## Current state

- `players.token_hash` is the primary key and the identity: `games.player_id` references it, and `PracticeGame.player_id` holds it.
- `services.player(session, request, lock=False)` resolves the current player from the `pixle_session` cookie (path `/api`, HttpOnly, SameSite=Lax) for every endpoint. `POST /api/session` creates it, and `useGame.load()` awaits it before any other call.
- `api.ts` `request()` sends only GET and POST.
- `create_app(engine, today, secure_cookie)` builds the services. Tests inject fakes through its arguments.
- `daily_record` returns `played`, `won`, `total_score`. The card in `PlayPanel.tsx` shows three items.
- The `vps-infra` Caddy serves `/api/*` and the frontend on one origin, so the Google callback is a same-site top-level GET and receives SameSite=Lax cookies. No Content-Security-Policy is set.

## Session model

One cookie, `pixle_session`, as today. Its token identifies a **browser session** row:

```python
class BrowserSession(Base):            # table "sessions"
    token_hash: str                    # primary key: sha256 of the cookie token
    anonymous_player_id: int           # FK players.id, not null: this browser's anonymous player
    signed_in_player_id: int | None    # FK players.id: set while signed in
    created_at: datetime
```

`services.player()` keeps its signature and returns the signed-in player if `signed_in_player_id` is set, else the anonymous player. It is the only place that decides which player a request plays as.

- **Sign in, known linked identity**: set `signed_in_player_id`.
- **Sign in, new linked identity**: the anonymous player becomes the signed-in player (`signed_in_player_id = anonymous_player_id`), and `anonymous_player_id` points at a fresh anonymous player.
- **Sign out**: `signed_in_player_id = NULL`. The browser plays as its anonymous player again.
- **Sign in rotates the token** (new cookie value, same row) against session fixation. Sign-out does not: it only lowers what the token can reach.

## Module boundaries

| Module | Owns | Interface |
| --- | --- | --- |
| `services.py` | Resolving the current player, creating browser sessions | `player(session, request, lock=False) -> Player` (unchanged), `create_session` |
| `sign_in.py` (new) | Start, callback, sign-out, claim or switch, moving today's game, delete account | `SignInService(context, google)` |
| `sign_in.py` `GoogleSignIn` | All HTTP to Google | `authorization_url(state: str, code_challenge: str) -> str`, `verified_subject(code: str, code_verifier: str) -> str` (raises on any failure) |
| `usernames.py` (new) | Word lists, blocklist, validation, random generation | `clean_username(raw: str) -> str` (raises `USERNAME_INVALID` or `USERNAME_NOT_ALLOWED`), `assign_random_username(session, player)` |
| `leaderboard.py` (new) | The leaderboard read model | `LeaderboardService(context).leaderboard(request, session) -> LeaderboardOutput` |
| `rules.py` | Win streak, shared by the daily record and the leaderboard | `win_streak(statuses: dict[date, str], today: date) -> int` |

`GoogleSignIn` is the test seam: `create_app(..., google=None)` builds the real one from config, and tests pass a fake, as they pass `today`. State, PKCE and the claim logic stay in `SignInService`, so tests run them for real. `usernames.py` has two callers (sign-in and `manage.py rename-player`), so it is its own module.

## Step 1: Win streak in the daily record

-[x] **Done**

Independent of sign-in, and small, so it goes first.

- `rules.py`: `win_streak(statuses, today)`, where `statuses` maps puzzle date to `won` / `lost` / `playing`. Start at today if today's game is finished, else at yesterday, so an unfinished today does not end the streak yet. Count back over consecutive `won` dates. A loss or a missing date stops the count.
- `daily.py` `daily_record`: load the player's game statuses by date and add `win_streak`.
- `DailyRecordOutput` + `dailyRecordSchema` + mocks in `frontend/tests/game.spec.ts`: add `win_streak`.
- `DailyRecordCard`: a 4th item "Streak". Check the mobile row still fits (`style.css` reduces the padding at narrow widths).
- Tests: a streak over consecutive wins, a streak ended by a loss, a streak ended by a daily puzzle not played, an unfinished today does not end it.

## Step 2: Player id and browser sessions (refactor, behaviour unchanged)

-[x] **Done**

- `database.py`:
  - `Player`: `id` integer primary key, `created_at`.
  - New `BrowserSession` (table `sessions`): `token_hash` primary key, `anonymous_player_id` FK not null, `created_at`. `signed_in_player_id` arrives in step 3.
  - `Game.player_id` becomes an integer FK to `players.id`.
- Migration, written by hand because autogenerate cannot move data: give every player an integer id, create one `sessions` row per player from its `token_hash`, rewrite `games.player_id`, drop `players.token_hash`. Use `batch_alter_table` for SQLite, as `0002` does. Run it against the dev PostgreSQL (`pixle-dev-db`) with real-shaped data.
- `services.player()` looks up `BrowserSession` → `Player`. `create_session` inserts a player and a browser session.
- `daily.py` / `practice.py`: `existing_player.token_hash` → `existing_player.id`. `PracticeGame.player_id` becomes `int`.
- Tests: existing tests pass without assertion changes, and `MigrationTests` passes. `LegacySchemaTests` gains a case: a database from before this migration keeps each player's games and the same cookie still reaches them.

## Step 3a: Sign in and sign out with Google (backend)

-[x] **Done**

Inert in production until the Google config is set. Fully tested with the fake `GoogleSignIn`.

Dependency: `google-auth[requests]` in `requirements-api.txt`.

### Data

- `BrowserSession.signed_in_player_id` (nullable FK).
- `Player.username` and `Player.username_key` (both nullable). `username_key` is the lowercased username with unique index, so uniqueness ignores case.
- New `LinkedIdentity` (table `linked_identities`): `provider`, `subject` (Google's `sub`), primary key (`provider`, `subject`), `player_id` FK unique, `created_at`. No email or Google name is stored.
- One migration for all three.

### Config

`GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` and `PUBLIC_URL` (for the redirect URI), read by `google_sign_in_from_environment()` in `sign_in.py`. `GoogleSignIn` holds them, not `AppContext`. Without them `create_app` builds no `GoogleSignIn`, and the sign-in routes redirect with `sign_in_unavailable` (local dev without Google). Document them in `DEPLOYMENT.md` and `backend/README.md`.

### Routes (thin, in `routes.py`)

- `GET /api/sign-in/google`: if the browser has no valid browser session (a bookmark, cleared cookies), creates one first, as `POST /api/session` does, so there is always an anonymous player to claim. Then it creates `state` and a PKCE verifier, stores them in a short-lived HttpOnly cookie `pixle_sign_in_state` (path `/api/sign-in`, SameSite=Lax, 10 minutes), and redirects to `google.authorization_url(state, challenge)` (authorization code flow, scope `openid`). PKCE stays even though the client has a secret: `state` stops a forged callback, but only PKCE stops a stolen authorization code from being redeemed in another browser (RFC 9700 recommends it for every client).
- `GET /api/sign-in/google/callback`: the browser navigates here, so it **never returns JSON**. Every outcome is a redirect:
  - Google's `error=access_denied` (the player cancelled): redirect to `/`.
  - Missing or mismatched `state`, or `verified_subject` fails: redirect to `/?sign_in_error=sign_in_failed`.
  - Otherwise, in one transaction, following ADR 0001:
    - **Known linked identity**: set `signed_in_player_id`. If that player has no game for today and the browser's anonymous player has one, move that game to the signed-in player.
    - **New linked identity**: insert `LinkedIdentity` for the anonymous player, `assign_random_username`, set `signed_in_player_id = anonymous_player_id`, and point `anonymous_player_id` at a new player.
    - Two tabs finishing a first sign-in at once is not handled specially: the loser's `IntegrityError` redirects with `sign_in_failed`, and the player signs in again.
  - Rotate the token, clear `pixle_sign_in_state`, and redirect to `/?signed_in=new` (new linked identity) or `/`.
- `POST /api/sign-out`: `signed_in_player_id = NULL`.
- `POST /api/session` returns `{ status, signed_in, username }` instead of a separate "who am I" endpoint. It is already the first call on every load.

### Usernames

`usernames.py` `assign_random_username`: curated adjective and noun lists, "adjective noun". Insert inside `session.begin_nested()` and catch `IntegrityError` on `username_key` (as `_create_scheduled_puzzle` does). After 5 taken names, add a number. The database constraint, not a prior select, decides uniqueness.

### Error codes

`SIGN_IN_FAILED` and `SIGN_IN_UNAVAILABLE` in `errors.py`, each with a message in `MESSAGES_BY_CODE`. `SIGN_IN_REQUIRED` arrives in step 4, its first caller. The frontend shows `MESSAGES_BY_CODE[sign_in_error]` from the query string, then removes the query with `history.replaceState`.

### Tests

- Backend, with a fake `GoogleSignIn`:
  - First sign-in keeps the anonymous games, and the browser gets a fresh anonymous player behind it.
  - A second browser switches to the signed-in player and keeps its own anonymous player.
  - Sign-out restores the anonymous player.
  - Today's game moves only when the signed-in player has none.
  - Sign-in without a browser session creates one first.
  - A bad `state`, a failed verification and a cancel each redirect correctly.
  - The token changes on sign-in.

## Step 3b: Sign in and sign out (frontend)

-[x] **Done**

- `sessionSchema` gains `signed_in` and `username`. `useGame` exposes them.
- `PlayerMenu.tsx`, next to `PracticeMenu` in the masthead (not `HeaderActions.tsx`, which renders twice, once per layout): a sign-in link (a plain `<a href="/api/sign-in/google">`, not fetch) or a signed-in menu (username, sign out).
- **Clear the pending submission before the sign-in navigation and before sign-out.** Otherwise a guess saved for one player is retried as another.
- Sign-out: `POST`, then `window.location.reload()`. A full reload drops all state that belonged to the previous player (game, daily record, practice game).

- Tests: both header states from mocked `/api/session`, and the `sign_in_error` message.
- Manual check, since no automated test reaches Google: sign in with a real Google account against a local backend (`PUBLIC_URL=http://localhost:...`; Google allows localhost redirect URIs), sign out, sign in from a second browser. Repeat once on production after deploy.

## Step 4: Change the username

-[x] **Done**

- `POST /api/me/username` `{ username }`: `clean_username` trims and collapses spaces, then checks 3–20 characters of letters, digits and single spaces, and the blocklist. Uniqueness comes from `IntegrityError` on `username_key`. Errors: `USERNAME_INVALID`, `USERNAME_NOT_ALLOWED` (blocklist), `USERNAME_TAKEN`, `SIGN_IN_REQUIRED`.
- `python -m backend.manage rename-player "<old username>" "<new username>"`: the admin override, using `clean_username`.
- Frontend: a rename form in the signed-in menu, and the "You're *sleepy otter*. Change it?" hint after `?signed_in=new`.
- Tests: valid, invalid, taken (ignoring case), blocklisted, and anonymous player rejected.

## Step 5: Leaderboard

-[x] **Done**

- `GET /api/leaderboard` (`leaderboard.py`), all time only. Week and month periods are a later feature (`private_docs/TODO.md` T4).
  - Signed-in players only, daily games only.
  - Ranked by total score, with ties broken by average score and then username.
  - Each row has rank, username, games played, win rate, average score and win streak.
  - Returns the top 50 plus the current player's own row if they are signed in and outside the top 50. A signed-in player with no finished daily game has no row; the frontend shows "Play a daily puzzle to get ranked".
- Query shape: one aggregate query (count, sum, wins per player, ranked). A second query loads game statuses by date for only the returned players, then `rules.win_streak` runs in Python. No streak logic in SQL.
- `LeaderboardOutput` in `schemas.py` + `leaderboardSchema` in `api.ts` + mocks.
- Frontend: a leaderboard view at `/leaderboard`, routed like `/about` in `App.tsx`, with the own row highlighted. Anonymous players see it with a sign-in prompt.
- Tests: anonymous players excluded, practice games excluded, own row outside the top 50, signed-in player without games, ties.

## Step 6: Delete account and privacy text

-[x] **Done**

- `POST /api/me/delete` (signed-in only). No foreign key cascades, so it deletes explicitly, in this order:
  1. Scores
  2. Guesses
  3. Games
  4. Linked identity
  5. `sessions.signed_in_player_id = NULL` wherever it points at the player
  6. The player

  The browser falls back to its anonymous player. The username is free again.
- Frontend: "Delete account" in the signed-in menu with a confirmation dialog, then the same clear-pending-and-reload as sign-out.
- `AboutPage.tsx` privacy text: Google sign-in (only Google's account id is stored, no email or name), the public username on the leaderboard, how to delete an account, and that clearing cookies disconnects an anonymous player's data.
- For Google's branding verification (see Open questions): a short description of what Pixle is that shows without JavaScript, in `frontend/index.html` (meta description and visible `<noscript>` text), and an "About Pixle" link in the footer to `/about`.
- Tests: after deletion, the data is gone, the username is free again, other browsers signed in as that player fall back to their anonymous players, and signing in with the same Google identity creates a fresh player.

## Open questions

- **Android app:** out of scope for this plan; it will be added later. Note for then: Google blocks sign-in inside embedded WebViews (`disallowed_useragent`), so the app needs sign-in through the system browser with a link back.
- **Google Cloud setup (manual):** done 2026-12-21. The OAuth client has the production and local callback URLs, the only scope is `openid`, and the app is published ("In production", external).
- **Google branding verification (after step 6 ships):** sign-in works without it, but until Google verifies the branding, its consent screen shows the domain instead of the name "Pixle". The first check failed on two points:
  - *Home page not registered to you*: verify `pixle.duckdns.org` in Google Search Console (DNS TXT record through the DuckDNS update API, or an HTML file in `frontend/public/`), then wait 24 hours.
  - *Purpose unclear*: the home page must say what Pixle is without running JavaScript, and link the privacy policy. Fixed in step 6: `frontend/index.html` has a meta description and visible `<noscript>` text that links `/about`, and the footer links `/about` as "About Pixle".

  Then choose "I have fixed the issues" in the Google Auth Platform's verification centre.

## Remaining work

All six steps are committed on `main`, but none is deployed yet: on 2026-12-22 `main` was 10 commits ahead of `origin/main`. In this order:

- [x] **Done** 2026-12-22. **Local check with a real Google sign-in.** Run the API with `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` and `PUBLIC_URL=http://localhost:5173`, against a copy of the dev database. Sign in, sign out, and sign in from a second browser. Change the username and look at the leaderboard. Delete the account (Delete unlocks after a 5-second countdown), check that the second browser falls back to its anonymous player, then sign in with the same Google account and get a fresh player.
- [ ] **Back up the production database** with `deploy/backup-db.sh` before the push. The API container runs `migrate` at startup, and `0004` rewrites every player ID and moves the cookie tokens into `sessions`.
- [ ] **Set the Google configuration in `.env.production`:** `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` and `PUBLIC_URL=https://pixle.duckdns.org`, as `DEPLOYMENT.md` describes. Without all three, sign-in stays off.
- [ ] **Push `main` to deploy.**
- [ ] **Check on production.** A browser that played before the deploy still sees its games and daily record. Then repeat the local check with a real Google account.
- [ ] **Google branding verification.** Verify `pixle.duckdns.org` in Google Search Console, wait 24 hours, then choose "I have fixed the issues" in the Google Auth Platform's verification centre (see Open questions).
  - Risk: the privacy text on `/about` renders only with JavaScript. If the check flags the privacy policy again, add a static privacy page that works without JavaScript and link it from the `<noscript>` text.

Out of scope here and planned for later: the Android app (see Open questions), and week and month periods for the leaderboard (`private_docs/TODO.md` T4).
