# Pixle browser game

React, TypeScript, and Vite. Requires **Node.js 22 or newer** and npm.
No external fonts, analytics, accounts, or portrait downloads are used by the UI.
For production container deployment and reverse-proxy integration, see
[`DEPLOYMENT.md`](../DEPLOYMENT.md).

## Run locally

Start the API on `127.0.0.1:8000` as described in
[`backend/README.md`](../backend/README.md). Daily puzzles are assigned automatically.
Set `COOKIE_SECURE=false` for local HTTP development.
From the project root:

```powershell
Set-Location frontend
npm ci
npm run dev
```

Open the printed local URL. Vite proxies `/api/*` to FastAPI and serves only
`puzzles\public\` under `/puzzles/*`. The API owns players, guesses, scores,
targets, and history. No private manifest or target mapping is imported into
the frontend bundle.

## Build and browser checks

```powershell
npm run build
npx playwright install chromium
npm test
```

The build type-checks all frontend and test code. Browser tests run Chromium at
desktop and mobile viewport sizes, exercising keyboard suggestions, reveal
progression, winning and losing, sharing, restored progress, empty puzzles,
image failures, and interrupted requests. These tests mock the HTTP API but
use a tiny placeholder image for the mocked puzzle levels. They do not verify
real API integration or native Safari/iOS behavior.

With the real API running and today's date assigned to the included Einstein
sample, also run the opt-in live browser smoke test:

```powershell
$env:PIXLE_LIVE_API = "true"
npm test -- live.spec.ts
Remove-Item Env:\PIXLE_LIVE_API
```

It plays through the same-origin development routes at both viewport sizes,
reloads progress and results, and saves screenshots under ignored `test-results`.
Use an isolated development/test database, never production.

`npm run preview` previews only the built frontend. It does not configure API or
mosaic routes. Production must serve `dist`, proxy `/api/*`, and map `/puzzles/*`
to `puzzles\public\` on the same origin, as configured in
[`deploy/Caddyfile.pixle.snippet`](../deploy/Caddyfile.pixle.snippet).

## Interaction and recovery

- Search is accent-insensitive. Suggestions support Up/Down, Enter to select,
  and Escape to close. Clicking or tapping a suggestion submits it immediately;
  keyboard-selected names can be submitted with the button or Enter.
- Use **Skip** to use up one guess without typing a name.
- The mosaic and guess history remain visible during recoverable API errors.
  Refresh retrieves authoritative server progress without discarding the input.
- While a puzzle is active, the frontend preloads all levels in the
  background to reduce per-level loading delay. Game responses include the
  original portrait URL once the game is finished; the UI preloads it at that point.
- A pending guess's date, text, and UUID are retained in session storage before
  sending it. A timeout or server error keeps the same UUID for retries, including
  after reload. Only the server counts guesses; the UI never guesses a score.
  If storage is blocked, the UI warns that pending recovery is limited to the tab.
- Player identity is an HttpOnly cookie, not a local-storage identifier.
- Results show the target only once the game is finished.
- Every puzzle links its image credits. All photos retain their individual licenses.
- Practice mode is unscored. You can test:
  - pixelated practice, built from a random portrait,
  - mosaic practice, which reuses a random puzzle from `/puzzles`.
