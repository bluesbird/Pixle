# The Android app is native Kotlin, not a wrapper around the website

The Android app is written in Kotlin with Jetpack Compose, in its own Gradle project in `android/`, and shares only the HTTP API with the website. It looks very similar to the website, so reusing the React code would be the obvious choice. We rebuild the UI instead, because the app stays cleanly separate, the website needs almost no changes, and the UI is small: the server calculates all game state.

## Considered Options

- **Capacitor (the React code in a WebView).** Rejected: the app's pages would come from their own local origin, so the `SameSite=Lax` session cookie would not reach the API. That means token sessions, CORS, separate loading of practice images, and splitting `frontend/` into shared, web and mobile parts.
- **Trusted Web Activity (the website in a Play Store shell).** Rejected: it stays a website, without the footer tabs or the daily reminder.
- **Compose Multiplatform from the start.** Postponed: iOS comes only if the Android app succeeds. The app uses libraries that also support iOS where one exists, so the UI code can move later.

## Consequences

- Every UI feature is built and checked twice, once in `frontend/` and once in `android/`, and the two will not look identical.
- The app is an ordinary API client: it stores the session cookie as a browser does and has its own player session. Only Google sign-in needs its own endpoint, because the website's flow consists of browser redirects.
- Installed apps update late. From the first public release on, API changes only add: nothing an installed version uses is renamed, removed or given a new meaning. The server can refuse a version that is too old with `app_outdated`.
