# Pixle Android app

Kotlin and Jetpack Compose, one Gradle module. The app shares only the HTTP API with the
website; `docs/adr/0002-native-android-app.md` says why, and `docs/plans/android-app.md`
what is built and what is still open.

## Set up

You need JDK 17 or newer and the Android SDK. Android Studio is optional. Gradle comes with
the wrapper, `gradlew`. Tell it where the SDK is, either in `ANDROID_HOME` or in
`android/local.properties`, which Git ignores:

```properties
sdk.dir=C\:/Users/<you>/AppData/Local/Android/Sdk
```

## Run locally

Start the API with `COOKIE_SECURE=false` as described in
[`backend/README.md`](../backend/README.md), and the Vite dev server from `frontend/` with
`npm run dev -- --host 127.0.0.1`, because by default it may listen on IPv6 only. Vite
proxies `/api/*` and serves `/puzzles/*`, so the app needs no other address. Then, with an
emulator running or a phone connected over USB, from `android/`:

```powershell
adb reverse tcp:5173 tcp:5173
.\gradlew installDebug
```

`adb` is in the SDK's `platform-tools` folder. `adb reverse` makes `localhost:5173` on the
device reach this computer. Run it again after the device restarts or reconnects.

Debug builds use `http://localhost:5173`, and only they allow unencrypted HTTP. Release
builds use the production address. Both are set in `app/build.gradle.kts`.

## Checks

```powershell
.\gradlew testDebugUnitTest lintDebug assembleDebug
```

The unit tests run on the computer, without a device, against a fake server. CI runs the
same three tasks, but deploying the website does not wait for them.

## Structure

The code is in `app/src/main/java/org/bluesbird/pixle/`.

| File or folder | Job |
|---|---|
| `PixleApp.kt` | Creates the objects that live as long as the app |
| `Settings.kt` | What the app remembers whoever plays: the theme, the daily reminder, the picture style, and that "How to play" was seen |
| `MainActivity.kt` | The four tabs, the logo and the `?` |
| `api/` | `PixleApi`, the only network code, with the response models, the error messages and the cookie storage |
| `game/` | The game rules, `GamePlayer`, which plays one game against the API, and the storage of the pending guesses, the practice game's ID and the date of the finished daily game. Never imports from `ui/` |
| `reminder/` | Schedules and shows the daily reminder |
| `ui/` | Screens and ViewModels, with a folder for each tab. `SessionViewModel` knows who plays and changes it. `GameViewModel` is the base of the Daily and Practice ViewModels; `ui/components/` holds what the screens share, such as `GameView`, the mosaic card and the guess form |
| `ui/theme/` | Colours and type, taken from `frontend/src/style.css` |

## Player session

- On start the app sends `POST /api/session` and keeps the `pixle_session` cookie as a
  browser does. If the server refuses the stored cookie with `session_required`, the app
  deletes it and starts a new player session, once.
- The cookie, the running practice game's ID, the pending guesses and the date of the finished
  daily game are in `datastore/session.preferences_pb`, which is excluded from cloud backup and
  device transfer. Otherwise two phones would share one player session.
- `SessionViewModel` holds the ViewModels of the Daily, Practice and Leaderboard tabs for as long as
  the same player plays. Before signing in, signing out or deleting the account, it ends their calls
  and drops the pending guesses and the practice game's ID, so that nothing is shown or retried as
  another player. Afterwards it asks the server who plays, because only the answer may have been
  lost, and every tab loads again.
- Every request carries the version code as `X-Pixle-App-Version`. When the server answers
  `app_outdated`, "Please update Pixle" replaces the whole app.

## Sign-in with Google

Android's Credential Manager lets the player pick a Google account and gives the app an ID token,
which the app sends to the API. [`backend/README.md`](../backend/README.md) describes the endpoint
and its nonce. Two OAuth clients in the same Google Cloud project are involved:

- The web client, whose ID the app asks for the token with. It is `GOOGLE_CLIENT_ID` in
  `app/build.gradle.kts` and must be the `GOOGLE_CLIENT_ID` of the API. The ID is public.
- A client of type Android with the app ID `org.bluesbird.pixle` and the SHA-1 of the key that
  signed the app. The app never names it, but without it Google refuses to sign in. Every signing
  key needs its own client.

This prints the SHA-1 of your computer's debug key. `keytool` is in the JDK's `bin` folder:

```powershell
keytool -list -v -alias androiddebugkey -keystore $HOME\.android\debug.keystore -storepass android
```

## Daily game

- A guess or skip is saved with its `request_id` before it is sent, and dropped once the server
  has given a final answer: success, 401, 404, 409 or 422. Until then it is offered for retry
  with the same `request_id`, also after a restart. It is dropped when the daily game it belongs
  to is finished or no longer today's.
- The app loads the new daily puzzle when it returns to the foreground on a new UTC date, in
  whichever tab, and when a guess is answered with `not_todays_puzzle`.
- While the guess field has the focus, the mosaic, the field and the suggestions share the height
  above the keyboard, and everything else is hidden. Room for the suggestions is reserved only
  while the field has text. Closing the keyboard ends this.

## Daily reminder

- It is off until the player turns it on in the Account tab. While Pixle may not send
  notifications, the switch shows off, whatever is saved.
- WorkManager runs it at the player's local time, also after a restart of the phone. To save
  battery, Android may start it later together with other apps' work, on Android 17 up to 31
  minutes. Each run schedules the next one. So do a change of the setting or of the time zone,
  and every start of the app, because a phone restored from a backup has the setting but nothing
  scheduled.
- It is skipped when the app last saw today's daily game finished. Every tab loads the daily game
  for this. A daily game finished on the website counts only once the app was opened since.
- Tapping it opens the Daily tab.

## Practice

- The tab opens straight into a game, and "Play next" starts another one. The app starts every game
  as mosaic practice, because the server sends those with levels in both picture styles.
- The toggle at the top switches the picture style. The game, its guesses and its detail level stay
  the same. The first game is pixelated; after that the app remembers the last picture style.
- The running practice game's ID is saved, so that a restart returns to it. The server forgets
  practice games after a day without a guess and whenever it restarts. When it answers
  `practice_not_found`, the app starts a new game, and says so if the player was looking at the old one.
- Guesses are saved and retried as in the daily game, but in a place of their own, so that
  neither tab drops the other's. A practice game is recognised by its ID, never by its `date`,
  which is only the server's current UTC date.

## Leaderboard

- It reloads whenever the tab comes to the foreground and when the player pulls it down. If that
  fails, the rows stay and the error appears above them.
- It shows the rank, username, win streak and points, as the website does on a narrow screen. The
  player's own row is highlighted. If it is below the top 50, a "…" row marks the ranks left out.
