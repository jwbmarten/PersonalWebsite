import { useEffect, useState, type JSX, type ReactNode } from "react";
import logo from "../../assets/memorycard/memorycard-logo.png";
import logoIntro from "../../assets/memorycard/memorycard-logo-intro.webp";

// The logo's intro: the supplied animation (lossless animated WebP, 1.2 s, set to play once and
// rest on its final coloured frame) on the first Memorycard visit in a tab; the static PNG after
// that, for reduced motion, and wherever animated WebP isn't supported.
const INTRO_KEY = "memorycard.logoIntro";

/** Whether this tab still has the intro to play (read only: the mark is set after mounting). */
function introPending(): boolean {
  try {
    if (window.matchMedia?.("(prefers-reduced-motion: reduce)").matches) return false;
    return sessionStorage.getItem(INTRO_KEY) === null;
  } catch {
    return false; // Storage disabled: no way to play it only once, so stay static.
  }
}

/**
 * The dashboard's masthead, centred above the view tabs: the supplied logo (cropped by CSS, never
 * redrawn; animated once per tab, see above), the banner and the games line.
 */
export function LogoBlock(): JSX.Element {
  // Decided once per mount; the masthead stays mounted across views, filters and themes.
  const [intro] = useState(introPending);
  useEffect(() => {
    if (!intro) return;
    try {
      sessionStorage.setItem(INTRO_KEY, "played");
    } catch {
      // Unreachable in practice (introPending needed storage); nothing to do.
    }
  }, [intro]);
  return (
    <div className="mx-auto flex w-full max-w-[250px] flex-col items-center gap-2.5 sm:max-w-[330px]">
      <h1 className="m-0 w-full">
        <span className="mc-logo block w-full">
          <picture>
            {intro && <source type="image/webp" srcSet={logoIntro} />}
            <img src={logo} alt="Memorycard" width={1448} height={1086} decoding="async" />
          </picture>
        </span>
      </h1>
      <p className="mc-banner mc-slant mc-display m-0 w-full whitespace-nowrap !px-4 text-[0.85rem] sm:text-base">
        Daily puzzle scoreboard
      </p>
      <p className="mc-display m-0 text-center text-sm font-bold normal-case tracking-normal text-ink-muted">
        MapTap <span className="text-[var(--mc-loss)]">/</span> GeoHistory{" "}
        <span className="text-[var(--mc-loss)]">/</span> Tradle
      </p>
    </div>
  );
}

/** A view's top: its title, then the view's own controls. (The logo is in the masthead.) */
export function ViewHeader({ title, children }: { title?: string; children?: ReactNode }): JSX.Element {
  return (
    <div className="mb-2 flex min-w-0 flex-col gap-4">
      {title && <h2 className="mc-display m-0 text-3xl sm:text-4xl">{title}</h2>}
      {children}
    </div>
  );
}
