// A featured achievement card (D103): the Overview's Daily winners and a profile's personal
// bests. One game per card: the game named on a slanted chip in its banner colour, the compact
// arcade cabinet with the result (and the winners, when they fit) on its screen (D104), then a
// label or the names that didn't fit, and a short context line. Centred in three equal columns
// from 640 px, every cabinet directly under its chip so they line up across the row; a compact
// row on phones (the trophy and laurel emblem, the text, the cabinet). Layout is in
// memorycard.css (.mc-feat).
import { Fragment, type JSX, type ReactNode } from "react";
import type { ContextPart, HeadlineSize } from "../../../lib/memorycard/achievements";
import { GAMES } from "../../../lib/memorycard/games";
import type { GameSlug } from "../../../lib/memorycard/types";
import { ArcadeCabinet } from "./ArcadeCabinet";
import { GameIcon, LaurelTrophyIcon } from "./icons";

interface FeatureCardProps {
  game: GameSlug;
  /** What's on the cabinet's screen: the result, the winners, or a short note. */
  screen?: ReactNode;
  /** A small uppercase line under the cabinet ("Highest score"). */
  label?: ReactNode;
  /** Names too long for the screen, under the cabinet. */
  headline?: ReactNode;
  /** A smaller headline for longer text; see headlineSize. */
  headlineSize?: HeadlineSize;
  /** The context line: plain parts joined by middots, `strong` ones emphasised. */
  context?: Array<ContextPart | ReactNode>;
  /** Nothing won or nothing yet: the emblem dims. */
  muted?: boolean;
  /** Anything else under the label (an error and a retry button). */
  children?: ReactNode;
}

function isPart(part: ContextPart | ReactNode): part is ContextPart {
  return typeof part === "object" && part !== null && "text" in part && typeof (part as ContextPart).text === "string";
}

export function FeatureCard({ game, screen, label, headline, headlineSize: size = "l", context = [], muted, children }: FeatureCardProps): JSX.Element {
  return (
    <li className={`mc-feat mc-feat--${game}${muted ? " mc-feat--muted" : ""}`}>
      <div className="mc-feat__card mc-bevel">
        <span className="mc-feat__game mc-slant">
          <GameIcon game={game} className="mc-feat__game-icon" />
          {GAMES[game].name}
        </span>
        <LaurelTrophyIcon className="mc-feat__emblem" />
        <ArcadeCabinet game={game} variant="compact" className="mc-feat__cabinet">{screen}</ArcadeCabinet>
        {(label || headline || children) && (
          <div className="mc-feat__main">
            {label && <p className="mc-feat__label">{label}</p>}
            {headline && <p className={`mc-feat__headline${size === "l" ? "" : ` mc-feat__headline--${size}`}`}>{headline}</p>}
            {children}
          </div>
        )}
        {context.length > 0 && (
          <p className="mc-feat__context">
            {context.map((part, i) => (
              <Fragment key={i}>
                {i > 0 && <span className="mc-feat__sep" aria-hidden="true"> · </span>}
                {i > 0 && <span className="mc-sr-only">, </span>}
                {isPart(part) ? (part.strong ? <strong className="mc-feat__part">{part.text}</strong> : <span className="mc-feat__part">{part.text}</span>) : part}
              </Fragment>
            ))}
          </p>
        )}
      </div>
    </li>
  );
}
