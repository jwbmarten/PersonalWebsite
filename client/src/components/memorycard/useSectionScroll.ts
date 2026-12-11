// EXPERIMENT (development server only): see SectionScroll.tsx and lib/memorycard/sectionScroll.ts.
import { useEffect, useState } from "react";
import { sectionFadeEnabled, sectionScrollMode, type SectionScrollMode } from "../../lib/memorycard/sectionScroll";
import { installRelaxedSnap } from "./relaxedSnap";
import { useMediaQuery } from "./useMediaQuery";

const PHONE = "(max-width: 639px)";

/** Whether the experiment applies (flag on and a phone-width viewport). While it does, marks
 *  <html> for the stylesheet and keeps the sticky navigation's height in --mc-snap-nav. */
export function useSectionScroll(): boolean {
  const [mode] = useState<SectionScrollMode>(() => sectionScrollMode());
  const [fade] = useState(() => sectionFadeEnabled());
  const phone = useMediaQuery(PHONE);
  const active = mode !== "off" && phone;
  useEffect(() => {
    if (!active) return;
    const root = document.documentElement;
    root.dataset.mcSnap = mode;
    if (fade) root.dataset.mcSnapFade = "";
    const bar = document.querySelector<HTMLElement>(".mc-sitebar");
    const measure = () => {
      if (bar) root.style.setProperty("--mc-snap-nav", `${bar.getBoundingClientRect().height}px`);
    };
    measure();
    const observer = new ResizeObserver(measure);
    if (bar) observer.observe(bar);
    const uninstall = mode === "relaxed" ? installRelaxedSnap() : undefined;
    const untrack = trackActiveScreen(bar, fade);
    return () => {
      uninstall?.();
      untrack();
      observer.disconnect();
      delete root.dataset.mcSnap;
      delete root.dataset.mcSnapFade;
      root.style.removeProperty("--mc-snap-nav");
    };
  }, [active, mode, fade]);
  return active;
}

/** A screen whose markers show must fill at least this much of the area under the navigation. */
const ACTIVE_COVERAGE = 0.9;
/** The section fade (?section-fade=1): a screen is fully opaque from FADE_FULL coverage of the
 *  view, fully transparent at FADE_NONE or less, smoothly in between. */
const FADE_FULL = 0.95;
const FADE_NONE = 0.25;

const smoothstep = (a: number, b: number, x: number) => {
  const t = Math.min(1, Math.max(0, (x - a) / (b - a)));
  return t * t * (3 - 2 * t);
};

/**
 * Per screen, how much of the area under the navigation it covers. The screen that (nearly)
 * fills the view gets data-active, so only its markers show (sectionScroll.css fades the others):
 * never the outgoing screen's "next" and the incoming screen's "previous" together. With the
 * section fade, each screen's opacity (--mc-snap-fade) follows its coverage too, so it is tied to
 * the scroll position, not to time: a screen filling the view, including anywhere inside one
 * taller than the view, is always fully opaque. The first screen counts from the top of the page
 * (the masthead fades with it), the last to the end of the page (its footnote and footer).
 * Visual only: a passive scroll listener, one read per frame at most; it never scrolls anything.
 */
function trackActiveScreen(bar: HTMLElement | null, fade: boolean): () => void {
  let frame = 0;
  const masthead = document.querySelector<HTMLElement>(".mc-root header");
  const update = () => {
    frame = 0;
    const top = bar ? bar.getBoundingClientRect().bottom : 0;
    const bottom = window.innerHeight;
    const visible = Math.max(1, bottom - top);
    const coverage = (from: number, to: number) => Math.max(0, Math.min(to, bottom) - Math.max(from, top)) / visible;
    const screens = [...document.querySelectorAll<HTMLElement>(".mc-snap")];
    screens.forEach((el, i) => {
      const r = el.getBoundingClientRect();
      const covered = coverage(r.top, i === screens.length - 1 ? Infinity : r.bottom);
      el.toggleAttribute("data-active", covered >= ACTIVE_COVERAGE);
      if (fade) el.style.setProperty("--mc-snap-fade", smoothstep(FADE_NONE, FADE_FULL, covered).toFixed(3));
    });
    const winners = document.querySelector<HTMLElement>(".mc-winners");
    if (fade && winners) {
      const first = smoothstep(FADE_NONE, FADE_FULL, coverage(-Infinity, winners.getBoundingClientRect().bottom)).toFixed(3);
      winners.style.setProperty("--mc-snap-fade", first);
      masthead?.style.setProperty("--mc-snap-fade", first);
    }
  };
  const schedule = () => {
    if (!frame) frame = requestAnimationFrame(update);
  };
  // Screens taller than the view get data-tall (trailing space before their "next" marker, in
  // sectionScroll.css), so their last chart or table can be centred without leaving the screen's
  // snap area. Measured without that space, so adding it can't flip the result.
  const measureTall = () => {
    const visible = window.innerHeight - (bar ? bar.getBoundingClientRect().height : 0);
    for (const el of document.querySelectorAll<HTMLElement>(".mc-snap")) {
      const content = el.querySelector<HTMLElement>(".mc-snap__content");
      const trail = content ? parseFloat(getComputedStyle(content).paddingBottom) || 0 : 0;
      el.toggleAttribute("data-tall", el.offsetHeight - trail > visible + 1);
    }
  };
  const onResize = () => {
    measureTall();
    schedule();
  };
  measureTall();
  update();
  const observer = new ResizeObserver(onResize);
  observer.observe(document.body);
  window.addEventListener("scroll", schedule, { passive: true });
  window.addEventListener("resize", onResize);
  return () => {
    cancelAnimationFrame(frame);
    observer.disconnect();
    window.removeEventListener("scroll", schedule);
    window.removeEventListener("resize", onResize);
    document.querySelectorAll(".mc-snap[data-active], .mc-snap[data-tall]").forEach((el) => {
      el.removeAttribute("data-active");
      el.removeAttribute("data-tall");
    });
    document.querySelectorAll<HTMLElement>(".mc-snap, .mc-winners").forEach((el) => el.style.removeProperty("--mc-snap-fade"));
    masthead?.style.removeProperty("--mc-snap-fade");
  };
}
