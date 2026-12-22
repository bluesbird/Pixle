type Props = {
  className: string;
  darkMode: boolean;
  onToggleTheme: () => void;
  onShowHelp: () => void;
};

/** Leaderboard link, theme toggle, help and GitHub link. Rendered in the masthead on desktop and the intro on mobile. */
export function HeaderActions({ className, darkMode, onToggleTheme, onShowHelp }: Props) {
  return <div className={className}>
    <a className="top-help-button leaderboard-link" href="/leaderboard" aria-label="Leaderboard" title="Leaderboard">
      <LeaderboardIcon />
    </a>
    <button className="top-help-button theme-toggle" type="button" onClick={onToggleTheme}
      aria-label={darkMode ? "Switch to light mode" : "Switch to dark mode"}
      aria-pressed={darkMode}>
      {darkMode ? <SunIcon /> : <MoonIcon />}
    </button>
    <button className="top-help-button" type="button" onClick={onShowHelp} aria-label="How to play">
      ?
    </button>
    <a className="github-link" href="https://github.com/bluesbird/Pixle" target="_blank" rel="noreferrer" aria-label="Pixle on GitHub">
      <GitHubIcon />
    </a>
  </div>;
}

function LeaderboardIcon() {
  return <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false">
    <path d="M9 20.5v-16a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v16M9 9.5H4a1 1 0 0 0-1 1v9a1 1 0 0 0 1 1h16a1 1 0 0 0 1-1v-7a1 1 0 0 0-1-1h-5" />
  </svg>;
}

function SunIcon() {
  return <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false">
    <circle cx="12" cy="12" r="4" />
    <path d="M12 2v2m0 16v2M4.93 4.93l1.42 1.42m11.3 11.3 1.42 1.42M2 12h2m16 0h2M4.93 19.07l1.42-1.42m11.3-11.3 1.42-1.42" />
  </svg>;
}

function MoonIcon() {
  return <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false">
    <path d="M20.5 15.1A8.8 8.8 0 0 1 8.9 3.5a8.8 8.8 0 1 0 11.6 11.6Z" />
  </svg>;
}

function GitHubIcon() {
  return <svg viewBox="0 0 16 16" aria-hidden="true" focusable="false">
    <path d="M8 0C3.58 0 0 3.58 0 8c0 3.54 2.29 6.53 5.47 7.59.4.07.55-.17.55-.38
    0-.19-.01-.82-.01-1.49-2.01.37-2.53-.49-2.69-.94-.09-.23-.48-.94-.82-1.13-.28-.15-.68-.52
    -.01-.53.63-.01 1.08.58 1.23.82.72 1.21 1.87.87 2.33.66.07-.52.28-.87.5-1.07-1.78-.2
    -3.64-.89-3.64-3.95 0-.87.31-1.59.82-2.15-.08-.2-.36-1.02.08-2.12 0 0 .67-.21 2.2.82
    .64-.18 1.32-.27 2-.27s1.36.09 2 .27c1.53-1.04 2.2-.82 2.2-.82.44 1.1.16 1.92.08 2.12
    .51.56.82 1.27.82 2.15 0 3.07-1.87 3.75-3.65 3.95.29.25.54.73.54 1.48 0 1.07-.01 1.93
    -.01 2.2 0 .21.15.46.55.38A8.01 8.01 0 0 0 16 8c0-4.42-3.58-8-8-8Z" />
  </svg>;
}
