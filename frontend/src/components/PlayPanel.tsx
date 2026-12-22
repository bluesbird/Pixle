import { useEffect, useRef } from "react";
import type { DailyRecord, Game } from "../api";
import { gameKey, isFinished, practiceKind, type Preview } from "../game";
import type { GameState } from "../hooks/useGame";
import { GuessForm } from "./GuessForm";
import { WinStreak } from "./WinStreak";

type Props = {
  play: GameState;
  preview: Preview;
  onPreview: (preview: Preview) => void;
  storageError: string;
  minHeight: number | null;
  autoFocusGuess: boolean;
};

/** The right-hand column: messages, progress, guess form or result, history and daily record. */
export function PlayPanel({ play, preview, onPreview, storageError, minHeight, autoFocusGuess }: Props) {
  const { game, loading, busy, error, notice, pending } = play;
  const finished = game !== null && isFinished(game);

  return <section className="play-panel" style={minHeight ? { minHeight: `${minHeight}px` } : undefined} aria-label="Guess the person">
    {loading && <p role="status">Loading your saved progress...</p>}
    {error && <div className="error-box" role="alert"><p>{error}</p>
      {!pending && <button className="text-button" disabled={busy || loading} onClick={() => void play.refresh()}>Refresh progress</button>}
    </div>}
    {storageError && <p className="warning" role="alert">{storageError}</p>}
    <p className="feedback" role="status" aria-live="polite">{notice}</p>
    {game && <>
      {game.mode === "practice" && <p className="eyebrow practice-mode-tag">Practice mode (unscored)</p>}
      {finished ? (
        <button className="eyebrow eyebrow-button" onClick={() => onPreview("original")} aria-pressed={preview === "original"}>
          THE BIG PICTURE
        </button>
      ) : (
        <p className="eyebrow">{finished ? "THE BIG PICTURE" : `GUESS ${Math.min(game.guesses_used + 1, game.max_guesses)} OF ${game.max_guesses}`}</p>
      )}
      <LevelProgress game={game} preview={preview} onPreview={onPreview} />
      {finished ?
        <GameResult game={game} busy={busy} onPlayNext={() => void play.startPractice(practiceKind(game) ?? "pixelated")} /> :
        <GuessForm key={gameKey(game)}
          game={game} people={play.people} pending={pending}
          disabled={loading || busy} busy={busy} autoFocus={autoFocusGuess}
          onGuess={play.submitGuess} onRetry={play.retryPending} onSkip={play.skip} onEdit={play.clearError} />}
      {pending && finished && <button disabled={busy} onClick={() => void play.retryPending()}>Confirm pending submission</button>}
      <GuessHistory guesses={game.guesses} />
    </>}
    {!game && !loading && !error && <p>No puzzle is available yet.</p>}
    <div className="panel-tail">
      <DailyRecordCard record={play.dailyRecord} error={play.dailyRecordError} onRetry={play.reloadDailyRecord} />
    </div>
  </section>;
}

/** One segment per guess; after the game each segment shows its level. */
function LevelProgress({ game, preview, onPreview }: { game: Game; preview: Preview; onPreview: (preview: Preview) => void }) {
  const finished = isFinished(game);
  return <div className={`progress${finished ? " finished" : ""}`} aria-label={`${game.guesses_used} of ${game.max_guesses} guesses used`}>
    {Array.from({ length: game.max_guesses }, (_, index) => {
      const className = index < game.guesses_used ? (game.guesses[index]?.correct ? "correct" : "used") : "";
      return finished ?
        <button key={index} type="button" className={className}
          onClick={() => onPreview(index + 1)}
          aria-label={`Show detail level ${index + 1}`}
          aria-pressed={preview === index + 1} /> :
        <span key={index} className={className} />;
    })}
  </div>;
}

function GameResult({ game, busy, onPlayNext }: { game: Game; busy: boolean; onPlayNext: () => void }) {
  const heading = useRef<HTMLHeadingElement>(null);

  useEffect(() => {
    heading.current?.focus();
  }, []);

  return <div className="result">
    <h2 ref={heading} tabIndex={-1}>{game.mode === "daily" ? "Meet today's face." : "Meet this face."}</h2>
    <h3 className="target-name">{game.target_name}</h3>
    {game.mode === "daily" && <p><strong className="score">{game.score}</strong> points <span className="muted">/ {game.max_guesses * 100}</span></p>}
    {game.mode === "practice" && <button className="primary primary-compact" disabled={busy} onClick={onPlayNext}>
      Play next <span aria-hidden="true">&#8594;</span>
    </button>}
  </div>;
}

function GuessHistory({ guesses }: { guesses: Game["guesses"] }) {
  if (!guesses.length) return null;
  return <div className="history">
    <h3>Your guesses</h3>
    <ol>{guesses.map((guess) => <li key={guess.number}>
      <span className="guess-number">{guess.number.toString().padStart(2, "0")}</span>
      <span className={guess.correct ? "good-name" : "bad"}>{guess.skipped ? "Skipped" : guess.name}</span>
      <span className={guess.correct ? "good" : "bad"}>{guess.correct ? "Correct" : (guess.skipped ? "" : "Not quite")}</span>
    </li>)}</ol>
  </div>;
}

function DailyRecordCard({ record, error, onRetry }: { record: DailyRecord | null; error: string; onRetry: () => Promise<void> }) {
  return <section className="daily-record" aria-label="Your daily record">
    <h3>Your daily record{record && <WinStreak count={record.win_streak} />}</h3>
    {record ?
      <dl>
        <div><dt>Played</dt><dd>{record.played}</dd></div>
        <div><dt>Won</dt><dd>{record.won}</dd></div>
        <div><dt>Points</dt><dd>{record.total_score}</dd></div>
      </dl> :
      !error && <p className="muted">Your daily record loads with your puzzle.</p>}
    {error && <div role="alert"><p>{error}</p><button className="text-button" onClick={() => void onRetry()}>Retry daily record</button></div>}
  </section>;
}
