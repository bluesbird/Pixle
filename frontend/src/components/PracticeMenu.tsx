import { useEffect, useRef, useState } from "react";
import type { PracticeKind } from "../api";

const PRACTICE_MODES: { kind: PracticeKind; label: string }[] = [
  { kind: "pixelated", label: "Pixelated" },
  { kind: "mosaic", label: "Mosaic" },
];

type Props = {
  active: PracticeKind | null;
  disabled: boolean;
  onStart: (kind: PracticeKind) => void;
};

/** Masthead dropdown that starts a practice game. Closes on pick, Escape, or a click outside. */
export function PracticeMenu({ active, disabled, onStart }: Props) {
  const [open, setOpen] = useState(false);
  const root = useRef<HTMLDivElement>(null);
  const toggle = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!open) return;
    const onPointerDown = (event: PointerEvent) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false);
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== "Escape") return;
      setOpen(false);
      toggle.current?.focus();
    };
    document.addEventListener("pointerdown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [open]);

  return <div className="practice-menu" ref={root}>
    <button ref={toggle} className={`top-action practice-toggle${active ? " active" : ""}`} type="button"
      aria-expanded={open} aria-controls="practice-menu-list" onClick={() => setOpen(!open)}>
      Practice
      <svg viewBox="0 0 12 12" aria-hidden="true" focusable="false"><path d="m3 4.5 3 3 3-3" /></svg>
    </button>
    {open && <div className="practice-menu-list" id="practice-menu-list">
      {PRACTICE_MODES.map(({ kind, label }) =>
        <button key={kind} className="practice-option" type="button"
          aria-pressed={active === kind}
          disabled={disabled}
          onClick={() => {
            setOpen(false);
            onStart(kind);
          }}>
          {label}
          {active === kind && <svg viewBox="0 0 6 6" aria-hidden="true" focusable="false"><circle cx="3" cy="3" r="3" /></svg>}
        </button>)}
    </div>}
  </div>;
}
