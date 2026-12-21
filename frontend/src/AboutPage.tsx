export function AboutPage() {
  return <main className="about-page">
    <h1>About Pixle</h1>
    <p className="about-lead">Pixle is a daily guessing game: recognise the famous face hidden in a photo mosaic.</p>

    <section aria-labelledby="about-privacy-title">
      <h2 id="about-privacy-title">Privacy</h2>
      <p>
        Pixle has no accounts. To keep your progress and daily record, the server sets one
        functional cookie with a random session ID and stores your guesses with it. Starting a
        Google sign-in sets a second functional cookie for at most ten minutes, so that the sign-in
        can only finish in the browser that started it. Your theme
        preference stays in your browser. The server processes IP addresses, request paths and
        timestamps to deliver the app and diagnose problems.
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
