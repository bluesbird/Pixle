import { useEffect, useRef, useState } from "react";
import type { Session } from "../api";

type Props = {
  session: Session | null;
  onSignIn: () => void;
  onSignOut: () => void;
};

/** Masthead sign-in link, or for a signed-in player a dropdown under their username. Closes on pick, Escape, or a click outside. */
export function PlayerMenu({ session, onSignIn, onSignOut }: Props) {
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

  if (!session) return null;
  if (!session.signed_in) return <a className="top-action sign-in-link" href="/api/sign-in/google" onClick={onSignIn}>Sign in</a>;
  return <div className="practice-menu player-menu" ref={root}>
    <button ref={toggle} className="top-action practice-toggle player-toggle" type="button"
      aria-expanded={open} aria-controls="player-menu-list" onClick={() => setOpen(!open)}>
      <span>{session.username}</span>
      <svg viewBox="0 0 12 12" aria-hidden="true" focusable="false"><path d="m3 4.5 3 3 3-3" /></svg>
    </button>
    {open && <div className="practice-menu-list" id="player-menu-list">
      <button className="practice-option" type="button"
        onClick={() => {
          setOpen(false);
          onSignOut();
        }}>
        Sign out
      </button>
    </div>}
  </div>;
}
