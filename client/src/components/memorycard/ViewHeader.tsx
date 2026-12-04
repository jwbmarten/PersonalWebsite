import type { JSX, ReactNode } from "react";
import logo from "../../assets/memorycard/memorycard-logo.png";

/** The supplied logo (cropped by CSS, never redrawn), the banner and the games line. */
export function LogoBlock({ compact = false }: { compact?: boolean }): JSX.Element {
  return (
    <div className={`flex flex-col items-center gap-3 ${compact ? "max-w-[300px]" : "max-w-[420px]"} mx-auto w-full`}>
      <h1 className="m-0 w-full">
        <span className="mc-logo block w-full">
          <img src={logo} alt="Memorycard" width={1448} height={1086} />
        </span>
      </h1>
      <p className={`mc-banner mc-slant mc-display m-0 w-full whitespace-nowrap ${compact ? "!px-4 text-[0.8rem] sm:text-[0.9rem]" : "text-[0.95rem] sm:text-lg"}`}>
        Daily puzzle scoreboard
      </p>
      <p className="m-0 text-center italic text-ink-muted">
        MapTap <span className="text-[var(--color-wine-600)]">/</span> GeoHistory{" "}
        <span className="text-[var(--color-wine-600)]">/</span> Tradle
      </p>
    </div>
  );
}

/** A view's top: the logo block, then the view's own controls beside it (stacked below xl). */
export function ViewHeader({ title, children }: { title?: string; children?: ReactNode }): JSX.Element {
  return (
    <div className="mb-6 grid items-center gap-6 xl:grid-cols-[minmax(260px,340px)_1fr]">
      <LogoBlock compact />
      <div className="flex min-w-0 flex-col gap-4">
        {title && <h2 className="mc-display m-0 text-3xl sm:text-4xl">{title}</h2>}
        {children}
      </div>
    </div>
  );
}
