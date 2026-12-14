import { useEffect, useRef, useState, type Ref } from "react";
import type { Game } from "../api";
import { formatPuzzleDate, isFinished, type Preview } from "../game";

type Props = {
  ref: Ref<HTMLElement>;
  game: Game | null;
  loading: boolean;
  preview: Preview;
};

type ImageState = "loading" | "ready" | "error";

/** The card around the puzzle image, with a placeholder until a round has loaded. */
export function MosaicCard({ ref, game, loading, preview }: Props) {
  usePreloadedImages(game);

  const outcome = game?.status === "won" ? " won" : game?.status === "lost" ? " lost" : "";
  return <section ref={ref} className={`mosaic-card${outcome}`}
    aria-label={game?.mode === "practice" ? "Practice face" : "Daily mosaic"}>
    <div className="card-heading">
      <span>{!game || game.mode === "daily" ?
        <time dateTime={game?.date ?? ""}>{game ? formatPuzzleDate(game.date) : "Today's puzzle"}</time> :
        "Practice mode"}</span>
      <span className="live-tag">{game?.mode === "practice" ? "PRACTICE / UNSCORED" : "DAILY / UTC"}</span>
    </div>
    {game ? <MosaicImage game={game} loading={loading} preview={preview} /> : <>
      <div className="mosaic-frame" aria-busy={loading}>
        <div className="placeholder" role="status">{loading ? "Preparing today's mosaic..." : "Your image will appear here."}</div>
      </div>
      <div className="mosaic-caption"><span>Made of familiar faces</span></div>
    </>}
  </section>;
}

/** The selected reveal level, or the original portrait after the round, with loading and retry states. */
function MosaicImage({ game, loading, preview }: { game: Game; loading: boolean; preview: Preview }) {
  const [imageState, setImageState] = useState<ImageState>("loading");
  const [imageRetry, setImageRetry] = useState(0);
  const image = useRef<HTMLImageElement>(null);

  const level = game.levels.find((level) => level.level === preview) ?? game.level;
  const originalUrl = preview === "original" && isFinished(game) ? game.original_image_url : null;
  const imageUrl = originalUrl ?? level.url;

  useEffect(() => {
    setImageState("loading");
    setImageRetry(0);
  }, [imageUrl]);

  // An image served from cache can finish loading before React attaches onLoad.
  useEffect(() => {
    const element = image.current;
    if (!element || imageState !== "loading") return;
    if (element.complete) setImageState(element.naturalWidth > 0 ? "ready" : "error");
  }, [imageUrl, imageRetry, imageState]);

  return <>
    <div className="mosaic-frame" aria-busy={loading || imageState === "loading"}>
      <img key={`${imageUrl}-${imageRetry}`}
        ref={image}
        src={`${imageUrl}${imageRetry ? `?retry=${imageRetry}` : ""}`}
        alt={originalUrl ?
          "Original portrait revealed after finishing the game." :
          `Photo reveal, detail level ${level.level} of ${game.max_attempts}. Identify the hidden person.`}
        width={level.width} height={level.height}
        onLoad={() => setImageState("ready")} onError={() => setImageState("error")} />
      {imageState === "loading" && <div className="image-overlay" role="status">Loading image...</div>}
      {imageState === "error" && <div className="image-overlay">
        <p role="alert">The image could not load.</p>
        <button onClick={() => { setImageState("loading"); setImageRetry((value) => value + 1); }}>Retry image</button>
      </div>}
    </div>
    <div className="mosaic-caption">
      <span>{originalUrl ? "Original portrait" : `Detail ${level.level} / ${game.max_attempts}`}</span>
      <a href={game.credits_url} target="_blank" rel="noreferrer">Photo credits <span aria-hidden="true">&#8599;</span></a>
    </div>
  </>;
}

/** Warms the browser cache so later reveal levels appear without a delay. */
function usePreloadedImages(game: Game | null) {
  const preloaded = useRef(new Set<string>());

  useEffect(() => {
    if (!game) return;
    const urls = game.levels.map((level) => level.url);
    if (game.original_image_url) urls.push(game.original_image_url);
    for (const url of urls) {
      if (preloaded.current.has(url)) continue;
      preloaded.current.add(url);
      new Image().src = url;
    }
  }, [game?.puzzle_id, game?.practice_id, game?.original_image_url, game?.levels]);
}
