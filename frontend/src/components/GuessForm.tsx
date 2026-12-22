import { useEffect, useMemo, useRef, useState, type KeyboardEvent, type PointerEvent } from "react";
import type { Game, Pending, Person } from "../api";
import { matchPeople } from "../game";

type Props = {
  game: Game;
  people: Person[];
  pending: Pending | null;
  disabled: boolean;
  busy: boolean;
  /** Focus the input when the game changes; off while a dialog is open. */
  autoFocus: boolean;
  /** Resolve to true when the server accepted the guess. */
  onGuess: (name: string) => Promise<boolean>;
  onRetry: () => Promise<boolean>;
  onSkip: () => Promise<boolean>;
  onEdit: () => void;
};

/** Moving a finger further than this turns a tap on a suggestion into a scroll. */
const TAP_TOLERANCE_PX = 8;

/** Only auto-focus where a keyboard is likely; on touch devices it would pop up the keyboard. */
function canAutoFocus() {
  return typeof window.matchMedia !== "function" || window.matchMedia("(hover: hover) and (pointer: fine)").matches;
}

/** Name input with an accessible suggestion list, plus the skip and guess buttons. */
export function GuessForm({ game, people, pending, disabled, busy, autoFocus, onGuess, onRetry, onSkip, onEdit }: Props) {
  const [query, setQuery] = useState("");
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(-1);
  const input = useRef<HTMLInputElement>(null);
  const touchStart = useRef<{ x: number; y: number } | null>(null);
  const shouldAutoFocus = useMemo(canAutoFocus, []);

  const value = pending?.guess ?? query;
  const matches = matchPeople(query, people, game.guesses);
  const listVisible = open && !pending && query.trim().length > 0;
  const locked = disabled || pending !== null;

  /** Focuses the input, unless the player is using something outside this form, such as the account menu. */
  function focusInput() {
    const focused = document.activeElement;
    const elsewhere = focused && focused !== document.body && !input.current?.form?.contains(focused);
    if (shouldAutoFocus && !elsewhere) input.current?.focus();
  }

  useEffect(() => {
    if (autoFocus) requestAnimationFrame(focusInput);
  }, [game.puzzle_id, game.practice_id, game.guesses_used, autoFocus]);

  function choose(person: Person) {
    setQuery(person.name);
    setOpen(false);
    setActive(-1);
  }

  async function play(submit: () => Promise<boolean>) {
    setOpen(false);
    if (await submit()) setQuery("");
    focusInput();
  }

  function handleKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === "Escape") {
      setOpen(false);
      setActive(-1);
    }
    if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      event.preventDefault();
      setOpen(true);
      setActive((index) => !matches.length ? -1 :
        event.key === "ArrowDown" ? (index + 1) % matches.length :
        index <= 0 ? matches.length - 1 : index - 1);
    }
    if (event.key === "Enter" && open && matches[active]) {
      event.preventDefault();
      choose(matches[active]);
    }
  }

  // Mouse and pen pick and submit at once. Touch only fills the input on a tap,
  // so that scrolling the list does not submit a guess by accident.
  function handlePointerDown(event: PointerEvent, person: Person) {
    if (event.pointerType === "touch") {
      touchStart.current = { x: event.clientX, y: event.clientY };
      return;
    }
    event.preventDefault();
    choose(person);
    void play(() => onGuess(person.name));
  }

  function handlePointerMove(event: PointerEvent) {
    const start = touchStart.current;
    if (event.pointerType !== "touch" || start === null) return;
    if (Math.abs(event.clientX - start.x) > TAP_TOLERANCE_PX || Math.abs(event.clientY - start.y) > TAP_TOLERANCE_PX) {
      touchStart.current = null;
    }
  }

  function handlePointerUp(event: PointerEvent, person: Person) {
    if (event.pointerType !== "touch" || touchStart.current === null) return;
    touchStart.current = null;
    choose(person);
  }

  return <form
    onSubmit={(event) => { event.preventDefault(); void play(pending ? onRetry : () => onGuess(query)); }}
    onBlur={(event) => {
      const form = event.currentTarget;
      window.setTimeout(() => {
        if (!form.contains(document.activeElement)) setOpen(false);
      }, 0);
    }}>
    <h2>Who is it?</h2>
    <div className="suggestions">
      <input ref={input} id="guess" role="combobox" aria-autocomplete="list"
        aria-label="Your guess"
        aria-expanded={listVisible}
        aria-controls={listVisible ? "people-list" : undefined}
        aria-activedescendant={open && matches[active] ? `person-${active}` : undefined}
        autoComplete="off" maxLength={200} placeholder="Your guess..."
        value={value} disabled={locked}
        onFocus={() => setOpen(true)}
        onChange={(event) => { setQuery(event.target.value); setOpen(true); setActive(-1); onEdit(); }}
        onKeyDown={handleKeyDown} />
      {listVisible && <ul id="people-list" role="listbox" aria-label="People suggestions">
        {matches.length ? matches.map((person, index) =>
          <li key={person.id} id={`person-${index}`} role="option" aria-selected={index === active}
            onPointerDown={(event) => handlePointerDown(event, person)}
            onPointerMove={handlePointerMove}
            onPointerUp={(event) => handlePointerUp(event, person)}>
            {person.name}
          </li>) : <li role="presentation" className="no-match">No matching people. Try another name.</li>}
      </ul>}
    </div>
    <div className="guess-actions">
      <button type="button" disabled={locked} onClick={() => void play(onSkip)}>
        Skip
      </button>
      <button className="primary primary-compact" type="submit" disabled={disabled || (!pending && !query.trim())}>
        {busy ? "Checking..." : pending ? "Retry pending guess" : "Make a guess"} <span aria-hidden="true">&#8594;</span>
      </button>
    </div>
  </form>;
}
