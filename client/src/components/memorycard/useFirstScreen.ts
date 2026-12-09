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

/** Scroll, in px, over which the phones' "Daily results" pointer fades out (D130; 60 since D131). */
const FADE_DISTANCE = 60;
/** With reduced motion it simply hides once the page has scrolled this far. */
const REDUCED_HIDE_AT = 24;

/**
 * The phones' "Daily results" pointer (D130, D131): fully visible at the top of the page, fading
 * smoothly as the page scrolls and hidden, out of the tab order and untappable, after
 * FADE_DISTANCE px; only its opacity and visibility change, so nothing moves. With reduced motion there is no gradual fade: it shows at the top and is
 * hidden once scrolled. Scroll-linked, one style write per frame at most.
 */
export function useFadeOnScroll(ref: RefObject<HTMLElement | null>): void {
  useLayoutEffect(() => {
    const el = ref.current;
    if (!el) return;
    const reduced = window.matchMedia("(prefers-reduced-motion: reduce)");
    const update = () => {
      const y = Math.max(0, window.scrollY);
      const opacity = reduced.matches
        ? (y < REDUCED_HIDE_AT ? 1 : 0)
        : Math.max(0, 1 - y / FADE_DISTANCE);
      el.style.opacity = String(opacity);
      el.style.visibility = opacity === 0 ? "hidden" : "";
    };
    let frame = 0;
    const schedule = () => {
      cancelAnimationFrame(frame);
      frame = requestAnimationFrame(update);
    };
    update();
    window.addEventListener("scroll", schedule, { passive: true });
    reduced.addEventListener("change", update);
    return () => {
      cancelAnimationFrame(frame);
      window.removeEventListener("scroll", schedule);
      reduced.removeEventListener("change", update);
    };
  }, [ref]);
}
