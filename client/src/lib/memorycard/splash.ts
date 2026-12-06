// The boot splash (D90): the logo intro, full screen, once per browser tab. Its timing and the
// rule for whether it plays live here, apart from the component, so they are easy to adjust and
// can be tested without a browser.

/** The sessionStorage mark of a tab that has seen the splash. index.html's boot script reads the
 * same key (a test keeps the two in step). */
export const SPLASH_SESSION_KEY = "mc-splash-seen";

/** Timing in milliseconds. The visible splash is about animationMs + holdMs + fadeMs (2.4 s),
 * plus however long the intro takes to arrive. */
export const SPLASH_TIMING = {
  /** The intro's own length (D74: a 600 ms first frame, then 13 frames of 100 ms). It plays once
   * at its own speed; this only says when it has finished. */
  animationMs: 1900,
  /** The finished logo stays on screen this long before the fade. */
  holdMs: 250,
  /** The whole overlay fades out over this. */
  fadeMs: 250,
  /** The intro must have loaded by then, or the splash fades without it. */
  loadTimeoutMs: 1500,
  /** A hard cap from mount: the fade begins by then, whatever happens. */
  maxMs: 4500,
} as const;

/** Whether this visit plays the splash: only if this tab hasn't seen it (`seen` is the session
 * mark) and the visitor doesn't prefer reduced motion. Without storage (`seen` undefined) it
 * can't be limited to once, so it doesn't play. */
export function shouldPlaySplash(seen: string | null | undefined, reducedMotion: boolean): boolean {
  return seen === null && !reducedMotion;
}
