// The wide CRT screen (D117): the phones' Daily winners. The owner's screen-only-wide.png, drawn
// as a nine-slice by the stylesheet (memorycard.css, .mc-crt) at one fixed scale, over a dark
// glass, with the HTML (the game's chip, the winners and the result) inside the opening. The
// geometry is lib/memorycard/arcade.ts (WIDE_SCREEN).
//
// The screen is as tall as its content needs, in whole scanline periods: the artwork's repeated
// band is one period, so its scanlines always meet the bottom slice's without a seam. The content
// is measured, not constrained, so long names and ties wrap and the screen grows with them.
import { Fragment, useLayoutEffect, useRef, type CSSProperties, type JSX, type ReactNode } from "react";
import { Link } from "react-router-dom";
import { longestWord } from "../../../lib/memorycard/achievements";
import { WIDE_SCREEN_SCALE, wideScreenLayout, wideScreenRows } from "../../../lib/memorycard/arcade";
import { routes } from "../../../lib/memorycard/routes";
import type { GameSlug, Player } from "../../../lib/memorycard/types";

const LAYOUT = wideScreenLayout(WIDE_SCREEN_SCALE) as CSSProperties;

export function CrtScreen({ className, children }: { className?: string; children: ReactNode }): JSX.Element {
  const screen = useRef<HTMLDivElement>(null);
  const content = useRef<HTMLDivElement>(null);

  useLayoutEffect(() => {
    const box = screen.current;
    const inner = content.current;
    if (!box || !inner) return;
    const fit = () => {
      const style = getComputedStyle(box);
      const needed = inner.getBoundingClientRect().height + parseFloat(style.paddingTop) + parseFloat(style.paddingBottom);
      box.style.setProperty("--mc-crt-rows", String(wideScreenRows(needed)));
    };
    fit();
    const observer = new ResizeObserver(fit);
    observer.observe(inner);
    return () => observer.disconnect();
  }, []);

  return (
    <div ref={screen} className={`mc-crt${className ? ` ${className}` : ""}`} style={LAYOUT}>
      <span className="mc-crt__glass" aria-hidden="true" />
      <span className="mc-crt__frame" aria-hidden="true" />
      <div ref={content} className="mc-crt__content">{children}</div>
    </div>
  );
}

/**
 * The winners on the wide screen: the pixel face in phosphor green, left-aligned, each linked to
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

/** The result on the right, in cream, its unit under it, past a thin divider. */
export function CrtResult({ value, unit }: { value: ReactNode; unit?: ReactNode }): JSX.Element {
  return (
    <p className="mc-crt__result">
      <strong className="mc-crt__value">{value}</strong>
      {unit && <span className="mc-crt__unit">{unit}</span>}
    </p>
  );
}

/** A short note in place of the winners ("Nobody solved it", "No results", "Loading…"). */
export function CrtNote({ children }: { children: ReactNode }): JSX.Element {
  return <p className="mc-crt__note">{children}</p>;
}
