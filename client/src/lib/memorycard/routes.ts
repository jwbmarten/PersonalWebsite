// Dashboard routes (the page's own URLs, not API paths).
//
// Erasable TypeScript only (Node runs the tests directly).

import type { RangeKind } from "./ranges.ts";
import type { GameSlug } from "./types.ts";

export const routes = {
  overview: (date?: string) => (date ? `/memorycard?date=${date}` : "/memorycard"),
  leaderboards: (game?: GameSlug, range?: RangeKind) => {
    const params = new URLSearchParams();
    if (game) params.set("game", game);
    if (range) params.set("range", range);
    const query = params.toString();
    return `/memorycard/leaderboards${query ? `?${query}` : ""}`;
  },
  player: (slug: string, game?: GameSlug) =>
    `/memorycard/players/${encodeURIComponent(slug)}${game ? `?game=${game}` : ""}`,
  analysis: (game?: GameSlug) => `/memorycard/analysis${game ? `?game=${game}` : ""}`,
};
