const EXAMPLE_PUZZLE_ID = "bbde88819742bd384112a358";
const EXAMPLE_LEVELS = [1, 3, 5];
const HOWTO_SEEN_KEY = "pixle.howto.seen.v1";

/** Marks the how-to as seen; returns true on the first visit or when storage is unavailable. */
export function markHowToSeen() {
  try {
    if (localStorage.getItem(HOWTO_SEEN_KEY) === "1") return false;
    localStorage.setItem(HOWTO_SEEN_KEY, "1");
    return true;
  } catch {
    return true;
  }
}

export function HowToModal({ onClose }: { onClose: () => void }) {
  return <div className="modal-backdrop" role="presentation" onClick={onClose}>
    <section className="howto-modal" role="dialog" aria-modal="true" aria-labelledby="howto-title" onClick={(event) => event.stopPropagation()}>
      <h2 id="howto-title">How to play</h2>
      <p>Guess the famous person in the picture. Each wrong guess reveals more detail but costs you points.</p>
      <div className="howto-example" aria-label="Example detail levels">
        {EXAMPLE_LEVELS.map((level) => <figure key={level}>
          <img src={`/puzzles/${EXAMPLE_PUZZLE_ID}/level-${level.toString().padStart(2, "0")}.jpg`} alt={`Einstein example, detail level ${level}`} loading="lazy" />
          <figcaption>Detail {level}</figcaption>
        </figure>)}
      </div>
      <div className="howto-tip-row">
        <p className="howto-tip">Tip: Lean back and see the bigger picture</p>
        <img className="howto-tip-image" src="/how-to-tip.png" alt="Example tip image for stepping farther away." loading="lazy" />
      </div>
      <div className="howto-actions">
        <button className="top-action" type="button" onClick={onClose}>Got it</button>
      </div>
    </section>
  </div>;
}
