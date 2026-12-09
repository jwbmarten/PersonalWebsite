// A featured achievement card (D103, arcade displays since D104): the Overview's Daily winners
// and a profile's personal bests. One game per card, in two arrangements (memorycard.css,
// .mc-feat):
// - phones: one row, edge to edge: the trophy and laurel emblem in the game's colour, then the
//   game's slanted chip, a label and the context, then the compact game-coloured cabinet from
//   the card's top edge to its bottom edge;
// - from 640 px: three centred columns: the chip, the wide display (the neutral screen for Daily
//   winners, the full cabinet for personal bests), then the label and the context. A titled card
//   (personal bests, D105) names the game and the record on the cabinet's screen instead, so its
//   chip and label show on phones only.
// A trophy card (Daily winners, D106) leads its phone row with the owner's gold pixel-art trophy
// in place of the laurel emblem; from 640 px the trophy is part of the screen's content.
// Daily winners on phones (D117, the owner's mockup) show the wide CRT screen instead of the
// compact cabinet: the chip, the winners and the result all on the screen (ui/CrtScreen.tsx); or,
// where the phone is tall enough (D132, D133), the screen alone, centred, with the game's name in
// pixel type at its top (no chip or emblem), then the winners, the result and the context.
// Both displays are rendered and the stylesheet shows one; their images load lazily, so the
// hidden one isn't fetched. Names that don't fit a display's screen go beside it.
import { Fragment, type CSSProperties, type JSX, type ReactNode } from "react";
import type { ContextPart, HeadlineSize } from "../../../lib/memorycard/achievements";
import type { ArcadeVariant } from "../../../lib/memorycard/arcade";
import { GAMES } from "../../../lib/memorycard/games";
import type { GameSlug } from "../../../lib/memorycard/types";
import { ArcadeCabinet } from "./ArcadeCabinet";
import { CrtGame, CrtScreen } from "./CrtScreen";
import { GameIcon, LaurelTrophyIcon } from "./icons";
import { PixelTrophy } from "./PixelTrophy";

interface FeatureCardProps {
  game: GameSlug;
  /** The display from 640 px: the neutral screen (Daily winners) or the full cabinet (personal bests). */
  wide: "screen" | "full";
  /** What's on a display's screen: the result, the winners, or a short note. */
  screen?: (variant: ArcadeVariant) => ReactNode;
  /** A small uppercase line ("Highest score"). */
  label?: ReactNode;
  /** Names too long for a display's screen, shown beside it; undefined when they fit. */
  headline?: (variant: ArcadeVariant) => ReactNode;
  /** A smaller headline for longer text; see headlineSize. */
  headlineSize?: HeadlineSize;
  /** The headline's longest word (longestWord), which caps its size where the stylesheet uses it. */
  headlineWord?: number;
  /** The context line: plain parts joined by middots, `strong` ones emphasised. */
  context?: Array<ContextPart | ReactNode>;
  /** The wide display's screen names the game and the record (D105): the chip and the label
   *  are for phones only. */
  titled?: boolean;
  /** The pixel-art trophy (Daily winners, D106) instead of the laurel emblem on phones. */
  trophy?: boolean;
  /** The phones' wide CRT screen's content (Daily winners, D117): the winners, the result and the
   *  context, or a note; the game's chip (compact) and name (stacked, D132) are added at its top.
   *  Without it, phones show the compact cabinet. */
  crt?: ReactNode;
  /** Nothing won or nothing yet: the emblem dims. */
  muted?: boolean;
  /** Anything else under the label (an error and a retry button). */
  children?: ReactNode;
}

function isPart(part: ContextPart | ReactNode): part is ContextPart {
  return typeof part === "object" && part !== null && "text" in part && typeof (part as ContextPart).text === "string";
}

export function FeatureCard({ game, wide, screen, label, headline, headlineSize: size = "l", headlineWord, context = [], titled, trophy, crt, muted, children }: FeatureCardProps): JSX.Element {
  const sizeClass = size === "l" ? "" : ` mc-feat__headline--${size}`;
  const headlineStyle = headlineWord ? ({ "--mc-headline-word": headlineWord } as CSSProperties) : undefined;
  const phoneHeadline = crt === undefined ? headline?.("compact") : undefined;
  const chip = (className = "") => (
    <span className={`mc-feat__game mc-slant${className}`}>
      <GameIcon game={game} className="mc-feat__game-icon" />
      {GAMES[game].name}
    </span>
  );
  const wideHeadline = headline?.(wide);
  return (
    <li className={`mc-feat mc-feat--${game} mc-feat--${wide}${crt !== undefined ? " mc-feat--crt" : ""}${titled ? " mc-feat--titled" : ""}${muted ? " mc-feat--muted" : ""}`}>
      <div className="mc-feat__card mc-bevel">
        {trophy ? <PixelTrophy className="mc-feat__emblem" /> : <LaurelTrophyIcon className="mc-feat__emblem" />}
        {chip()}
        {crt !== undefined ? (
          <CrtScreen className="mc-feat__crt">
            {chip(" mc-crt__chip")}
            <CrtGame game={game} />
            {crt}
          </CrtScreen>
        ) : (
          <ArcadeCabinet game={game} variant="compact" loading="lazy" className="mc-feat__display mc-feat__display--phone">
            {screen?.("compact")}
          </ArcadeCabinet>
        )}
        <ArcadeCabinet game={game} variant={wide} loading="lazy" className={`mc-feat__display mc-feat__display--wide mc-feat__display--${wide}`}>
          {screen?.(wide)}
        </ArcadeCabinet>
        {(label || phoneHeadline || wideHeadline || children) && (
          <div className="mc-feat__main">
            {label && <p className={`mc-feat__label${titled ? " mc-feat__phone-only" : ""}`}>{label}</p>}
            {phoneHeadline && <p className={`mc-feat__headline mc-feat__phone-only${sizeClass}`} style={headlineStyle}>{phoneHeadline}</p>}
            {wideHeadline && <p className={`mc-feat__headline mc-feat__wide-only${sizeClass}`} style={headlineStyle}>{wideHeadline}</p>}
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
