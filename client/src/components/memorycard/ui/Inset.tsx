// An inset module inside a Daily results card (D107): a slightly lighter surface with a thin
// outline and chamfered corners (memorycard.css, .mc-inset), for the group statistics and the
// Tradle guesses chart. Used for these two areas only, so the cards don't fill with outlines.
import type { JSX, ReactNode } from "react";

export function Inset({ className, children }: { className?: string; children: ReactNode }): JSX.Element {
  return <div className={`mc-inset${className ? ` ${className}` : ""}`}>{children}</div>;
}
