import { useEffect, useState } from "react";

type Theme = "light" | "dark";

const THEME_KEY = "pixle.theme.v2";
const LEGACY_THEME_KEY = "pixle.theme.v1";
const DARK_QUERY = "(prefers-color-scheme: dark)";

function savedTheme(): Theme | null {
  try {
    const saved = window.localStorage.getItem(THEME_KEY);
    if (saved === "light" || saved === "dark") return saved;
    return window.localStorage.getItem(LEGACY_THEME_KEY) === "dark" ? "dark" : null;
  } catch {
    return null;
  }
}

function systemPrefersDark() {
  return typeof window.matchMedia === "function" && window.matchMedia(DARK_QUERY).matches;
}

/** Follows the system theme until the player picks one, then remembers that choice. */
export function useTheme() {
  const [override, setOverride] = useState<Theme | null>(savedTheme);
  const [systemDark, setSystemDark] = useState(systemPrefersDark);
  const [storageError, setStorageError] = useState("");
  const darkMode = override === null ? systemDark : override === "dark";

  useEffect(() => {
    if (typeof window.matchMedia !== "function") return;
    const preference = window.matchMedia(DARK_QUERY);
    const update = () => setSystemDark(preference.matches);
    preference.addEventListener("change", update);
    return () => preference.removeEventListener("change", update);
  }, []);

  useEffect(() => {
    document.documentElement.dataset.theme = darkMode ? "dark" : "light";
  }, [darkMode]);

  function toggle() {
    const next: Theme = darkMode ? "light" : "dark";
    setOverride(next);
    try {
      window.localStorage.setItem(THEME_KEY, next);
    } catch {
      setStorageError("Your theme preference could not be saved in browser storage.");
    }
  }

  return { darkMode, toggle, storageError };
}
