import { useCallback, useState } from "react";
import { pendingSchema, type Game, type Pending } from "../api";

const PENDING_KEY = "pixle.pending.v1";

/**
 * Keeps an unconfirmed guess in sessionStorage so it can be retried with the
 * same request ID after a dropped response or a reload.
 */
export function usePendingSubmission() {
  const [pending, setPending] = useState<Pending | null>(null);
  const [storageError, setStorageError] = useState("");

  const remember = useCallback((value: Pending | null) => {
    setPending(value);
    try {
      if (value) sessionStorage.setItem(PENDING_KEY, JSON.stringify(value));
      else sessionStorage.removeItem(PENDING_KEY);
    } catch {
      setStorageError("Browser storage is unavailable. Keep this tab open while retrying a submission.");
    }
  }, []);

  /** Restores a saved guess if it belongs to the given daily game, and returns it. */
  const restore = useCallback((game: Game | null): Pending | null => {
    try {
      const saved = sessionStorage.getItem(PENDING_KEY);
      if (!saved) return null;
      const parsed = pendingSchema.safeParse(JSON.parse(saved));
      if (!parsed.success) {
        sessionStorage.removeItem(PENDING_KEY);
        setStorageError("An unreadable saved submission was removed. Server progress is unchanged.");
        return null;
      }
      if (game && parsed.data.mode === "daily" && parsed.data.date === game.date) {
        setPending(parsed.data);
        return parsed.data;
      }
      sessionStorage.removeItem(PENDING_KEY);
      setPending(null);
      return null;
    } catch {
      setStorageError("Browser storage is unavailable or unreadable. Keep this tab open while retrying a submission.");
      return null;
    }
  }, []);

  return { pending, remember, restore, storageError };
}
