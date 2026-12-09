// Puzzle dates, "today" and date ranges for the Memorycard dashboard.
//
// Puzzle dates are calendar dates ("YYYY-MM-DD") and never pass through a timezone. Only "today"
// needs one: the games reporting zone, America/New_York (from the catalog's reportingZone), which
// defines "today", the presets ("last 7 days" ends today) and whether a streak is current.
// docs/date-time-conventions.md rule 8; docs/memorycard-design.md §5.
//
// Erasable TypeScript only (Node runs the tests directly).

import type { Catalog } from "./types.ts";

const CALENDAR_DATE = /^(\d{4})-(\d{2})-(\d{2})$/;
const DAY_MS = 86_400_000;

/** The API's limit for an explicit range, inclusive (DateRange.MAX_DAYS). */
export const MAX_RANGE_DAYS = 366;
/** Days covered by the Overview's history panels, ending on the selected date. */
export const OVERVIEW_WINDOW_DAYS = 30;
/** The Overview performance chart's periods (days ending on the selected date): 10 by default on
 * phones, 30 on wider screens. */
export const PERFORMANCE_WINDOWS = [10, 30] as const;
export type PerformanceWindow = (typeof PERFORMANCE_WINDOWS)[number];
/** Days of history on a player's page (chart and calendars), ending today. */
export const PLAYER_WINDOW_DAYS = 365;

/** A strict, real calendar date. */
export function isCalendarDate(value: unknown): value is string {
  if (typeof value !== "string") return false;
  const m = CALENDAR_DATE.exec(value);
  if (!m) return false;
  const [y, mo, d] = [Number(m[1]), Number(m[2]), Number(m[3])];
  const date = new Date(Date.UTC(y, mo - 1, d));
  return y >= 1 && date.getUTCFullYear() === y && date.getUTCMonth() === mo - 1 && date.getUTCDate() === d;
}

function toUtc(date: string): number {
  const m = CALENDAR_DATE.exec(date);
  if (!m) throw new Error("Not a calendar date");
  return Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
}

function fromUtc(ms: number): string {
  return new Date(ms).toISOString().slice(0, 10);
}

/** The calendar date `days` after (or before, if negative) `date`. */
export function addDays(date: string, days: number): string {
  return fromUtc(toUtc(date) + days * DAY_MS);
}

/** Whole days from `from` to `to` (negative if `to` is earlier). */
export function daysBetween(from: string, to: string): number {
  return Math.round((toUtc(to) - toUtc(from)) / DAY_MS);
}

/** Day of the week, 0 = Sunday, of a calendar date. */
export function weekday(date: string): number {
  return new Date(toUtc(date)).getUTCDay();
}

/** Today's calendar date in `zone` (the reporting zone) at the instant `now`. */
export function todayIn(zone: string, now: Date = new Date()): string {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: zone,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(now);
  const get = (type: string) => parts.find((p) => p.type === type)?.value ?? "";
  return `${get("year")}-${get("month")}-${get("day")}`;
}

/** The latest puzzle date with a public result, across games, or null. */
export function latestPuzzleDate(catalog: Catalog): string | null {
  let latest: string | null = null;
  for (const game of catalog.games) {
    const date = game.latestPuzzle?.puzzleDate;
    if (date && (latest === null || date > latest)) latest = date;
  }
  return latest;
}

/**
 * The Overview's default day (D143): the latest reporting date (America/New_York) with at least
 * one public result, never later than today. Today once any game has a result dated today, or a
 * later-dated puzzle (a Berlin MapTap or Tradle's UTC day is posted only once that game's day has
 * already moved past New York's, by which time today's results are in); otherwise the newest
 * earlier date with one (each game's latest result is in the catalog, so their newest is the
 * latest day with any result); today when there are no results at all.
 */
export function latestResultsDate(catalog: Catalog, today: string): string {
  let latest: string | null = null;
  for (const game of catalog.games) {
    const date = game.latestPuzzle?.puzzleDate;
    if (!date) continue;
    if (date >= today) return today;
    if (latest === null || date > latest) latest = date;
  }
  return latest ?? today;
}

/** What the Overview shows: a date, and whether it is following the latest results. */
export interface OverviewDate {
  date: string;
  /** True when no date was chosen: the page shows the latest day with results (latestResultsDate),
   *  moving to today when today's first result arrives and on at midnight (New York). */
  following: boolean;
}

/**
 * The Overview's date. A valid ?date= (a recap link, or a day picked with the stepper) is an
 * explicit choice and is kept, even when it is today and whatever today later becomes, as long
 * as it is selectable (no later than `max`). Otherwise the page follows `latest`, the latest day
 * with results (latestResultsDate). A puzzle already dated tomorrow never moves the default past
 * today.
 */
export function overviewDate(requested: string | undefined, latest: string, max: string): OverviewDate {
  return requested !== undefined && requested <= max ? { date: requested, following: false } : { date: latest, following: true };
}

/** The last date the stepper may reach: today, or a later puzzle date that already has results. */
export function maxSelectableDate(catalog: Catalog, today: string): string {
  const latest = latestPuzzleDate(catalog);
  return latest !== null && latest > today ? latest : today;
}

// --- Ranges ---------------------------------------------------------------------------------

export type RangeKind = "7d" | "30d" | "all" | "custom";

/** A puzzle-date range; both bounds absent means all time. */
export interface DateRange {
  from?: string;
  to?: string;
}

export const ALL_TIME: DateRange = {};

/** `days` days ending on `end`, inclusive. */
export function windowEnding(end: string, days: number): DateRange {
  return { from: addDays(end, -(days - 1)), to: end };
}

/** A preset relative to today in the reporting zone. "custom" has no preset: null. */
export function presetRange(kind: RangeKind, today: string): DateRange | null {
  switch (kind) {
    case "7d":
      return windowEnding(today, 7);
    case "30d":
      return windowEnding(today, 30);
    case "all":
      return ALL_TIME;
    default:
      return null;
  }
}

/** Why a custom range can't be sent to the API, or null if it can. */
export function customRangeProblem(from: string | undefined, to: string | undefined): string | null {
  if (!isCalendarDate(from) || !isCalendarDate(to)) return "Choose a start and an end date.";
  if (to < from) return "The end date is before the start date.";
  if (daysBetween(from, to) + 1 > MAX_RANGE_DAYS) return `A custom range can span at most ${MAX_RANGE_DAYS} days.`;
  return null;
}

/** The query string for a range: "?from=…&to=…", or "" for all time. */
export function rangeQuery(range: DateRange): string {
  return range.from && range.to ? `?from=${range.from}&to=${range.to}` : "";
}
