import { useEffect, useState, type RefObject } from "react";

const STACKED_LAYOUT_MAX_WIDTH = 760;

/** Tracks an element's height so a sibling column can match it; null on the stacked mobile layout. */
export function useSyncedHeight(ref: RefObject<HTMLElement | null>) {
  const [height, setHeight] = useState<number | null>(null);

  useEffect(() => {
    const element = ref.current;
    if (!element) return;
    const sync = () => {
      setHeight(window.innerWidth <= STACKED_LAYOUT_MAX_WIDTH ? null :
        Math.round(element.getBoundingClientRect().height));
    };
    sync();
    const observer = new ResizeObserver(sync);
    observer.observe(element);
    window.addEventListener("resize", sync);
    return () => {
      observer.disconnect();
      window.removeEventListener("resize", sync);
    };
  }, []);

  return height;
}
