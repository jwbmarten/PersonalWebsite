import type { JSX, ReactNode } from "react";
import logo from "../../assets/memorycard/memorycard-logo.png";

/**
 * The dashboard's masthead, centred above the view tabs: the supplied logo (cropped by CSS, never
 * redrawn; always static, the intro plays in the boot splash since D90), the tagline and the
 * games line. On phones (D128) the logo is smaller (200 px at a 390 px viewport, in proportion on
 * narrower ones), so the Daily winners lead the first screen; since D133 phones leave out the
 * games line.
 */
export function LogoBlock(): JSX.Element {
  return (
    <div className="mx-auto flex w-full max-w-[min(200px,51.3vw)] flex-col items-center gap-1.5 sm:max-w-[var(--mc-logo-max)] sm:gap-2.5">
      <h1 className="m-0 w-full">
        <span className="mc-logo block w-full">
          <img src={logo} alt="Memorycard" width={1448} height={1086} decoding="async" />
        </span>
      </h1>
      <p className="mc-tagline m-0 whitespace-nowrap">
        Daily puzzle scoreboard
      </p>
      <p className="mc-display m-0 hidden text-center text-sm font-bold sm:block normal-case tracking-normal text-ink-muted">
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
