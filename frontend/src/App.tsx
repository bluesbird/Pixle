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
    if (markHowToSeen()) setShowHowTo(true);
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
        <img className="brand-logo" src="/pixle-logo.png" alt="" aria-hidden="true" />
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
        <a href="/about">About Pixle</a>
        <a href="/about#privacy">Privacy</a>
      </div>
    </footer>
  </div>;
}
