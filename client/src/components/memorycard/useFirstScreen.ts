import { useLayoutEffect, type RefObject } from "react";

/**
 * The phones' first screen (D129): keeps `--mc-first-screen-top` on the element, its distance
 * from the top of the page, so the stylesheet can stretch it to the bottom of the visible
 * viewport (`min-height: calc(100svh - …)`, phones only). Remeasured when anything on the page
 * changes size (the masthead, fonts, the content loading) and on resizing; reading one rectangle
 * per frame at most. Unset, the stylesheet's fallback leaves the element its natural height.
 */
export function useFirstScreenTop(ref: RefObject<HTMLElement | null>): void {
  useLayoutEffect(() => {
    const el = ref.current;
    if (!el) return;
    const measure = () => {
      const top = el.getBoundingClientRect().top + window.scrollY;
      el.style.setProperty("--mc-first-screen-top", `${Math.round(top)}px`);
    };
    let frame = 0;
    const schedule = () => {
      cancelAnimationFrame(frame);
      frame = requestAnimationFrame(measure);
    };
    measure();
    const observer = new ResizeObserver(schedule);
    observer.observe(document.body);
    window.addEventListener("resize", schedule);
    void document.fonts?.ready.then(schedule);
    return () => {
      cancelAnimationFrame(frame);
      observer.disconnect();
      window.removeEventListener("resize", schedule);
    };
  }, [ref]);
}
