# Plan: Android app

A native Android app for Google Play with everything the website does, footer tabs, and an optional daily reminder. Free, without ads.

Design decisions: `GLOSSARY.md` (Player session, Anonymous player, Daily reminder) and `docs/adr/0002-native-android-app.md`. The player rules in `docs/adr/0001-sign-in-switches-player.md` apply unchanged, with an app installation in the place of a browser.

Each step ships on its own, and its tests pass before the next one starts. Steps marked **(you)** need the operator.

## Decisions

| Topic | Decision |
| --- | --- |
| Technology | Kotlin and Jetpack Compose, one Gradle module in `android/`, Android only |
| App ID and name | `org.bluesbird.pixle`, "Pixle". The ID can never change after publishing |
| Look | The website's colours, logo, dark theme and wording, with Android's own controls |
| Tabs | Daily, Practice, Leaderboard, Account. "How to play" is a `?` at the top of Daily |
| Session | The same `pixle_session` cookie as the website. No token, no CORS |
| Website | Keeps its layout, no footer tabs |
| Domain | An own domain before the first public release. The website moves to it too |
| Existing data | Test data only, so nothing has to survive until the first public release |

Defaults chosen while writing this plan, open to objection:

- Android 8.0 (API 26) and later. Compile against API 37, target API 36, which Google Play requires for new apps since 31 August 2026.
- No analytics and no crash reporting in the app. Play Console reports installs and crashes by itself.
- No offline play, because the server checks every guess. Without a connection the app shows the error and a retry button.
- English only and portrait phones first. Tablets show the same layout in a centred column.

## Current state

- All game state comes from the API as JSON. `frontend/src/` has about 1,700 lines of TypeScript, and only `game.ts` (suggestions, countdown, formatting) and `useGame.ts` (retries, pending guess) hold logic the app must repeat.
- `POST /api/session` creates the cookie. It is Secure, HttpOnly and scoped to `/api`, and it is also needed for pixelated practice images (`/api/practice/{id}/level-{n}.jpg`).
- Google sign-in is a redirect flow that ends in `SignInService.callback`. The claim and switch logic is already separate (`_claim`, `_switch`).
- FastAPI does not serve `/puzzles/*`. In production Caddy does, and locally the Vite dev server does, which also proxies `/api`.
- The sign-in work is not deployed yet: see "Remaining work" in `docs/plans/sign-in-and-leaderboard.md`. It has to be live before step 9.
- This PC has the Android SDK, an API 37 emulator with Google Play and JDK 25. Android Studio was not found in its default folder. Builds and tests run without it.
- `mobile/` is untracked output of an old Capacitor attempt, without app source or a release key.

## App structure

```text
android/app/src/main/java/org/bluesbird/pixle/
  MainActivity.kt     the four tabs
  api/                PixleApi (the only network code), response models, error messages, cookie storage
  game/               game rules without Android or Compose code, and GamePlayer
  ui/daily/ ui/practice/ ui/leaderboard/ ui/account/    one screen and one ViewModel each
  ui/components/      mosaic card, guess form, progress, guess history
  ui/theme/           colours and type
  reminder/           scheduling and showing the daily reminder
```

- `ui` uses `game` and `api`. `game` never imports from `ui`.
- `GamePlayer` plays one game against the API: guess, skip, retry, one call at a time. The Daily and Practice ViewModels each own one, so an open practice game no longer replaces the daily game.
- Objects are created by hand in the `Application` class, without a dependency injection library.

| Library | For | Also on iOS |
| --- | --- | --- |
| Compose Material 3, Navigation Compose, ViewModel | UI and tabs | Yes |
| Ktor client, kotlinx.serialization | HTTP, cookies, JSON | Yes |
| Coil 3 | Images, through the same HTTP client so practice images carry the cookie | Yes |
| DataStore | Cookie, pending guess, theme, reminder time | Yes |
| WorkManager | Daily reminder | No |
| Credential Manager, googleid | Google sign-in | No |

Versions: the latest stable ones when step 3 starts, pinned in `gradle/libs.versions.toml`.

## Step 1: Rename browser session to player session (refactor, behaviour unchanged)

- [x] **Done**

- `players/browser_sessions.py` becomes `player_sessions.py`, `BrowserSession` becomes `PlayerSession`, `browser_session()` becomes `player_session()`, and `create_browser_session()` becomes `create_player_session()`. The table is already called `sessions`, so there is no migration.
- Update comments, `CLAUDE.md`, `backend/README.md` and the wording of ADR 0001. Leave finished plans as they are.
- Existing tests pass with only the renamed imports changed.

## Step 2: Backend for the app

- [x] **Done**

**Google sign-in with an ID token.** `POST /api/sign-in/google/token` with `{ id_token }`:

- The app asks Android's Credential Manager for an ID token, with the existing web client ID as the server client ID. The backend therefore checks the same audience as today.
- The request needs a valid player session. The token's `nonce` must equal the SHA-256 of the current session cookie's token. Sign-in replaces that cookie, so an ID token works once and only for the installation that asked for it, with nothing to store.
- `GoogleSignIn` gets a second method that verifies an ID token and its nonce. The part of `callback` after verification moves into one method that both routes call, including the token rotation and the `IntegrityError` handling.
- It returns the fields of `SessionOutput` plus `first_sign_in`, which the website learns from `?signed_in=new`. Failures are ordinary JSON errors with `sign_in_failed` or `sign_in_unavailable`.
- Tests with the fake Google: a first sign-in claims the anonymous player, a known identity switches, today's game moves only when the signed-in player has none, a wrong nonce and a repeated token are refused, and the cookie changes.

**Refusing old versions.** The app sends `X-Pixle-App-Version` with its version code on every request:

- Below `MIN_APP_VERSION`, a constant in the backend, the answer is 426 with the new code `app_outdated`. Requests without the header, such as the website's, are never refused.
- The check belongs in the HTTP middleware in `main.py`. It returns the JSON response itself, because exceptions raised there do not reach the `ApiError` handler.
- Add the code's message to `MESSAGES_BY_CODE`, as `CLAUDE.md` asks for every code.
- Tests: too old, exactly the minimum, no header, and an unreadable header, which counts as no header.

**Docs.** Both additions in `backend/README.md`.

## Step 3: App skeleton

- [x] **Done**

- Delete `mobile/`, its two lines in `.gitignore`, and the task about it in `private_docs/TODO.md` (T2). Create `android/` with its own `.gitignore` for build output, `local.properties` and signing keys.
- The four tabs with placeholder screens, the logo, the `?`, and light and dark themes from the colours in `style.css`.
- `PixleApi` with the cookie storage, the version header, the error messages by code and three tries for reads, as in `api.ts`. Unknown JSON fields are ignored, so the API can add some later.
- On start, `POST /api/session`. If the stored cookie is refused with `session_required`, delete it and start a new player session once.
- The cookie is excluded from cloud backup and device transfer. Otherwise two phones would share one player session.
- An `app_outdated` answer replaces the whole screen with "Please update Pixle" and a link to the Play Store.
- Debug builds use `http://localhost:5173`, reached with `adb reverse tcp:5173 tcp:5173` from the emulator and from a phone. Only debug builds allow unencrypted HTTP.
- CI: a job that runs the unit tests, lint and a debug build. The deploy job does not wait for it.
- Add `android/` to `README.md` and `CLAUDE.md` (layout, commands, and the response models and error messages under "Changes that span layers"), and write `android/README.md`.

## Step 4: Daily game

- [x] **Done**

- The mosaic, the progress segments, the guess form with suggestions, skip, guess history, result with target and score, daily record and countdown. Photo credits open in the browser.
- Port `normalize`, `matchPeople`, `hasGuessed` and `formatCountdown` with the cases from `frontend/tests/game.unit.ts`.
- Tapping a suggestion fills the field and does not submit, as on the website for touch.
- **Layout with the keyboard closed**, top to bottom: logo and `?`, mosaic card with "Detail 2 / 5" and photo credits, progress segments, field, Skip and "Make a guess", tabs. This fits a normal phone without scrolling. Guess history and daily record follow below.
- **Layout while typing**, top to bottom: the whole mosaic, one row with the progress segments and "2 / 5", the field with a Guess button inside, the suggestions, the keyboard. Everything else is hidden until the keyboard closes.
  - The suggestions are a vertical list that scrolls, as on the website. It shows about two and a half rows, so that it is clear there are more.
  - The mosaic is as big as the height left allows. Room for the list is reserved only while the field has text, so the mosaic shrinks with the first character and not with every letter. It grows back when the field is empty again or the keyboard closes, but not after tapping a suggestion, because the Guess button would move under the finger. Both changes take a short animation.
  - The keyboard's Go key submits like the Guess button. After a guess the keyboard closes, so the new detail level appears at full size.
- Build this screen first and try it on a real phone and on a small emulator screen before the rest of the step.

  <img src="../assets/android-mockup-keyboard-closed.png" height="420" alt="Mock-up with the keyboard closed: logo, mosaic card, progress segments, guess field, Skip and Make a guess, four tabs"> <img src="../assets/android-mockup-typing.png" height="420" alt="Mock-up while typing: smaller mosaic, progress segments with 2 / 5, guess field, a vertical list of names, keyboard">

  The mock-ups fix the arrangement only. Colours, logo and type come from the website, and the list has no scrollbar arrows.

- **Safe retries:** a guess or skip is saved with its `request_id` before it is sent, and deleted once the server has answered for good (success, 401, 404, 409 or 422). After a lost connection or a killed app, it is offered for retry with the same `request_id`. It is dropped when its date is no longer today.
- When the app returns to the foreground on a new UTC date, or a guess gets `not_todays_puzzle`, it loads the new daily puzzle. An app stays open for days, unlike a browser tab.
- "How to play" opens by itself on the first start.
- Tests with a fake server: win, loss, skip, retry after a lost response, restore after a restart, and the change of day.

## Step 5: Practice and leaderboard

- [x] **Done**

- Practice: opens straight into a game, then "Play next". A toggle at the top shows the same game pixelated or as a mosaic. The running game's ID is saved. If the server no longer knows it, a new game starts.
- Leaderboard: rank, player with win streak, and points, as in the website's mobile layout, with the player's own row highlighted and the gap row. Pull to refresh.
- Tests: switching tabs keeps both games, an expired practice game, the leaderboard for an anonymous player, an unranked player, and a player below the top 50.

## Step 6: Sign-in and account

- [x] **Done**

- **(you)** In the existing Google Cloud project, add an OAuth client of type Android with the app ID and the debug key's SHA-1. I'll give you the value.
- Account tab, anonymous: sign in with Google, theme, About. Signed in: also the username, change username, sign out, and delete account with the 5-second countdown.
- After a first sign-in, show the random username and offer to change it.
- Before sign-in, sign-out and deletion, drop saved guesses and the practice game. Afterwards reload every tab, so that nothing is retried or shown as another player.
- About: description, link to the privacy text, imprint and photo credits.
- Tests with a fake credential provider: first and later sign-in, cancelled, failed, sign-out and deletion.
- **(you)** Check with a real Google account, once in the app and once on the website, that both show the same daily record.

## Step 7: Daily reminder

- [x] **Done**

- A switch and a time in the Account tab, off by default. Turning it on asks for the notification permission (Android 13 and later). If it is refused, the switch goes back to off with a short explanation.
- Scheduled on the phone with WorkManager, which survives restarts. It may arrive some minutes late, so the app needs no permission for exact alarms.
- Skipped if the app has seen today's daily game finished. A game finished on the website is not noticed unless the app was opened since.
- Tapping it opens the Daily tab.
- Tests: the next time across midnight, a time zone change and daylight saving, and skipping a finished day.

## Step 8: Domain and privacy

- [x] **Done**

- **(you)** Buy the domain, point it at the VPS and add it to the Caddyfile in `vps-infra`. Keep `pixle.duckdns.org` as a redirect.
- **(you)** Set `PUBLIC_URL` in `.env.production`, and in Google Cloud add the new callback URL and the new home page.
- Replace the address in `README.md`, `DEPLOYMENT.md`, `.env.production.example` and the check in `.github/workflows/ci.yml`, and set it as the app's release address.
- `AboutPage.tsx`: say what the app stores (session cookie, unconfirmed guess, theme, reminder time), that it has no analytics, that uninstalling disconnects an anonymous player from their progress, and how to delete an account in the app and on the website. Give the deletion part its own anchor, because Google Play asks for a link to it.

## Step 9: Release

- [ ] Open

- Everything the app calls is deployed, and sign-in works in production.
- Release build with code shrinking, tested on the emulator and a real phone.
- **(you)** Create the upload key and keep a backup outside the repository. Google holds the actual signing key.
- **(you)** Add an Android OAuth client with the SHA-1 of Google's signing key from the Play Console. Without it, sign-in works in local builds and fails in the store version.
- **(you)** Play Console: privacy policy and deletion links, Data safety form, content rating, target audience 13 and over, no ads.
- Store listing: icon, description and screenshots. Use the Einstein example with its photo credits, because Google may question photos of living celebrities in a listing.
- **(you)** If the developer account is personal and was created after 13 November 2023: a closed test with at least 12 testers opted in for 14 days in a row. Google can refuse if testers were not active, so check what the tester service guarantees.
- From the public release on, the API rules in ADR 0002 apply. Add them to `CLAUDE.md` at that point.

## Later

- iOS, by moving the UI to Compose Multiplatform. It needs a Mac or a macOS build service, and Apple wants a second privacy-friendly sign-in next to Google.
- Ads. They need a consent dialog in the EU, new privacy text and a new Data safety form.
- Week and month periods for the leaderboard (`private_docs/TODO.md` T4), in both frontends.
