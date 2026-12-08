// The public games API paths the dashboard requests, without the "/api" prefix that Caddy (and
// Vite's proxy) strips. They are the keys of the preview fixtures, recorded by
// MemorycardPreviewFixturesTest from exactly these paths: keep the query parameter order.
//
// Erasable TypeScript only (Node runs the tests directly).

import { rangeQuery, type DateRange } from "./ranges.ts";
import type { RankingMethod } from "./ranking.ts";
import type { GameSlug } from "./types.ts";

function withPlayer(query: string, player: string | undefined): string {
  if (!player) return query;
  return `${query}${query ? "&" : "?"}player=${encodeURIComponent(player)}`;
}

export const paths = {
  catalog: () => "/games",
  players: () => "/games/players",
  medals: () => "/games/medals",
  daily: (date: string) => `/games/daily?date=${date}`,
  board: (game: GameSlug, key: string) => `/games/${game}/puzzles/${encodeURIComponent(key)}`,
  puzzles: (game: GameSlug, range: DateRange) => `/games/${game}/puzzles${rangeQuery(range)}`,
  /** Always names the ranking (D125): an API without the parameter ranks by average. */
  leaderboard: (game: GameSlug, range: DateRange, ranking: RankingMethod) => {
    const query = rangeQuery(range);
    return `/games/${game}/leaderboard${query}${query ? "&" : "?"}ranking=${ranking}`;
  },
  rounds: (game: GameSlug, range: DateRange, player?: string) =>
    `/games/${game}/rounds${withPlayer(rangeQuery(range), player)}`,
  records: (game: GameSlug, range: DateRange, player?: string) =>
    `/games/${game}/records${withPlayer(rangeQuery(range), player)}`,
  history: (game: GameSlug, player: string, range: DateRange) =>
    `/games/${game}/players/${encodeURIComponent(player)}/history${rangeQuery(range)}`,
};
