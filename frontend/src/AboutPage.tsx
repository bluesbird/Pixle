/** What Pixle is, its privacy text and its imprint. `error` says why the player's session or a sign-out failed. */
export function AboutPage({ error }: { error: string }) {
  return <main className="about-page" tabIndex={0}>
    {error && <div className="error-box" role="alert"><p>{error}</p></div>}
    <h1>About Pixle</h1>
    <p className="about-lead">Pixle is a daily guessing game: recognise the famous face hidden in a photo mosaic.</p>

    <section id="privacy" aria-labelledby="about-privacy-title">
      <h2 id="about-privacy-title">Privacy</h2>
      <p>
        You can play without signing in. To keep your progress and daily record, the server sets one
        functional cookie with a random session ID when you first open any page of Pixle, and stores
        your guesses with it. Nothing else ties them to you, so clearing your cookies disconnects you
        from them for good.
      </p>
      <p>
        Signing in with Google keeps your progress across browsers and puts you on the leaderboard.
        Pixle stores only the ID Google gives your Google account, not your email address or name.
        Starting a sign-in sets a second functional cookie for at most ten minutes, so that the
        sign-in can only finish in the browser that started it. When you first sign in you get a
        random username, which you can change in the account menu at the top right. The leaderboard
        shows it publicly with your results from daily puzzles.
      </p>
      <p>
        To delete your account, open the account menu at the top right and choose Delete account. This
        deletes your username, your games and daily record, and the link to your Google account right
        away. The browser then plays without signing in again.
      </p>
      <p>
        Your theme preference stays in your browser. The server processes IP addresses, request paths
        and timestamps to deliver the app and diagnose problems.
      </p>
      <p>
        Visits are counted with self-hosted Umami. It sets no cookies and does not store your IP
        address; it stores a salted hash of IP and browser details, approximate location, browser,
        device, language, pages viewed and referrer. Browsers sending Do Not Track are not counted.
        There are no advertising trackers.
      </p>
      <p>For privacy requests or your data-protection rights, contact the operator below.</p>
    </section>

    <section aria-labelledby="about-imprint-title">
      <h2 id="about-imprint-title">Imprint</h2>
      <p>
        <strong>Operator and privacy contact:</strong> Lorenz Moser<br />
        <a href="mailto:lorenz.moser.bw@gmail.com">lorenz.moser.bw@gmail.com</a>
      </p>
      <p>Hosting is provided by Contabo. Photo credits are listed with each puzzle.</p>
    </section>
  </main>;
}
