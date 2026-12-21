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

/** Sign-in link at the far right of the masthead, or for a signed-in player a button with their username in the same
 * place that opens a dropdown. Closes on pick, Escape, or a click outside. */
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
  if (!session.signed_in) {
    return <a className="top-action account-button account" href="/api/sign-in/google" onClick={onSignIn}>
      <PersonIcon />Sign in
    </a>;
  }
  return <div className="practice-menu account" ref={root}>
    <button ref={toggle} className="top-action account-button" type="button" aria-label={`Account: ${session.username}`}
      title={session.username} aria-expanded={open} aria-controls="player-menu-list"
      onClick={() => setView(open ? "closed" : "menu")}>
      <PersonIcon /><span>{shortName(session.username)}</span>
    </button>
    {view === "welcome" && <div className="practice-menu-list player-panel" id="player-menu-list">
      <p className="player-note">You're <strong>{session.username}</strong>.</p>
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

/** The username as it fits the masthead: past 10 characters, its first 8 and an ellipsis. */
function shortName(username: string) {
  return username.length > 10 ? `${username.slice(0, 8).trimEnd()}…` : username;
}

function PersonIcon() {
  return <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false">
    <circle cx="12" cy="8" r="4" />
    <path d="M4 20.5c0-4.1 3.6-6.5 8-6.5s8 2.4 8 6.5V21H4Z" />
  </svg>;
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
