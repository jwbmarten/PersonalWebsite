// The boot splash (D90): the logo intro, full screen, once per browser tab. Its timing and the
// rule for whether it plays live here, apart from the component, so they are easy to adjust and
// can be tested without a browser.

/** The sessionStorage mark of a tab that has seen the splash. index.html's boot script reads the
 * same key (a test keeps the two in step). */
export const SPLASH_SESSION_KEY = "mc-splash-seen";

const ANIMATION_MS = 3320;
const HOLD_MS = 250;
const LOAD_TIMEOUT_MS = 1500;

/** Timing in milliseconds. The visible splash is about animationMs + holdMs + fadeMs (3.8 s),
 * plus however long the intro takes to arrive. */
export const SPLASH_TIMING = {
  /** The intro's own length (2026-12-10 artwork: 15 frames of 100 ms, the flicker at 500, 150, 100
   * and 70 ms, then the finished logo for 1,000 ms). It plays once at its own speed; this only
   * says when it has finished. */
  animationMs: ANIMATION_MS,
  /** The finished logo stays on screen this long after the intro ends, before the fade. */
  holdMs: HOLD_MS,
  /** The whole overlay fades out over this. */
  fadeMs: 250,
  /** The intro must have loaded by then, or the splash fades without it. */
  loadTimeoutMs: LOAD_TIMEOUT_MS,
  /** A hard cap from mount: the fade begins by then, whatever happens. Long enough for an intro
   * that arrives just inside loadTimeoutMs to play in full and hold. */
  maxMs: LOAD_TIMEOUT_MS + ANIMATION_MS + HOLD_MS + 100,
} as const;

/** Whether this visit plays the splash: only if this tab hasn't seen it (`seen` is the session
 * mark) and the visitor doesn't prefer reduced motion. Without storage (`seen` undefined) it
 * can't be limited to once, so it doesn't play. */
export function shouldPlaySplash(seen: string | null | undefined, reducedMotion: boolean): boolean {
  return seen === null && !reducedMotion;
}
