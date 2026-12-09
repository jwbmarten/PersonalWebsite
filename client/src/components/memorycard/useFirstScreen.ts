import { useLayoutEffect, type RefObject } from "react";
import { fitCrtScreen } from "./ui/crtFit";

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

const PHONE = "(max-width: 639px)";
/** How far, in px of `--mc-stack-x`, the stacked screens may shrink below their base size before
 *  the compact layout takes over (D142): every growing size at about 83% of its base, the game's
 *  name still 0.75 rem. Tried in STACK_STEP steps, the largest that fits winning. */
const STACK_MIN_X = -80;
const STACK_STEP = 10;

/**
 * The phones' Daily winners layout (D133, D142): the stacked screens (D132) where the whole
 * section, from its top to the bottom of the "Daily results" pointer, fits the small viewport
 * (browser toolbars shown: `100svh`), at their base size or, on a slightly shorter phone, shrunk
 * moderately (an inline `--mc-stack-x` down to STACK_MIN_X); otherwise the compact cards (D117,
 * D128). Until D142 the base size was also the minimum, so a phone only 22 px shorter than the
 * 390 × 844 the size was set on (a Pixel 8 in Chrome: 412 × 807) fell back to compact. Sets `data-layout`
 * ("stacked" or "compact") on the section; the stylesheet does the rest.
 *
 * The test lays the section out stacked at its natural height (no first-screen minimum, the
 * screens sized to their content), reads where the pointer ends (at each size tried), then settles
 * on a layout, all
 * synchronously, so nothing in between is painted; transitions are off meanwhile
 * (`data-measuring`), since the reduced-motion rule gives every property a tiny one and a
 * synchronous read would otherwise see the old values. Its inputs (the small viewport's height, the
 * page above the section and the stacked layout's own height) don't depend on the layout chosen,
 * so the choice can't oscillate; and the small viewport doesn't change as toolbars collapse or
 * reappear, so scrolling never switches it. Rechecked when the content changes (`content`), when
 * anything on the page resizes (fonts, the masthead's image, an orientation change) and on
 * resizing; tablets and desktops (640 px and up) get no attribute.
 */
export function useWinnersLayout(ref: RefObject<HTMLElement | null>, content: unknown): void {
  useLayoutEffect(() => {
    const el = ref.current;
    if (!el) return;
    const phone = window.matchMedia(PHONE);
    // The small viewport's height, read from a hidden fixed element (100vh where svh is unknown).
    const probe = document.createElement("div");
    probe.setAttribute("aria-hidden", "true");
    probe.style.cssText = "position:fixed;top:0;left:0;width:0;height:100vh;height:100svh;visibility:hidden;pointer-events:none";
    document.body.append(probe);
    const screens = () => el.querySelectorAll<HTMLElement>(".mc-crt").forEach(fitCrtScreen);
    const choose = () => {
      if (!phone.matches) {
        delete el.dataset.layout;
        return;
      }
      const more = el.querySelector<HTMLElement>(".mc-winners__more");
      if (!more) return;
      const minHeight = el.style.minHeight;
      const room = probe.getBoundingClientRect().height + 0.5;
      el.dataset.measuring = "";
      el.dataset.layout = "stacked";
      el.style.minHeight = "0px";
      const fits = () => {
        screens();
        return more.getBoundingClientRect().bottom + window.scrollY <= room;
      };
      // The base size (or the taller phones' larger one, from the stylesheet) first; then smaller
      // steps down to STACK_MIN_X before giving up on the stacked layout (D142).
      el.style.removeProperty("--mc-stack-x");
      let layout = fits() ? "stacked" : "compact";
      for (let x = -STACK_STEP; layout === "compact" && x >= STACK_MIN_X; x -= STACK_STEP) {
        el.style.setProperty("--mc-stack-x", `${x}px`);
        if (fits()) layout = "stacked";
      }
      if (layout === "compact") el.style.removeProperty("--mc-stack-x");
      el.style.minHeight = minHeight;
      el.dataset.layout = layout;
      screens();
      delete el.dataset.measuring;
    };
    let frame = 0;
    const schedule = () => {
      cancelAnimationFrame(frame);
      frame = requestAnimationFrame(choose);
    };
    choose();
    const observer = new ResizeObserver(schedule);
    observer.observe(document.body);
    window.addEventListener("resize", schedule);
    phone.addEventListener("change", choose);
    void document.fonts?.ready.then(schedule);
    return () => {
      cancelAnimationFrame(frame);
      observer.disconnect();
      window.removeEventListener("resize", schedule);
      phone.removeEventListener("change", choose);
      probe.remove();
    };
  }, [ref, content]);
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
