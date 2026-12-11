// The wide CRT screen (D117): the phones' Daily winners. The owner's screen-only-wide.png, drawn
// as a nine-slice by the stylesheet (memorycard.css, .mc-crt) at one fixed scale, over a dark
// glass, with the HTML inside the opening. The geometry is lib/memorycard/arcade.ts (WIDE_SCREEN).
// The screen holds the content of both phone layouts (D133), and the stylesheet shows one: the
// compact row (D117: the game's chip at the top left, the winners, the result on the right) or
// the stacked screen (D132: the game's name, the winners, the result beside a small trophy and
// the context line, centred). From 640 px (D145, D146) the Daily winners show the stacked
// screen too, larger (DESKTOP_SCREEN_SCALE), in place of the cards, a row of three kept equal in
// height.
//
import { Fragment, useLayoutEffect, useRef, type CSSProperties, type JSX, type ReactNode } from "react";
import { Link } from "react-router-dom";
import { longestWord, type ContextPart } from "../../../lib/memorycard/achievements";
import { DESKTOP_SCREEN_SCALE, WIDE_SCREEN_SCALE, wideScreenLayout } from "../../../lib/memorycard/arcade";
import { useMediaQuery } from "../useMediaQuery";
import { fitCrtScreen } from "./crtFit";
import { routes } from "../../../lib/memorycard/routes";
import { GAMES } from "../../../lib/memorycard/games";
import type { GameSlug, Player } from "../../../lib/memorycard/types";
import { PixelTrophy } from "./PixelTrophy";

const LAYOUT = wideScreenLayout(WIDE_SCREEN_SCALE) as CSSProperties;
const DESKTOP_LAYOUT = wideScreenLayout(DESKTOP_SCREEN_SCALE) as CSSProperties;
/** Where the stylesheet shows the screen at its desktop size, in a row of three (memorycard.css,
 *  .mc-winners). */
const DESKTOP = "(min-width: 640px)";

export function CrtScreen({ className, children }: { className?: string; children: ReactNode }): JSX.Element {
  const screen = useRef<HTMLDivElement>(null);
  const content = useRef<HTMLDivElement>(null);
  const desktop = useMediaQuery(DESKTOP);
  const scale = desktop ? DESKTOP_SCREEN_SCALE : WIDE_SCREEN_SCALE;

  useLayoutEffect(() => {
    const box = screen.current;
    const inner = content.current;
    if (!box || !inner) return;
    const fit = () => fitCrtScreen(box);
    fit();
    const observer = new ResizeObserver(fit);
    observer.observe(inner);
    return () => observer.disconnect();
  }, [scale]);

  return (
    <div ref={screen} className={`mc-crt${className ? ` ${className}` : ""}`} style={desktop ? DESKTOP_LAYOUT : LAYOUT} data-crt-scale={scale} data-crt-equal={desktop ? "" : undefined}>
      <span className="mc-crt__glass" aria-hidden="true" />
      <span className="mc-crt__frame" aria-hidden="true" />
      <div ref={content} className="mc-crt__content">{children}</div>
    </div>
  );
}

/** The game's name at the top of the stacked screen (D132): the pixel face in the game's colour,
 *  between two thin lines in that colour (D146); no chip or icon. */
export function CrtGame({ game }: { game: GameSlug }): JSX.Element {
  return (
    <p className="mc-crt__game">
      {GAMES[game].name}
    </p>
  );
}

/**
 * The winners on the wide screen: the pixel face in phosphor green (centred on the stacked screen), each linked to
 * their profile for that game. As large as the name column allows on one line, or on two at a
 * smaller size, whichever is larger; never larger than the longest word allows, so names wrap
 * between words (and break inside one only as a last resort; never truncated).
 */
export function CrtNames({ game, players }: { game: GameSlug; players: Player[] }): JSX.Element {
  const text = players.map((p) => p.name).join(" & ");
  return (
    <div className="mc-crt__names">
      <p className="mc-crt__names-text" style={{ "--mc-crt-len": [...text].length, "--mc-crt-word": longestWord(text) } as CSSProperties}>
        {players.map((player, i) => (
          <Fragment key={player.slug}>
            {i > 0 && <span className="mc-crt__amp"> &amp; </span>}
            <Link className="mc-crt__name" to={routes.player(player.slug, game)}>{player.name}</Link>
          </Fragment>
        ))}
      </p>
    </div>
  );
}

/** The result in cream, its unit under it: on the compact screen on the right past a thin divider
 *  with the short unit ("pts"); on the stacked screen (D132) under a short divider with the full
 *  unit ("points"), a win putting the small pixel trophy beside it. */
export function CrtResult({ value, unit, unitLong, trophy }: { value: ReactNode; unit?: string; unitLong?: string; trophy?: boolean }): JSX.Element {
  return (
    <div className="mc-crt__result">
      {trophy && <PixelTrophy className="mc-crt__trophy" />}
      <p className="mc-crt__figure">
        <strong className="mc-crt__value">{value}</strong>
        {unit && (
          <span className="mc-crt__unit">
            {unitLong && unitLong !== unit
              ? <><span className="mc-crt__unit-short">{unit}</span><span className="mc-crt__unit-long">{unitLong}</span></>
              : unit}
          </span>
        )}
      </p>
    </div>
  );
}

/** The margin or tie and the player count, on the stacked screen (D132): plain parts joined by middots, `strong` ones
 *  emphasised. */
export function CrtContext({ parts }: { parts: ContextPart[] }): JSX.Element | null {
  if (parts.length === 0) return null;
  return (
    <p className="mc-crt__context">
      {parts.map((part, i) => (
        <Fragment key={i}>
          {i > 0 && <span className="mc-crt__sep" aria-hidden="true"> · </span>}
          {i > 0 && <span className="mc-sr-only">, </span>}
          {part.strong ? <strong className="mc-crt__part">{part.text}</strong> : <span className="mc-crt__part">{part.text}</span>}
        </Fragment>
      ))}
    </p>
  );
}

/** A short note in place of the winners ("Nobody solved it", "No results", "Loading…"). */
export function CrtNote({ children }: { children: ReactNode }): JSX.Element {
  return <p className="mc-crt__note">{children}</p>;
}
