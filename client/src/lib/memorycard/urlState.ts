// Shareable URL state for the dashboard views. Anything invalid in the URL is ignored and the
// default is used: user input never reaches the API unchecked.
//
// Erasable TypeScript only (Node runs the tests directly).

import { formatRange } from "./format.ts";
import { isGameSlug } from "./games.ts";
import { customRangeProblem, isCalendarDate, presetRange, type DateRange, type RangeKind } from "./ranges.ts";
import type { SortDir, SortKey } from "./transform.ts";
import type { GameSlug } from "./types.ts";

const RANGE_KINDS: readonly RangeKind[] = ["7d", "30d", "all", "custom"];
const SORT_KEYS: readonly SortKey[] = [
  "rank", "player", "played", "average", "best", "wins", "winPercent", "form", "streak", "longest",
  "solveRate", "failed", "firstGuess", "solveStreak",
];

/** The Overview's selected date, if the URL names a valid one (recap links use ?date=). */
export function parseDate(params: URLSearchParams): string | undefined {
  const date = params.get("date");
  return isCalendarDate(date) ? date : undefined;
}

export function parseGame(params: URLSearchParams, fallback: GameSlug = "maptap"): GameSlug {
  const game = params.get("game");
  return isGameSlug(game) ? game : fallback;
}

export interface RangeState {
  kind: RangeKind;
  /** The range to request, or null when a custom range is incomplete or invalid. */
  range: DateRange | null;
  /** The custom bounds as typed (valid dates only). */
  from?: string;
  to?: string;
  problem?: string;
}

/** ?range=7d|30d|all|custom (&from=&to= for custom); the default is `fallback`. */
export function parseRange(params: URLSearchParams, today: string, fallback: RangeKind = "30d"): RangeState {
  const raw = params.get("range");
  const kind: RangeKind = (RANGE_KINDS as readonly string[]).includes(raw ?? "") ? (raw as RangeKind) : fallback;
  if (kind !== "custom") return { kind, range: presetRange(kind, today) };
  const from = params.get("from");
  const to = params.get("to");
  const validFrom = isCalendarDate(from) ? from : undefined;
  const validTo = isCalendarDate(to) ? to : undefined;
  const problem = customRangeProblem(validFrom, validTo);
  return problem
    ? { kind, range: null, from: validFrom, to: validTo, problem }
    : { kind, range: { from: validFrom, to: validTo }, from: validFrom, to: validTo };
}

export interface SortState {
  key: SortKey;
  dir: SortDir;
}

/**
 * One leaderboard's sort on the all-games Leaderboards page: ?maptapSort=average-desc (absent:
 * the backend's rank order). Each table keeps its own.
 */
export function parseGameSort(params: URLSearchParams, game: GameSlug): SortState {
  const raw = params.get(`${game}Sort`) ?? "";
  const [key, dir] = raw.split("-");
  return {
    key: (SORT_KEYS as readonly string[]).includes(key) ? (key as SortKey) : "rank",
    dir: dir === "desc" ? "desc" : "asc",
  };
}

/** The ?{game}Sort value for a sort, or null for the default (rank, ascending). */
export function gameSortParam(sort: SortState): string | null {
  return sort.key === "rank" && sort.dir === "asc" ? null : `${sort.key}-${sort.dir}`;
}

export function parseSort(params: URLSearchParams): SortState {
  const key = params.get("sort");
  const dir = params.get("dir");
  return {
    key: (SORT_KEYS as readonly string[]).includes(key ?? "") ? (key as SortKey) : "rank",
    dir: dir === "desc" ? "desc" : "asc",
  };
}

/**
 * A copy of `params` with `changes` applied; undefined or null removes a key. The order of
 * the remaining keys is kept, so links stay stable.
 */
export function withParams(params: URLSearchParams, changes: Record<string, string | null | undefined>): URLSearchParams {
  const next = new URLSearchParams(params);
  for (const [key, value] of Object.entries(changes)) {
    if (value === undefined || value === null) next.delete(key);
    else next.set(key, value);
  }
  return next;
}

/** A timeframe in words, for panel footers: "Past 7 days · Nov 27 – Dec 3, 2026", "All time". */
export function periodLabel(state: RangeState): string {
  if (!state.range) return "Custom range";
  if (state.kind === "all") return "All time";
  const dates = formatRange(state.range.from, state.range.to);
  return state.kind === "7d" ? `Past 7 days · ${dates}` : state.kind === "30d" ? `Past 30 days · ${dates}` : dates;
}
