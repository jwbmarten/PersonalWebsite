// The prominent game bar (Players' "Game breakdown", Analysis): three equal angular tabs with
// each game's icon and full name, the chosen one in its game's colour. Each tab is a link that
// changes only ?game=, so direct links, Back and Forward work and other filters are kept.
import type { JSX } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { GAME_SLUGS, GAMES } from "../../../lib/memorycard/games";
import type { GameSlug } from "../../../lib/memorycard/types";
import { withParams } from "../../../lib/memorycard/urlState";
import { GameIcon } from "./icons";

interface GameNavProps {
  game: GameSlug;
  /** The id of a visible heading that names the bar, or else a label for screen readers. */
  labelledBy?: string;
  label?: string;
}

export function GameNav({ game, labelledBy, label }: GameNavProps): JSX.Element {
  const [params] = useSearchParams();
  return (
    <nav className={`mc-gamenav mc-gamenav--${game}`} aria-labelledby={labelledBy} aria-label={labelledBy ? undefined : label}>
      <ul className="mc-gamenav__list mc-bevel">
        {GAME_SLUGS.map((g) => (
          <li key={g}>
            <Link className={`mc-gamenav__link mc-gamenav__link--${g} mc-slant mc-display`}
              to={{ search: `?${withParams(params, { game: g })}` }} aria-current={g === game ? "true" : undefined}>
              <GameIcon game={g} className="mc-gamenav__icon" aria-hidden="true" />
              <span>{GAMES[g].name}</span>
            </Link>
          </li>
        ))}
      </ul>
    </nav>
  );
}
