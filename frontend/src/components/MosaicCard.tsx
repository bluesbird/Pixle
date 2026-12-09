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

/** The puzzle image at the selected reveal level, with loading and retry states. */
export function MosaicCard({ ref, game, loading, preview }: Props) {
  const [imageState, setImageState] = useState<ImageState>("loading");
  const [imageRetry, setImageRetry] = useState(0);
  const image = useRef<HTMLImageElement>(null);

  const showOriginal = preview === "original" && game !== null && isFinished(game) && !!game.original_image_url;
  const selectedLevel = !game || preview === "original" ? null :
    game.levels.find((level) => level.level === preview) ?? game.level;
  const imageUrl = !game ? "" : showOriginal ? game.original_image_url! : (selectedLevel?.url ?? game.level.url);
  const imageLevel = selectedLevel?.level ?? game?.level.level ?? 1;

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
    <div className="mosaic-frame" aria-busy={loading || imageState === "loading"}>
      {game ? <>
        <img key={`${imageUrl}-${imageRetry}`}
          ref={image}
          src={`${imageUrl}${imageRetry ? `?retry=${imageRetry}` : ""}`}
          alt={preview === "original" ?
            "Original portrait revealed after finishing the game." :
            `Photo reveal, detail level ${imageLevel} of ${game.max_attempts}. Identify the hidden person.`}
          width={selectedLevel?.width ?? game.level.width} height={selectedLevel?.height ?? game.level.height}
          onLoad={() => setImageState("ready")} onError={() => setImageState("error")} />
        {imageState === "loading" && <div className="image-overlay" role="status">Loading image...</div>}
        {imageState === "error" && <div className="image-overlay">
          <p role="alert">The image could not load.</p>
          <button onClick={() => { setImageState("loading"); setImageRetry((value) => value + 1); }}>Retry image</button>
        </div>}
      </> : <div className="placeholder" role="status">{loading ? "Preparing today's mosaic..." : "Your image will appear here."}</div>}
    </div>
    <div className="mosaic-caption">
      <span>{game ? (preview === "original" ? "Original portrait" : `Detail ${imageLevel} / ${game.max_attempts}`) : "Made of familiar faces"}</span>
      {game && <a href={game.credits_url} target="_blank" rel="noreferrer">Photo credits <span aria-hidden="true">&#8599;</span></a>}
    </div>
  </section>;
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
