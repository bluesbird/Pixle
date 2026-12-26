# Pixle Android app

Kotlin and Jetpack Compose, one Gradle module. The app shares only the HTTP API with the
website; `docs/adr/0002-native-android-app.md` says why, and `docs/plans/android-app.md`
what is built and what is still open. The four tabs are placeholders for now.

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
| `MainActivity.kt` | The four tabs, the logo and the `?` |
| `api/` | `PixleApi`, the only network code, with the response models, the error messages and the cookie storage |
| `ui/` | Screens and ViewModels |
| `ui/theme/` | Colours and type, taken from `frontend/src/style.css` |

## Player session

- On start the app sends `POST /api/session` and keeps the `pixle_session` cookie as a
  browser does. If the server refuses the stored cookie with `session_required`, the app
  deletes it and starts a new player session, once.
- The cookie has a file of its own, `datastore/session.preferences_pb`, which is excluded
  from cloud backup and device transfer. Otherwise two phones would share one player session.
- Every request carries the version code as `X-Pixle-App-Version`. When the server answers
  `app_outdated`, "Please update Pixle" replaces the whole app.
