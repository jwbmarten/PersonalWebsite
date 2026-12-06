import { useEffect, useState, type JSX, type ReactNode } from "react";
import logo from "../../assets/memorycard/memorycard-logo.png";
import logoIntro from "../../assets/memorycard/memorycard-logo-intro.webp";

// The logo's intro: the supplied animation (lossless animated WebP, 1.9 s with the first frame held 0.5 s, set to play once and
// rest on its final coloured frame) plays each time Memorycard is opened: a load, a refresh, or a
// return from another page of the site. The masthead stays mounted while the dashboard's views,
// dates, filters and theme change, so those never replay it. Reduced motion, a failed download
// and browsers without animated WebP get the static PNG.
//
// The file is fetched once (the HTTP cache applies) and each visit shows it through its own blob:
// URL. A browser shares one decoded animation per image URL, so a single-play image shown again
// at the same URL could appear already finished; a fresh URL starts from the first frame.
let introBlob: Promise<Blob> | null = null;
function loadIntro(): Promise<Blob> {
  introBlob ??= fetch(logoIntro).then((r) => (r.ok ? r.blob() : Promise.reject(new Error(`logo intro ${r.status}`))));
  introBlob.catch(() => {
    introBlob = null; // Try again on the next visit.
  });
  return introBlob;
}

function prefersReducedMotion(): boolean {
  return typeof window !== "undefined" && !!window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;
}

/**
 * The dashboard's masthead, centred above the view tabs: the supplied logo (cropped by CSS, never
 * redrawn; animated on each visit, see above), the banner and the games line.
 */
export function LogoBlock(): JSX.Element {
  // "pending" until the animation is ready (the logo frame keeps its size meanwhile, so nothing
  // shifts), then the blob URL to play, or "static" for the PNG.
  const [intro, setIntro] = useState<string>(() => (prefersReducedMotion() ? "static" : "pending"));
  useEffect(() => {
    if (prefersReducedMotion()) return;
    let cancelled = false;
    let url: string | null = null;
    loadIntro().then(
      (blob) => {
        if (cancelled) return;
        url = URL.createObjectURL(blob);
        setIntro(url);
      },
      () => {
        if (!cancelled) setIntro("static");
      },
    );
    return () => {
      cancelled = true;
      if (url) URL.revokeObjectURL(url);
    };
  }, []);
  const playing = intro !== "pending" && intro !== "static";
  return (
    <div className="mx-auto flex w-full max-w-[250px] flex-col items-center gap-2.5 sm:max-w-[var(--mc-logo-max)]">
      <h1 className="m-0 w-full">
        <span className="mc-logo block w-full">
          <picture>
            {playing && <source type="image/webp" srcSet={intro} />}
            {/* Transparent, not hidden, while the animation loads: the name stays available. */}
            <img src={logo} alt="Memorycard" width={1448} height={1086} decoding="async"
              style={intro === "pending" ? { opacity: 0 } : undefined} />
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
