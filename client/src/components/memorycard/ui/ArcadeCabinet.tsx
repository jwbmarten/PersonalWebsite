// The arcade display (D104): the supplied pixel-art artwork with live HTML on its screen. Three
// layers in one box with the variant's aspect ratio: a dark CRT glass behind the transparent
// screen opening, the artwork (its own faint scanlines included), and the screen content on
// top, so text stays crisp and links stay clickable. Variants (lib/memorycard/arcade.ts): full,
// the whole tall game-coloured cabinet, base included; compact, the cabinet down to its control
// panel; screen, the neutral screen on its own. Sizes and type are in memorycard.css (.mc-arcade).
import { Fragment, type CSSProperties, type JSX, type ReactNode } from "react";
import { Link } from "react-router-dom";
import geohistoryArt from "../../../assets/memorycard/arcade/cabinet-geohistory.png";
import maptapArt from "../../../assets/memorycard/arcade/cabinet-maptap.png";
import tradleArt from "../../../assets/memorycard/arcade/cabinet-tradle.png";
import geohistoryTallArt from "../../../assets/memorycard/arcade/cabinet-geohistory-tall.png";
import maptapTallArt from "../../../assets/memorycard/arcade/cabinet-maptap-tall.png";
import tradleTallArt from "../../../assets/memorycard/arcade/cabinet-tradle-tall.png";
import screenArt from "../../../assets/memorycard/arcade/screen.png";
import { ARCADE_ART, ARCADE_VARIANTS, arcadeLayout, type ArcadeArtKind, type ArcadeVariant } from "../../../lib/memorycard/arcade";
import { longestWord, type HeadlineSize } from "../../../lib/memorycard/achievements";
import { routes } from "../../../lib/memorycard/routes";
import type { GameSlug, Player } from "../../../lib/memorycard/types";
import { PixelTrophy } from "./PixelTrophy";

const CABINETS: Record<GameSlug, string> = { maptap: maptapArt, geohistory: geohistoryArt, tradle: tradleArt };
const TALL_CABINETS: Record<GameSlug, string> = { maptap: maptapTallArt, geohistory: geohistoryTallArt, tradle: tradleTallArt };
const artFor = (kind: ArcadeArtKind, game: GameSlug): string =>
  kind === "screen" ? screenArt : kind === "cabinetTall" ? TALL_CABINETS[game] : CABINETS[game];

export function ArcadeCabinet({ game, variant = "full", className, loading, children }: {
  game: GameSlug;
  variant?: ArcadeVariant;
  className?: string;
  /** "lazy" where the display may be hidden at some widths, so a hidden one isn't fetched. */
  loading?: "lazy" | "eager";
  /** The screen's content: the helpers below, or any short HTML. */
  children?: ReactNode;
}): JSX.Element {
  const kind = ARCADE_VARIANTS[variant].art;
  const art = ARCADE_ART[kind];
  return (
    <div className={`mc-arcade mc-arcade--${variant} mc-arcade--${game}${className ? ` ${className}` : ""}`}
      style={arcadeLayout(variant) as CSSProperties}>
      <span className="mc-arcade__glass" aria-hidden="true" />
      <img className="mc-arcade__art" src={artFor(kind, game)} alt="" width={art.width}
        height={art.height} loading={loading} decoding="async" draggable={false} />
      <div className="mc-arcade__screen">{children}</div>
    </div>
  );
}

/** The game's name heading a high-score screen (personal bests from 640 px, D105), in the pixel
 *  face and the game's colour; the label, the figure and its unit follow. */
export function ArcadeTitle({ children }: { children: ReactNode }): JSX.Element {
  return <p className="mc-arcade__title">{children}</p>;
}

/** A small line on the screen ("Daily winner", "Joint winners"), in the game's colour. */
export function ArcadeLabel({ children }: { children: ReactNode }): JSX.Element {
  return <p className="mc-arcade__label">{children}</p>;
}

/** The winners' names on the screen, linked to their profiles for that game. */
export function ArcadeNames({ game, players, size = "l" }: { game: GameSlug; players: Player[]; size?: HeadlineSize }): JSX.Element {
  const text = players.map((p) => p.name).join(" & ");
  return (
    <p className={`mc-arcade__names mc-arcade__names--${size}`}
      style={{ "--mc-names-len": [...text].length, "--mc-names-word": longestWord(text) } as CSSProperties}>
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

/** The lower half of a Daily winners screen (D106, the owner's mockup): the gold trophy on the
 *  left and the result (ArcadeResult) on the right, under the names and their divider. Only for
 *  a win: solo, unsolved and empty results don't get a trophy. */
export function ArcadePodium({ children }: { children: ReactNode }): JSX.Element {
  return (
    <div className="mc-arcade__podium">
      <PixelTrophy className="mc-arcade__trophy" />
      {children}
    </div>
  );
}

/** A quiet message instead of a result ("Nobody solved it", "No results yet", "Loading…"). */
export function ArcadeNote({ children }: { children: ReactNode }): JSX.Element {
  return <p className="mc-arcade__note">{children}</p>;
}
