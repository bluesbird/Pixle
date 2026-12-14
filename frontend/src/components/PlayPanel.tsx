import { useEffect, useRef } from "react";
import type { Game, Stats } from "../api";
import { isFinished, practiceKind, type Preview } from "../game";
import type { GameState } from "../hooks/useGame";
import { GuessForm } from "./GuessForm";

type Props = {
  play: GameState;
  preview: Preview;
  onPreview: (preview: Preview) => void;
  storageError: string;
  minHeight: number | null;
  autoFocusGuess: boolean;
};

/** The right-hand column: messages, progress, guess form or result, history and statistics. */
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
        <p className="eyebrow">{finished ? "THE BIG PICTURE" : `GUESS ${Math.min(game.attempts + 1, game.max_attempts)} OF ${game.max_attempts}`}</p>
      )}
      <RevealProgress game={game} preview={preview} onPreview={onPreview} />
      {finished ?
        <RoundResult game={game} busy={busy} onPlayNext={() => void play.startPractice(practiceKind(game) ?? "random")} /> :
        <GuessForm key={`${game.puzzle_id}:${game.practice_id ?? ""}`}
          game={game} people={play.people} pending={pending}
          disabled={loading || busy} busy={busy} autoFocus={autoFocusGuess}
          onGuess={play.submitGuess} onRetry={play.retryPending} onSkip={play.skip} onEdit={play.clearError} />}
      {pending && finished && <button disabled={busy} onClick={() => void play.retryPending()}>Confirm pending submission</button>}
      <GuessHistory guesses={game.guesses} />
    </>}
    {!game && !loading && !error && <p>No puzzle is available yet.</p>}
    <div className="panel-tail">
      <StatsCard stats={play.stats} error={play.statsError} onRetry={play.reloadStats} />
    </div>
  </section>;
}

/** One segment per attempt; after the round each segment shows its reveal level. */
function RevealProgress({ game, preview, onPreview }: { game: Game; preview: Preview; onPreview: (preview: Preview) => void }) {
  const finished = isFinished(game);
  return <div className={`progress${finished ? " finished" : ""}`} aria-label={`${game.attempts} of ${game.max_attempts} guesses used`}>
    {Array.from({ length: game.max_attempts }, (_, index) => {
      const className = index < game.attempts ? (game.guesses[index]?.correct ? "correct" : "used") : "";
      return finished ?
        <button key={index} type="button" className={className}
          onClick={() => onPreview(index + 1)}
          aria-label={`Show detail level ${index + 1}`}
          aria-pressed={preview === index + 1} /> :
        <span key={index} className={className} />;
    })}
  </div>;
}

function RoundResult({ game, busy, onPlayNext }: { game: Game; busy: boolean; onPlayNext: () => void }) {
  const heading = useRef<HTMLHeadingElement>(null);

  useEffect(() => {
    heading.current?.focus();
  }, []);

  return <div className="result">
    <h2 ref={heading} tabIndex={-1}>{game.mode === "daily" ? "Meet today's face." : "Meet this face."}</h2>
    <h3 className="answer">{game.answer}</h3>
    {game.mode === "daily" && <p><strong className="score">{game.score}</strong> points <span className="muted">/ {game.max_attempts * 100}</span></p>}
    {game.mode === "practice" && <button className="primary primary-compact" disabled={busy} onClick={onPlayNext}>
      Play next <span aria-hidden="true">&#8594;</span>
    </button>}
  </div>;
}

function GuessHistory({ guesses }: { guesses: Game["guesses"] }) {
  if (!guesses.length) return null;
  return <div className="history">
    <h3>Your guesses</h3>
    <ol>{guesses.map((guess) => <li key={guess.attempt}>
      <span className="attempt-number">{guess.attempt.toString().padStart(2, "0")}</span>
      <span className={guess.correct ? "good-name" : "bad"}>{guess.skipped ? "Skipped" : guess.name}</span>
      <span className={guess.correct ? "good" : "bad"}>{guess.correct ? "Correct" : (guess.skipped ? "" : "Not quite")}</span>
    </li>)}</ol>
  </div>;
}

function StatsCard({ stats, error, onRetry }: { stats: Stats | null; error: string; onRetry: () => Promise<void> }) {
  return <section className="stats" aria-label="Your statistics">
    <h3>Your daily record</h3>
    {stats ?
      <dl>
        <div><dt>Played</dt><dd>{stats.played}</dd></div>
        <div><dt>Won</dt><dd>{stats.won}</dd></div>
        <div><dt>Points</dt><dd>{stats.total_score}</dd></div>
      </dl> :
      !error && <p className="muted">Statistics load with your puzzle.</p>}
    {error && <div role="alert"><p>{error}</p><button className="text-button" onClick={() => void onRetry()}>Retry statistics</button></div>}
  </section>;
}
