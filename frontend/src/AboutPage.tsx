import { useEffect } from "react";

/** What Pixle is, its privacy text and its imprint. `error` says why the player's session or a sign-out failed. */
export function AboutPage({ error }: { error: string }) {
  // The browser looks for the link's #anchor before React has rendered the page.
  useEffect(() => {
    document.getElementById(window.location.hash.slice(1))?.scrollIntoView();
  }, []);

  return <main className="about-page" tabIndex={0}>
    {error && <div className="error-box" role="alert"><p>{error}</p></div>}
    <h1>About Pixle</h1>
    <p className="about-lead">Pixle is a daily guessing game: recognise the famous face hidden in a photo mosaic.</p>

    <section id="privacy" aria-labelledby="about-privacy-title">
      <h2 id="about-privacy-title">Privacy</h2>
      <p>
        You can play without signing in. To keep your progress and daily record, the server sets one
        functional cookie with a random session ID when you first open any page of Pixle, and stores
        your guesses with it. Nothing else ties them to you, so clearing your cookies or uninstalling
        the Android app disconnects you from them for good.
      </p>
      <p>
        Signing in with Google keeps your progress across devices and puts you on the leaderboard.
        Pixle stores only the ID Google gives your Google account, not your email address or name.
        On the website, starting a sign-in sets a second functional cookie for at most ten minutes, so
        that the sign-in can only finish in the browser that started it. When you first sign in you
        get a random username, which you can change in the account menu at the top right, or in the
        app's Account tab. The leaderboard shows it publicly with your results from daily puzzles.
      </p>
      <p>
        Your theme preference and a guess that the server has not confirmed yet stay in your browser.
        The Android app keeps them on your phone, together with the cookie, your current practice game,
        the picture style of your practice games and the time of your daily reminder.
      </p>
      <p>
        The server processes IP addresses, request paths and timestamps to deliver Pixle and diagnose
        problems.
      </p>
      <p>
        The Android app has no analytics. Visits to the website are counted with self-hosted Umami. It sets no cookies and does not store your IP
        address; it stores a salted hash of IP and browser details, approximate location, browser,
        device, language, pages viewed and referrer. Browsers sending Do Not Track are not counted.
        There are no advertising trackers.
      </p>
      <p>For privacy requests or your data-protection rights, contact the operator below.</p>
    </section>

    {/* Google Play links to #delete-account. */}
    <section id="delete-account" aria-labelledby="about-delete-title">
      <h2 id="about-delete-title">Delete your account</h2>
      <p>
        On the website, open the account menu at the top right and choose Delete account. In the
        Android app, choose Delete account in the Account tab. This deletes your username, your games
        and daily record, and the link to your Google account right away. The browser or app then plays
        without signing in again.
      </p>
    </section>

    <section aria-labelledby="about-imprint-title">
      <h2 id="about-imprint-title">Imprint</h2>
      <p>
        <strong>Operator and privacy contact:</strong><br />
        Lorenz Moser<br />
        <a href="mailto:lorenz.moser.bw@gmail.com">lorenz.moser.bw@gmail.com</a>
      </p>
      <p>Hosting is provided by Contabo. Photo credits are listed with each puzzle.</p>
    </section>
  </main>;
}
