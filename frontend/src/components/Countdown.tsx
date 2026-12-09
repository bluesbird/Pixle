import { useEffect, useState } from "react";
import { formatCountdown } from "../game";

/** Time until the next daily puzzle. Ticks on its own so the rest of the page does not re-render every second. */
export function Countdown() {
  const [now, setNow] = useState(() => Date.now());

  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, []);

  return <span className="footer-countdown" role="status" aria-live="polite">
    Next in {formatCountdown(now).split(/(\d+)/).filter(Boolean).map((part, index) =>
      /\d/.test(part) ? <b key={index}>{part}</b> : <span key={index} className="countdown-unit">{part}</span>)}
  </span>;
}
