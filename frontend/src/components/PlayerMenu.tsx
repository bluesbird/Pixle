import { useEffect, useRef, useState, type FormEvent } from "react";
import { errorMessage, type Session } from "../api";

/** What the dropdown shows: nothing, the hint after a first sign-in, the menu, or the rename form. */
type View = "closed" | "welcome" | "menu" | "rename";

type Props = {
  session: Session | null;
  /** True after a first sign-in, which gave the player a random username. */
  welcome: boolean;
  onSignIn: () => void;
  onSignOut: () => void;
  onChangeUsername: (username: string) => Promise<void>;
};

/** Masthead sign-in link, or for a signed-in player a dropdown under their username. Closes on pick, Escape, or a click outside. */
export function PlayerMenu({ session, welcome, onSignIn, onSignOut, onChangeUsername }: Props) {
  const [view, setView] = useState<View>("closed");
  const open = view !== "closed";
  const root = useRef<HTMLDivElement>(null);
  const toggle = useRef<HTMLButtonElement>(null);
  const signedIn = session?.signed_in ?? false;

  function close() {
    setView("closed");
    toggle.current?.focus();
  }

  useEffect(() => {
    if (welcome && signedIn) setView("welcome");
  }, [welcome, signedIn]);

  useEffect(() => {
    if (!open) return;
    const onPointerDown = (event: PointerEvent) => {
      if (!root.current?.contains(event.target as Node)) setView("closed");
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") close();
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
      aria-expanded={open} aria-controls="player-menu-list" onClick={() => setView(open ? "closed" : "menu")}>
      <span>{session.username}</span>
      <svg viewBox="0 0 12 12" aria-hidden="true" focusable="false"><path d="m3 4.5 3 3 3-3" /></svg>
    </button>
    {view === "welcome" && <div className="practice-menu-list player-welcome" id="player-menu-list">
      <p>You're <strong>{session.username}</strong>.</p>
      <button className="practice-option" type="button" onClick={() => setView("rename")}>Change it?</button>
    </div>}
    {view === "menu" && <div className="practice-menu-list" id="player-menu-list">
      <button className="practice-option" type="button" onClick={() => setView("rename")}>Change username</button>
      <button className="practice-option" type="button"
        onClick={() => {
          setView("closed");
          onSignOut();
        }}>
        Sign out
      </button>
    </div>}
    {view === "rename" && <RenameForm username={session.username} onCancel={close}
      onSave={async (username) => {
        await onChangeUsername(username);
        close();
      }} />}
  </div>;
}

type RenameFormProps = {
  username: string;
  onSave: (username: string) => Promise<void>;
  onCancel: () => void;
};

/** The username in a field to edit. A refused name keeps the form open and says why. */
function RenameForm({ username, onSave, onCancel }: RenameFormProps) {
  const [draft, setDraft] = useState(username);
  const [saving, setSaving] = useState(false);
  const [failure, setFailure] = useState("");

  async function save(event: FormEvent) {
    event.preventDefault();
    setSaving(true);
    setFailure("");
    try {
      await onSave(draft);
    } catch (error) {
      setFailure(errorMessage(error));
      setSaving(false);
    }
  }

  return <form className="practice-menu-list rename-form" id="player-menu-list" onSubmit={(event) => void save(event)}>
    <label htmlFor="player-username">Username</label>
    <input id="player-username" value={draft} autoFocus autoComplete="off" spellCheck={false}
      onChange={(event) => setDraft(event.target.value)} />
    {failure && <p className="rename-error" role="alert">{failure}</p>}
    <div className="rename-actions">
      <button type="button" onClick={onCancel}>Cancel</button>
      <button className="primary" type="submit" disabled={saving}>Save</button>
    </div>
  </form>;
}
