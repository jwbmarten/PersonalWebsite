// EXPERIMENT (development server only): ?section-scroll=relaxed, a gentler alternative to CSS
// scroll snapping for the phones' one-screen-per-section Overview (SectionScroll.tsx).
//
// Nothing intercepts the user's scrolling: every listener is passive and none calls
// preventDefault. Only after a gesture and its momentum have fully settled (scrollend, then a
// short pause with no finger on the screen) does it look at the result, and only if a section
// boundary is left part-way across the screen does it make one eased correction (~400–600 ms),
// to the next section if the gesture moved far enough towards it, otherwise back. Inside a section
// taller than the screen (no boundary in view) it never moves anything. Any touch, wheel, key or
// pointer press cancels a correction in flight.

/** Fraction of the visible height the user must scroll a neighbouring screen into view before
 *  a settle moves on to it; less than this returns to the screen they came from. */
const ADVANCE_FRACTION = 0.3;
/** Pause after the scroll (and its momentum) ends before correcting, so nothing tugs at once. */
const SETTLE_DELAY_MS = 220;
/** Fallback where scrollend is unsupported: this long with no scroll event counts as settled. */
const IDLE_FALLBACK_MS = 200;
/** A boundary within this many px of an edge counts as aligned. */
const ALIGNED_PX = 2;

let frame = 0;
let animating = false;

function navHeight(): number {
  const value = parseFloat(getComputedStyle(document.documentElement).getPropertyValue("--mc-snap-nav"));
  return Number.isFinite(value) ? value : 49;
}

function maxScroll(): number {
  return document.documentElement.scrollHeight - window.innerHeight;
}

const ease = (t: number) => (t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2);

export function cancelSnapAnimation(): void {
  cancelAnimationFrame(frame);
  animating = false;
}

/** Eased scroll to `top`: 400 ms, up to 600 ms for long distances; instant with reduced motion. */
export function animateScrollTo(top: number): void {
  cancelSnapAnimation();
  const target = Math.max(0, Math.min(maxScroll(), Math.round(top)));
  const from = window.scrollY;
  const distance = target - from;
  if (Math.abs(distance) < 1) return;
  if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
    window.scrollTo({ top: target, behavior: "instant" });
    return;
  }
  const duration = 400 + Math.min(200, Math.abs(distance) / 4);
  const start = performance.now();
  animating = true;
  const step = (now: number) => {
    const t = Math.min(1, (now - start) / duration);
    window.scrollTo({ top: from + distance * ease(t), behavior: "instant" });
    if (t < 1 && animating) frame = requestAnimationFrame(step);
    else animating = false;
  };
  frame = requestAnimationFrame(step);
}

/** Scroll so `el`'s top sits right under the sticky navigation ("top": the page's top). */
export function scrollToScreen(el: HTMLElement | "top"): void {
  animateScrollTo(el === "top" ? 0 : el.getBoundingClientRect().top + window.scrollY - navHeight());
}

/** Installs the relaxed settling; returns its removal. */
export function installRelaxedSnap(): () => void {
  let touching = false;
  let timer = 0;
  let restY = window.scrollY; // where the page last came to rest
  let startY: number | null = null; // where the current gesture began

  const settle = () => {
    if (touching || animating) return;
    const y = window.scrollY;
    const from = startY ?? restY;
    startY = null;
    restY = y;
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;

    const nav = navHeight();
    const top = y + nav; // the visible area under the navigation, in page coordinates
    const bottom = y + window.innerHeight;
    const visible = bottom - top;
    // Section boundaries (each screen's top) strictly inside the visible area.
    const inView = [...document.querySelectorAll<HTMLElement>(".mc-snap")]
      .map((el) => el.getBoundingClientRect().top + y)
      .filter((p) => p > top + ALIGNED_PX && p < bottom - ALIGNED_PX);
    if (inView.length === 0) return; // aligned, or inside a tall section: leave it be
    const middle = (top + bottom) / 2;
    const p = inView.reduce((a, b) => (Math.abs(b - middle) < Math.abs(a - middle) ? b : a));

    const nextTop = p - nav; // the lower screen aligned under the navigation
    const prevEnd = p - window.innerHeight; // the upper screen's end at the bottom of the screen
    const revealed = bottom - p; // how much of the lower screen shows
    const covered = p - top; // how much of the upper screen shows
    const moved = y - from;
    let target: number;
    if (moved > 0) target = revealed >= visible * ADVANCE_FRACTION ? nextTop : prevEnd;
    else if (moved < 0) target = covered >= visible * ADVANCE_FRACTION ? prevEnd : nextTop;
    else target = revealed >= covered ? nextTop : prevEnd;
    animateScrollTo(target);
    restY = Math.max(0, Math.min(maxScroll(), target));
  };

  const schedule = (delay: number) => {
    clearTimeout(timer);
    timer = window.setTimeout(settle, delay);
  };
  const hasScrollEnd = "onscrollend" in window;
  const onScroll = () => {
    if (animating) return;
    if (startY === null) startY = restY;
    clearTimeout(timer);
    if (!hasScrollEnd) schedule(IDLE_FALLBACK_MS);
  };
  const onScrollEnd = () => {
    if (!animating) schedule(SETTLE_DELAY_MS);
  };
  const onTouchStart = () => {
    touching = true;
    if (animating) cancelSnapAnimation();
    clearTimeout(timer);
    startY ??= window.scrollY;
  };
  const onTouchEnd = () => {
    touching = false;
    // A tap or a hold without scrolling has no scrollend: settle anyway if left mid-boundary.
    schedule(hasScrollEnd ? SETTLE_DELAY_MS + 150 : IDLE_FALLBACK_MS);
  };
  const interrupt = () => {
    if (animating) {
      cancelSnapAnimation();
      restY = window.scrollY;
    }
  };

  const passive = { passive: true } as const;
  window.addEventListener("scroll", onScroll, passive);
  window.addEventListener("scrollend", onScrollEnd, passive);
  window.addEventListener("touchstart", onTouchStart, passive);
  window.addEventListener("touchend", onTouchEnd, passive);
  window.addEventListener("touchcancel", onTouchEnd, passive);
  window.addEventListener("wheel", interrupt, passive);
  window.addEventListener("mousedown", interrupt, passive);
  window.addEventListener("keydown", interrupt, passive);
  return () => {
    clearTimeout(timer);
    cancelSnapAnimation();
    window.removeEventListener("scroll", onScroll);
    window.removeEventListener("scrollend", onScrollEnd);
    window.removeEventListener("touchstart", onTouchStart);
    window.removeEventListener("touchend", onTouchEnd);
    window.removeEventListener("touchcancel", onTouchEnd);
    window.removeEventListener("wheel", interrupt);
    window.removeEventListener("mousedown", interrupt);
    window.removeEventListener("keydown", interrupt);
  };
}
