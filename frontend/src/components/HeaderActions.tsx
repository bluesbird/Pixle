type Props = {
  className: string;
  darkMode: boolean;
  onToggleTheme: () => void;
  onShowHelp: () => void;
};

/** Leaderboard link, theme toggle and help. Rendered in the masthead on desktop and the intro on mobile. */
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
