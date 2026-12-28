import { useEffect, useRef, useState } from "react";
import { AboutPage } from "./AboutPage";
import { LeaderboardPage } from "./LeaderboardPage";
import { Countdown } from "./components/Countdown";
import { HeaderActions } from "./components/HeaderActions";
import { HowToModal, markHowToSeen } from "./components/HowToModal";
import { MosaicCard } from "./components/MosaicCard";
import { PlayerMenu } from "./components/PlayerMenu";
import { PlayPanel } from "./components/PlayPanel";
import { PracticeMenu } from "./components/PracticeMenu";
import type { PracticeKind } from "./api";
import { gameKey, isFinished, practiceKind, type Preview } from "./game";
import { useGame } from "./hooks/useGame";
import { useSyncedHeight } from "./hooks/useSyncedHeight";
import { useTheme } from "./hooks/useTheme";

const PAGES: Partial<Record<string, "about" | "leaderboard">> = { "/about": "about", "/leaderboard": "leaderboard" };
const page = PAGES[window.location.pathname] ?? "game";

export function App() {
  const theme = useTheme();
  const play = useGame({ loadGame: page === "game" });
  const { game } = play;
  const [picked, setPicked] = useState<{ key: string; preview: Preview } | null>(null);
  const [showHowTo, setShowHowTo] = useState(false);
  const mosaicCard = useRef<HTMLElement>(null);
  const panelMinHeight = useSyncedHeight(mosaicCard);
  const activePractice = practiceKind(game);
  const key = game ? gameKey(game) : "";
  // While playing, show the current level; once finished, the player's pick for this game or the original portrait.
  const preview: Preview = !game ? 1 : !isFinished(game) ? game.level.level :
    picked?.key === key ? picked.preview : "original";

  useEffect(() => {
    if (page !== "about" && markHowToSeen()) setShowHowTo(true);
  }, []);

  /** Starts a practice game here, or opens the game page to start it there. */
  function startPractice(kind: PracticeKind) {
    if (page === "game") void play.startPractice(kind);
    else window.location.assign(`/?practice=${kind}`);
  }

  const headerActions = (className: string) =>
    <HeaderActions className={className} darkMode={theme.darkMode} onToggleTheme={theme.toggle} onShowHelp={() => setShowHowTo(true)} />;

  return <div className={page === "game" ? "shell" : "shell framed"}>
    <header className="masthead">
      <a className="brand" href="/" aria-label="Pixle home">
        <img className="brand-logo" src="/pixle-logo.png" width={1542} height={583} alt="" aria-hidden="true" />
      </a>
      <div className="masthead-actions">
        <div className="quick-actions">
          <PracticeMenu active={activePractice} disabled={play.busy || play.loading}
            onStart={startPractice} />
        </div>
        {headerActions("masthead-utility")}
        <PlayerMenu session={play.session} welcome={play.welcome} onSignIn={play.prepareSignIn}
          onSignOut={() => void play.signOut()} onDeleteAccount={() => void play.deleteAccount()}
          onChangeUsername={play.changeUsername} />
      </div>
    </header>
    {page !== "game" && <div className="page-frame">
      {page === "about" && <AboutPage error={play.error} />}
      {page === "leaderboard" && <LeaderboardPage play={play} />}
    </div>}
    {page === "game" && <main>
      <section className="intro" aria-label="Daily photo mosaic">
        <div className="intro-row">
          <p className="eyebrow">The Daily Face Mosaic</p>
          {headerActions("intro-utility")}
        </div>
        <h1 className="hero-title">Guess the famous person.</h1>
      </section>

      <div className="game-layout">
        <MosaicCard ref={mosaicCard} game={game} loading={play.loading} preview={preview} />
        <PlayPanel play={play} preview={preview} onPreview={(preview) => setPicked({ key, preview })}
          storageError={play.storageError || theme.storageError}
          minHeight={panelMinHeight} autoFocusGuess={!showHowTo} />
      </div>
    </main>}
    {showHowTo && <HowToModal onClose={() => setShowHowTo(false)} />}
    <footer>
      <Countdown />
      <div className="footer-links">
        <a className="footer-link" href="/about">About &amp; Privacy</a>
        <a className="github-link" href="https://github.com/bluesbird/Pixle" target="_blank" rel="noreferrer"
          aria-label="Pixle on GitHub" title="Pixle on GitHub">
          <GitHubIcon />
        </a>
      </div>
    </footer>
  </div>;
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
