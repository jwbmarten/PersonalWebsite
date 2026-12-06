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

/** "1st", "2nd", "3rd", "4th", "11th", "22nd": a place in words for record context. */
export function formatOrdinal(n: number): string {
  const tens = n % 100;
  const suffix = tens >= 11 && tens <= 13 ? "th" : ({ 1: "st", 2: "nd", 3: "rd" } as Record<number, string>)[n % 10] ?? "th";
  return `${formatInteger(n)}${suffix}`;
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

/** "35%" from the rule's fraction (0.35), without trailing zeros. */
export function formatFraction(fraction: number): string {
  const percent = Math.round(fraction * 10_000) / 100;
  return `${percent}%`;
}

/**
 * The leaderboard eligibility rule, as the backend applied it (D84): "Minimum 35% participation
 * required to qualify." The share comes from the response, never from a constant here, so a
 * change of configuration shows up without a release.
 */
export function describeEligibility(rule: EligibilityRule): string {
  return `Minimum ${formatFraction(rule.fraction)} participation required to qualify.`;
}

/** The same rule in puzzles for one range: "16 of 44 puzzles". */
export function eligibilityCount(available: number, minPlayed: number): string {
  return `${formatInteger(minPlayed)} of ${formatInteger(available)} ${available === 1 ? "puzzle" : "puzzles"}`;
}

/** "1 day" / "4 days". */
export function plural(n: number, one: string, many: string = `${one}s`): string {
  return `${formatInteger(n)} ${n === 1 ? one : many}`;
}
