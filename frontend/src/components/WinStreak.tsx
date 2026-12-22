/** The win streak as a number and a flame, after a midpoint that separates it from the text before it. Shows nothing
 * without a win streak. */
export function WinStreak({ count }: { count: number }) {
  if (count === 0) return null;
  return <>
    <span aria-hidden="true"> · </span>
    <span className="win-streak" role="img" aria-label={`Win streak: ${count}`} title={`Win streak: ${count}`}>
      {count}
      <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false">
        <path d="M12.5 1.5c.6 3.6 6.8 6.9 6.8 13.2a7.3 7.3 0 0 1-14.6 0c0-3 1.5-5.2 3.2-6.9.2 1.9.9 3 2 3.6-.5-3.9.4-7.4 2.6-9.9Z" />
      </svg>
    </span>
  </>;
}
