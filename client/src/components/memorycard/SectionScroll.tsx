// EXPERIMENT (development server only; see lib/memorycard/sectionScroll.ts): the phones' Overview
// as one screen per section. Native CSS scroll snapping on the page (sectionScroll.css); no scroll
// or touch handlers. Each screen is at least the visible viewport under the sticky navigation,
// its content centred between quiet markers naming the previous and next sections.
import type { JSX, ReactNode } from "react";
import "./sectionScroll.css";
import { scrollToScreen } from "./relaxedSnap";
import { ChevronDown } from "./ui/icons";

/** "top" is the page's first screen (the masthead and Daily winners). */
export type SnapTarget = { title: string; target: string };

function goTo(target: string): void {
  const reduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  const behavior: ScrollBehavior = reduced ? "auto" : "smooth";
  // Relaxed mode: the same eased 400–600 ms scroll as its settling corrections.
  const relaxed = document.documentElement.dataset.mcSnap === "relaxed";
  if (target === "top") {
    if (relaxed) scrollToScreen("top");
    else window.scrollTo({ top: 0, behavior });
    document.getElementById("mc-winners-title")?.focus({ preventScroll: true });
    return;
  }
  const el = document.getElementById(target);
  if (!el) return;
  el.focus({ preventScroll: true });
  if (relaxed) scrollToScreen(el);
  else el.scrollIntoView({ behavior, block: "start" });
}

/** A section boundary marker, in the Daily winners pointer's style (D129). */
function SnapMarker({ to, direction }: { to: SnapTarget; direction: "up" | "down" }): JSX.Element {
  return (
    <button type="button" className={`mc-winners__more mc-snap__marker mc-snap__marker--${direction}`} onClick={() => goTo(to.target)}>
      {direction === "up" && <ChevronDown className="mc-winners__more-icon" />}
      <span>
        <span className="mc-sr-only">Go to </span>
        {to.title}
      </span>
      {direction === "down" && <ChevronDown className="mc-winners__more-icon" />}
    </button>
  );
}

/** One screen: the previous section's marker, the content centred in the spare height, the next
 *  section's marker. Focusable from script only, so a marker can move focus here. */
export function SnapScreen({ id, label, prev, next, children }: {
  id: string;
  label: string;
  prev?: SnapTarget;
  next?: SnapTarget;
  children: ReactNode;
}): JSX.Element {
  return (
    <div className="mc-snap" id={id} tabIndex={-1} role="group" aria-label={label}>
      {prev ? <SnapMarker to={prev} direction="up" /> : <span className="mc-snap__edge" aria-hidden="true" />}
      <div className="mc-snap__content">{children}</div>
      {next ? <SnapMarker to={next} direction="down" /> : <span className="mc-snap__edge" aria-hidden="true" />}
    </div>
  );
}
