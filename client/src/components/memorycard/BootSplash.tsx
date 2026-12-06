import { useCallback, useEffect, useLayoutEffect, useRef, useState, type CSSProperties, type JSX } from "react";
import logoIntro from "../../assets/memorycard/memorycard-logo-intro.webp";
import { shouldPlaySplash, SPLASH_SESSION_KEY, SPLASH_TIMING } from "../../lib/memorycard/splash";

// The boot splash (D90): on the first Memorycard page of a browser tab, the logo intro plays once,
// centred on a full-screen overlay in the night page colour (whatever the dashboard's theme), holds
// briefly on the finished logo, then the whole overlay fades out. The dashboard loads underneath
// meanwhile; the masthead shows the static logo. A click, a tap or Escape ends it early. It is
// skipped for reduced motion, a tab that has already seen it (a refresh, a return from another page)
// and disabled storage; a failed intro reveals the dashboard at once, and SPLASH_TIMING bounds the
// rest, so it can never keep anyone from the page.
//
// While it plays, <html> carries data-mc-splash (index.html sets it before the dashboard loads):
// index.css then paints the page behind in the night colour and stops it scrolling, keeping the
// scrollbar's gutter so the dashboard underneath doesn't reflow when the splash ends.

type Phase = "playing" | "leaving" | "off";

const ROOT_ATTRIBUTE = "mcSplash"; // data-mc-splash

function initialPhase(): Phase {
  let seen: string | null | undefined;
  try {
    seen = sessionStorage.getItem(SPLASH_SESSION_KEY);
  } catch {
    seen = undefined; // Storage disabled: no splash.
  }
  const reducedMotion = !!window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;
  return shouldPlaySplash(seen, reducedMotion) ? "playing" : "off";
}

export function BootSplash(): JSX.Element | null {
  const [phase, setPhase] = useState<Phase>(initialPhase);
  const [loaded, setLoaded] = useState(false);
  const leave = useCallback(() => setPhase((p) => (p === "playing" ? "leaving" : p)), []);
  const playing = phase === "playing";
  const overlay = useRef<HTMLDivElement>(null);

  // Marked as seen once it starts, so a refresh during playback doesn't replay it.
  useEffect(() => {
    if (!playing) return;
    try {
      sessionStorage.setItem(SPLASH_SESSION_KEY, "1");
    } catch {
      // Storage full: a refresh may play it again, nothing worse.
    }
  }, [playing]);

  // The page behind: night and still while playing; the dashboard's own theme once it fades.
  // Before the first paint, so arriving from another page of the site never shows a frame without
  // it. The overlay then reaches over the kept scrollbar gutter, so the logo is centred.
  useLayoutEffect(() => {
    const root = document.documentElement;
    if (playing) {
      root.dataset[ROOT_ATTRIBUTE] = "";
      const el = overlay.current;
      if (el) {
        el.style.removeProperty("--mc-splash-gutter");
        const gutter = window.innerWidth - el.getBoundingClientRect().width;
        if (gutter > 0) el.style.setProperty("--mc-splash-gutter", `${gutter}px`);
      }
    } else delete root.dataset[ROOT_ATTRIBUTE];
    return () => {
      delete root.dataset[ROOT_ATTRIBUTE];
    };
  }, [playing]);

  // Until the intro arrives, wait at most loadTimeoutMs; once it has, let it play and hold.
  useEffect(() => {
    if (!playing) return;
    const timer = setTimeout(leave, loaded ? SPLASH_TIMING.animationMs + SPLASH_TIMING.holdMs : SPLASH_TIMING.loadTimeoutMs);
    return () => clearTimeout(timer);
  }, [playing, loaded, leave]);

  // The hard cap and Escape.
  useEffect(() => {
    if (!playing) return;
    const cap = setTimeout(leave, SPLASH_TIMING.maxMs);
    const onKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") leave();
    };
    window.addEventListener("keydown", onKey);
    return () => {
      clearTimeout(cap);
      window.removeEventListener("keydown", onKey);
    };
  }, [playing, leave]);

  useEffect(() => {
    if (phase !== "leaving") return;
    const timer = setTimeout(() => setPhase("off"), SPLASH_TIMING.fadeMs);
    return () => clearTimeout(timer);
  }, [phase]);

  if (phase === "off") return null;
  return (
    // Decorative: the masthead's logo carries the name, so assistive technology skips this.
    <div
      ref={overlay}
      className={`mc-splash${playing ? "" : " mc-splash--leaving"}`}
      data-theme="night"
      aria-hidden="true"
      onClick={leave}
      style={{ "--mc-splash-fade": `${SPLASH_TIMING.fadeMs}ms` } as CSSProperties}
    >
      <span className="mc-logo mc-splash__logo">
        <img
          src={logoIntro}
          alt=""
          width={1448}
          height={1086}
          draggable={false}
          onLoad={() => setLoaded(true)}
          onError={() => setPhase("off")}
        />
      </span>
    </div>
  );
}
