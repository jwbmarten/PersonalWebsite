// The arcade cabinet (D104): the supplied pixel-art cabinet in the game's colour with live HTML
// on its screen. Three layers in one box with the crop's aspect ratio: a dark CRT glass behind
// the transparent screen opening, the artwork (its own faint scanlines included), and the screen
// content on top, so text stays crisp and links stay clickable. Full: the whole cabinet (the
// Overview's Daily results). Compact: the screen in its frame (Daily winners, personal bests),
// with a mirrored copy of the art over the joystick's ball (ARCADE_MIRROR_PATCH).
// The geometry is in lib/memorycard/arcade.ts and the sizes and type in memorycard.css
// (.mc-arcade).
import { Fragment, type CSSProperties, type JSX, type ReactNode } from "react";
import { Link } from "react-router-dom";
import geohistoryArt from "../../../assets/memorycard/arcade/cabinet-geohistory.png";
import maptapArt from "../../../assets/memorycard/arcade/cabinet-maptap.png";
import tradleArt from "../../../assets/memorycard/arcade/cabinet-tradle.png";
import { ARCADE_ART, ARCADE_MIRROR_PATCH, arcadeLayout, type ArcadeVariant } from "../../../lib/memorycard/arcade";
import type { HeadlineSize } from "../../../lib/memorycard/achievements";
import { routes } from "../../../lib/memorycard/routes";
import type { GameSlug, Player } from "../../../lib/memorycard/types";

const ART: Record<GameSlug, string> = { maptap: maptapArt, geohistory: geohistoryArt, tradle: tradleArt };

export function ArcadeCabinet({ game, variant = "full", className, children }: {
  game: GameSlug;
  variant?: ArcadeVariant;
  className?: string;
  /** The screen's content: the helpers below, or any short HTML. */
  children?: ReactNode;
}): JSX.Element {
  return (
    <div className={`mc-arcade mc-arcade--${variant} mc-arcade--${game}${className ? ` ${className}` : ""}`}
      style={arcadeLayout(variant) as CSSProperties}>
      <span className="mc-arcade__glass" aria-hidden="true" />
      <img className="mc-arcade__art" src={ART[game]} alt="" width={ARCADE_ART.width} height={ARCADE_ART.height}
        decoding="async" draggable={false} />
      {ARCADE_MIRROR_PATCH[variant] && (
        <img className="mc-arcade__art mc-arcade__patch" src={ART[game]} alt="" width={ARCADE_ART.width}
          height={ARCADE_ART.height} decoding="async" draggable={false} />
      )}
      <div className="mc-arcade__screen">{children}</div>
    </div>
  );
}

/** A small line on the screen ("Daily winner", "Joint winners"), in the game's colour. */
export function ArcadeLabel({ children }: { children: ReactNode }): JSX.Element {
  return <p className="mc-arcade__label">{children}</p>;
}

/** The winners' names on the screen, linked to their profiles for that game. */
export function ArcadeNames({ game, players, size = "l" }: { game: GameSlug; players: Player[]; size?: HeadlineSize }): JSX.Element {
  return (
    <p className={`mc-arcade__names mc-arcade__names--${size}`}>
      {players.map((player, i) => (
        <Fragment key={player.slug}>
          {i > 0 && <span className="mc-arcade__amp"> &amp; </span>}
          <Link className="mc-arcade__name" to={routes.player(player.slug, game)}>{player.name}</Link>
        </Fragment>
      ))}
    </p>
  );
}

/** The result in the pixel face, large, over its unit. */
export function ArcadeResult({ value, unit }: { value: ReactNode; unit?: ReactNode }): JSX.Element {
  return (
    <p className="mc-arcade__result">
      <strong className="mc-arcade__value">{value}</strong>
      {unit && <span className="mc-arcade__unit">{unit}</span>}
    </p>
  );
}

/** A quiet message instead of a result ("Nobody solved it", "No results yet", "Loading…"). */
export function ArcadeNote({ children }: { children: ReactNode }): JSX.Element {
  return <p className="mc-arcade__note">{children}</p>;
}
