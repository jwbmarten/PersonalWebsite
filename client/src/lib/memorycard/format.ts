// Formatting for the Memorycard dashboard. Values come from the API already computed and
// rounded (one decimal, half up); these functions only present them.
//
// Erasable TypeScript only (Node runs the tests directly).

import { formatCalendarDate } from "../dates.ts";
import type { EligibilityRule } from "./types.ts";

const INTEGER = new Intl.NumberFormat("en-US", { maximumFractionDigits: 0 });
const ONE_DECIMAL = new Intl.NumberFormat("en-US", { minimumFractionDigits: 1, maximumFractionDigits: 1 });

export const DASH = "–";

export function formatInteger(value: number | null | undefined): string {
  return value === null || value === undefined ? DASH : INTEGER.format(value);
}

export function formatDecimal(value: number | null | undefined): string {
  return value === null || value === undefined ? DASH : ONE_DECIMAL.format(value);
}

export function formatPercent(value: number | null | undefined): string {
  return value === null || value === undefined ? DASH : `${ONE_DECIMAL.format(value)}%`;
}

/** A Tradle result: "3/6", or "X/6" for a failure. */
export function formatAttempts(solved: boolean | undefined, attempts: number | undefined, max: number | undefined): string {
  if (max === undefined) return DASH;
  return solved ? `${attempts}/${max}` : `X/${max}`;
}

/** A board entry, history point or record: the score, or the Tradle attempts. */
export function formatResult(value: {
  score?: number;
  solved?: boolean;
  attempts?: number;
  maxAttempts?: number;
}): string {
  if (value.score !== undefined) return formatInteger(value.score);
  return formatAttempts(value.solved, value.attempts, value.maxAttempts);
}

/** "Wed, Dec 3, 2026": a puzzle date, never shifted by a timezone. */
export function formatLongDate(date: string): string {
  return formatCalendarDate(date, { weekday: "short", month: "short", day: "numeric", year: "numeric" }, "en-US");
}

/** "Dec 3". */
export function formatShortDate(date: string | undefined): string {
  return date ? formatCalendarDate(date, { month: "short", day: "numeric" }, "en-US") : DASH;
}

/** "Dec 3, 2026". */
export function formatMediumDate(date: string | undefined): string {
  return date ? formatCalendarDate(date, { month: "short", day: "numeric", year: "numeric" }, "en-US") : DASH;
}

/** A range for headings: "Nov 4 – Dec 3, 2026", or "All time". */
export function formatRange(from: string | undefined, to: string | undefined): string {
  if (!from || !to) return "All time";
  if (from === to) return formatMediumDate(from);
  return from.slice(0, 4) === to.slice(0, 4)
    ? `${formatShortDate(from)} – ${formatMediumDate(to)}`
    : `${formatMediumDate(from)} – ${formatMediumDate(to)}`;
}

/** "25%" from the rule's fraction (0.25), without trailing zeros. */
export function formatFraction(fraction: number): string {
  const percent = Math.round(fraction * 10_000) / 100;
  return `${percent}%`;
}

/**
 * The leaderboard eligibility rule, as the backend applied it (D39). The values come from the
 * response, never from constants here, so a change of configuration shows up without a release.
 */
export function describeEligibility(rule: EligibilityRule, available: number, minPlayed: number): string {
  const puzzles = (n: number) => `${n} ${n === 1 ? "puzzle" : "puzzles"}`;
  return (
    `Ranked players have played at least ${puzzles(minPlayed)} of the ${available} available: ` +
    `the greater of ${puzzles(rule.minimum)} or ${formatFraction(rule.fraction)} of the puzzles available, ` +
    `capped at the number available.`
  );
}

/** "1 day" / "4 days". */
export function plural(n: number, one: string, many: string = `${one}s`): string {
  return `${formatInteger(n)} ${n === 1 ? one : many}`;
}
