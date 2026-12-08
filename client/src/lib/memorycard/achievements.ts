// The featured achievement cards' words (D103): the Overview's Daily winners and a profile's
// personal bests. Only facts the API already returns are restated; nothing is recalculated.
//
// Erasable TypeScript only (Node runs the tests directly).

import { formatInteger, formatOrdinal, plural } from "./format.ts";
import type { WinnerSummary } from "./transform.ts";
import type { Board, LeaderboardEntry, RecordResult, Records } from "./types.ts";

/** One part of a card's context line; `strong` parts carry the outcome (a margin or a tie). */
export interface ContextPart {
  text: string;
  strong?: boolean;
}

/**
 * A Daily winners card's context: the winning margin as the API gives it ("Won by 74 points",
 * Tradle in guesses) or a tie, then how many played. A solo puzzle says "Only player"; a day
 * without a winner gives the player count (the reason is the card's headline).
 */
export function winnerContext(board: Board | undefined, summary: WinnerSummary): ContextPart[] {
  if (!board || summary.kind === "no-results") return [];
  if (summary.kind === "solo") return [{ text: "Only player", strong: true }];
  const players = { text: plural(board.participants, "player") };
  if (summary.kind === "no-winner") return [players];
  const tradle = board.game === "tradle";
  if (summary.players.length > 1 || board.winningMargin === 0) return [{ text: "Tied", strong: true }, players];
  if (board.winningMargin === undefined) return [players];
  const unit = tradle ? plural(board.winningMargin, "guess", "guesses") : plural(board.winningMargin, "point");
  return [{ text: `Won by ${unit}`, strong: true }, players];
}

/** A featured card's headline size: "l" (the default) down to "xs". */
export type HeadlineSize = "l" | "m" | "s" | "xs";

/**
 * The headline's size step for its text (the winners' names joined by " & "), so long names and
 * joint winners step down instead of towering over the other cards or breaking mid-name.
 */
export function headlineSize(text: string): HeadlineSize {
  const n = [...text].length;
  return n <= 14 ? "l" : n <= 24 ? "m" : n <= 42 ? "s" : "xs";
}

/** The longest run of the text that can't wrap (a word, in characters): the stylesheet caps a
 *  name's size by it, so names wrap between words rather than inside one (D109). */
export function longestWord(text: string): number {
  return Math.max(1, ...text.split(/\s+/).map((word) => [...word].length));
}

/** A player's best result in one game, all time, and how often they reached it. */
export interface PersonalBest {
  /** The best result; among equal results, the most recent (the API's record order). */
  result: RecordResult;
  /** How many results reached that value (the all-time leaderboard's `best.count`), when known. */
  times?: number;
}

/**
 * The best result from a player's all-time records (highest score, or fewest guesses of a solve;
 * failures never count), with the all-time leaderboard's count of results equal to it. The count
 * is used only when both responses agree on the value, so a figure is never mixed from two
 * different answers.
 */
export function personalBest(records: Records, entry: LeaderboardEntry | undefined): PersonalBest | undefined {
  const result = records.topResults[0];
  if (!result) return undefined;
  const value = result.score ?? (result.solved ? result.attempts : undefined);
  const times = entry?.best && value !== undefined && entry.best.value === value ? entry.best.count : undefined;
  return { result, times };
}

/** "2nd of 4", or "Won" for a win: where the best result placed on its day. */
export function bestPlacing(result: RecordResult): string {
  if (result.winner) return "Won";
  return `${formatOrdinal(result.rank)} of ${formatInteger(result.participants)}`;
}

/**
 * A result's unit, under the figure (D104): points (short "pts" on the small cards), or Tradle
 * guesses; a Tradle result that wasn't solved ("X/6") says so instead.
 */
export function resultUnit(result: { score?: number; solved?: boolean }, short = false): string {
  if (result.score !== undefined) return short ? "pts" : "points";
  return result.solved === false ? "not solved" : "guesses";
}
