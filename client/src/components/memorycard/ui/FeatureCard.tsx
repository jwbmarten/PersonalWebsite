// A featured achievement card (D103): the Overview's Daily winners and a profile's personal
// bests. One game per card: the game named on a slanted chip in its banner colour, the trophy
// and laurel emblem in its colour, then the headline (the winners' names) or a label, the figure
// large with a small unit, and a short context line. Centred in three equal columns from 640 px;
// a compact row (emblem, text, figure) on phones. Layout is in memorycard.css (.mc-feat).
import { Fragment, type JSX, type ReactNode } from "react";
import type { ContextPart, HeadlineSize } from "../../../lib/memorycard/achievements";
import { GAMES } from "../../../lib/memorycard/games";
import type { GameSlug } from "../../../lib/memorycard/types";
import { GameIcon, LaurelTrophyIcon } from "./icons";

interface FeatureCardProps {
  game: GameSlug;
  /** A small uppercase line above the headline ("Highest score"). */
  label?: ReactNode;
  /** The card's lead: the winners' names, or why there is nothing to show. */
  headline?: ReactNode;
  /** A smaller headline for longer text (long names, joint winners); see headlineSize. */
  headlineSize?: HeadlineSize;
  /** The figure, large, with its unit small beside it. */
  value?: ReactNode;
  unit?: ReactNode;
  /** The context line: plain parts joined by middots, `strong` ones emphasised. */
  context?: Array<ContextPart | ReactNode>;
  /** Nothing won or nothing yet: the emblem dims and the headline is quieter. */
  muted?: boolean;
  /** Anything else under the headline (a retry button). */
  children?: ReactNode;
}

function isPart(part: ContextPart | ReactNode): part is ContextPart {
  return typeof part === "object" && part !== null && "text" in part && typeof (part as ContextPart).text === "string";
}

export function FeatureCard({ game, label, headline, headlineSize: size = "l", value, unit, context = [], muted, children }: FeatureCardProps): JSX.Element {
  return (
    <li className={`mc-feat mc-feat--${game}${muted ? " mc-feat--muted" : ""}`}>
      <div className="mc-feat__card mc-bevel">
        <span className="mc-feat__game mc-slant">
          <GameIcon game={game} className="mc-feat__game-icon" />
          {GAMES[game].name}
        </span>
        <LaurelTrophyIcon className="mc-feat__emblem" />
        <div className="mc-feat__main">
          {label && <p className="mc-feat__label">{label}</p>}
          {headline && <p className={`mc-feat__headline${size === "l" ? "" : ` mc-feat__headline--${size}`}`}>{headline}</p>}
          {children}
        </div>
        {value !== undefined && (
          <p className="mc-feat__result">
            <strong className="mc-feat__value">{value}</strong>
            {unit && <span className="mc-feat__unit">{unit}</span>}
          </p>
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
