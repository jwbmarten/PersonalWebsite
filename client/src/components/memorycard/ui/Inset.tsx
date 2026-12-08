// A raised module inside a Daily results card (D107; flat since D114): the raised slate with small
// radii (memorycard.css, .mc-inset), for the group statistics and the Tradle guesses chart (which
// also has a quiet outline). Used for these two areas only.
import type { JSX, ReactNode } from "react";

export function Inset({ className, children }: { className?: string; children: ReactNode }): JSX.Element {
  return <div className={`mc-inset${className ? ` ${className}` : ""}`}>{children}</div>;
}
