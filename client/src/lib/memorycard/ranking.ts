// The leaderboard ranking method (D125): Win Rate (the default) or Average. The API ranks; this
// only names the method, remembers the visitor's choice and describes what the API applied.
//
// Erasable TypeScript only (Node runs the tests directly).

import type { GameSlug } from "./types.ts";

export type RankingMethod = "win-rate" | "average";

export const RANKING_METHODS: readonly RankingMethod[] = ["win-rate", "average"];

/** For a visitor without a saved choice. */
export const DEFAULT_RANKING: RankingMethod = "win-rate";

/** The localStorage key of the visitor's choice; it outlives the tab, like the choice itself. */
export const RANKING_STORAGE_KEY = "memorycard.ranking";

/** A saved or requested value as a method, or null if it isn't one. */
export function parseRanking(value: string | null | undefined): RankingMethod | null {
  return value === "win-rate" || value === "average" ? value : null;
}

/** The saved choice, or the default without one (or without storage: private modes can throw). */
export function readRanking(storage: Pick<Storage, "getItem"> | undefined): RankingMethod {
  try {
    return parseRanking(storage?.getItem(RANKING_STORAGE_KEY)) ?? DEFAULT_RANKING;
  } catch {
    return DEFAULT_RANKING;
  }
}

/** Saves the choice; without storage it lasts until the page is left. */
export function writeRanking(storage: Pick<Storage, "setItem"> | undefined, method: RankingMethod): void {
  try {
    storage?.setItem(RANKING_STORAGE_KEY, method);
  } catch {
    // Storage disabled or full: the choice still applies on this page.
  }
}

/**
 * The method a leaderboard response was ranked by. An API from before D125 names none and ranked
 * by average, so the table never claims a method its ranks don't follow.
 */
export function appliedRanking(board: { ranking?: RankingMethod }): RankingMethod {
  return board.ranking ?? "average";
}

/** The selector's labels. */
export const RANKING_LABELS: Record<RankingMethod, string> = {
  "win-rate": "Win Rate",
  average: "Average",
};

/** The leaderboard column a method ranks by. */
export function rankingColumn(method: RankingMethod): "winPercent" | "average" {
  return method === "win-rate" ? "winPercent" : "average";
}

/** "win rate" / "average score" / "average guesses", for running text. */
export function rankingMetric(method: RankingMethod, game: GameSlug): string {
  if (method === "win-rate") return "win rate";
  return game === "tradle" ? "average guesses" : "average score";
}

/**
 * The method in a sentence: "Ranked by win rate, then average score." Tradle's average reads
 * "fewest average guesses", its better end.
 */
export function describeRanking(method: RankingMethod, game: GameSlug): string {
  const average = game === "tradle" ? "fewest average guesses" : "average score";
  return method === "win-rate" ? `Ranked by win rate, then ${average}.` : `Ranked by ${average}, then win rate.`;
}

/**
 * The column guide's rank entry (D126; the footer keeps only the qualification rule): the method
 * applied with its tiebreaker, shared ranks, and the other method.
 */
export function explainRanking(method: RankingMethod, game: GameSlug): string {
  const other: RankingMethod = method === "win-rate" ? "average" : "win-rate";
  const otherText = describeRanking(other, game).replace(/^Ranked by /, "").replace(/\.$/, "");
  return `${describeRanking(method, game)} The second figure breaks ties, compared unrounded; players level on both share a rank. Rank by ${RANKING_LABELS[other]} ranks by ${otherText} instead.`;
}
