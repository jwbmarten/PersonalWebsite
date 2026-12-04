// Dashboard routes (the page's own URLs, not API paths).
//
// Erasable TypeScript only (Node runs the tests directly).

import type { RangeKind } from "./ranges.ts";
import type { GameSlug } from "./types.ts";

export const routes = {
  overview: (date?: string) => (date ? `/memorycard?date=${date}` : "/memorycard"),
  /** All three leaderboards; `game` scrolls to that game's table. */
  leaderboards: (game?: GameSlug, range?: RangeKind) => {
    const params = new URLSearchParams();
    if (range) params.set("range", range);
    if (game) params.set("game", game);
    const query = params.toString();
    return `/memorycard/leaderboards${query ? `?${query}` : ""}`;
  },
  player: (slug: string, game?: GameSlug) =>
    `/memorycard/players/${encodeURIComponent(slug)}${game ? `?game=${game}` : ""}`,
  analysis: (game?: GameSlug) => `/memorycard/analysis${game ? `?game=${game}` : ""}`,
};
