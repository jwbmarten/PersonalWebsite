// The game selector options shared by the Leaderboards, Players and Analysis views.
import { GAME_SLUGS, GAMES } from "../../../lib/memorycard/games";
import { GameIcon } from "./icons";

export const gameTabs = GAME_SLUGS.map((g) => ({
  value: g,
  label: (
    <span className="inline-flex items-center gap-1">
      <GameIcon game={g} className="h-3.5 w-3.5" />
      {GAMES[g].name}
    </span>
  ),
}));
