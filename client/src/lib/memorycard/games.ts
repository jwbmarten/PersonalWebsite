// What the dashboard knows about each game beyond the catalog: labels, units and how its values
// read. The catalog (GET /games) is authoritative for names, metrics and maxima; these are
// presentation defaults for the three launch games (design §3).
//
// Erasable TypeScript only (Node runs the tests directly).

import type { GameSlug } from "./types.ts";

export const GAME_SLUGS: readonly GameSlug[] = ["maptap", "geohistory", "tradle"];

export interface GameInfo {
  slug: GameSlug;
  name: string;
  /** How the leaderboard average reads, e.g. "avg score" or "avg guesses". */
  averageLabel: string;
  /** A short note on the scale, for headers and chart axes. */
  scale: string;
  lowerIsBetter: boolean;
}

export const GAMES: Record<GameSlug, GameInfo> = {
  maptap: {
    slug: "maptap",
    name: "MapTap",
    averageLabel: "Avg score",
    scale: "Score out of 1,000 · rounds out of 100",
    lowerIsBetter: false,
  },
  geohistory: {
    slug: "geohistory",
    name: "GeoHistory",
    averageLabel: "Avg score",
    scale: "Score out of 1,000",
    lowerIsBetter: false,
  },
  tradle: {
    slug: "tradle",
    name: "Tradle",
    averageLabel: "Avg guesses",
    scale: "Guesses out of 6 · fewer is better · X counts as 7",
    lowerIsBetter: true,
  },
};

export function isGameSlug(value: unknown): value is GameSlug {
  return typeof value === "string" && (GAME_SLUGS as readonly string[]).includes(value);
}

/** MapTap's published round weights (design §3). */
export const MAPTAP_WEIGHTS = [1, 1, 2, 3, 3] as const;

/** GeoHistory tiers in display order, as the API counts them. */
export const GEO_TIERS = ["perfect", "great", "ballpark", "off", "zero", "unknown"] as const;

export const GEO_TIER_LABELS: Record<string, string> = {
  perfect: "Perfect (📜)",
  great: "Great 90–100",
  ballpark: "Ballpark 50–89",
  off: "Off 1–49",
  zero: "Zero",
  unknown: "Unknown symbol",
};
