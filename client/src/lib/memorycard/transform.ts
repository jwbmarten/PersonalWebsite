// Shapes API responses into what the dashboard's panels draw. Selection, joining and ordering
// only: every rank, winner, average, streak and distribution comes from the API (design §2, the
// backend computes all statistics). Values from different games may sit side by side (joined by
// date or player), but are never added, averaged or ranked together. The one exception is the
// daily scoreboard's row order (D85): players are listed by their average rank across the games
// they played that day, which orders rows only and is never shown as a figure.
//
// Erasable TypeScript only (Node runs the tests directly).

import { GEO_TIER_SYMBOLS, GEO_TIERS } from "./games.ts";
import { addDays, daysBetween, weekday } from "./ranges.ts";
import type {
  Board,
  BoardEntry,
  Count,
  Daily,
  GameSlug,
  History,
  HistoryPoint,
  Leaderboard,
  LeaderboardEntry,
  GeoHistoryRoundDetail,
  GeoTier,
  MapTapRoundDetail,
  Player,
  PlayerDirectory,
  PuzzleList,
  RoundSymbols,
} from "./types.ts";

/** Players by name (case-insensitively, then exactly), then slug: the API's own tie order. */
export function comparePlayers(a: Player, b: Player): number {
  const lower = a.name.toLowerCase().localeCompare(b.name.toLowerCase(), "en");
  if (lower !== 0) return lower;
  if (a.name !== b.name) return a.name < b.name ? -1 : 1;
  return a.slug < b.slug ? -1 : a.slug > b.slug ? 1 : 0;
}

// --- The daily scoreboard -------------------------------------------------------------------

export interface ScoreCell {
  board: Board;
  entry: BoardEntry;
  /** Tied for first with another winner on that board. */
  tied: boolean;
}

export interface ScoreRow {
  player: Player;
  cells: Partial<Record<GameSlug, ScoreCell>>;
}

/**
 * The daily scoreboard's order (D85): ascending average of the API's per-game ranks (ties share
 * a rank) over the games the player played that day, so a missing game neither helps nor hurts;
 * an equal average goes to whoever played more games that day, then by name. The average is
 * compared exactly (rank sum × games), never rounded, and never displayed.
 */
export function compareScoreRows(a: ScoreRow, b: ScoreRow): number {
  const ranks = (row: ScoreRow) => Object.values(row.cells).map((cell) => cell!.entry.rank);
  const ra = ranks(a);
  const rb = ranks(b);
  const sumA = ra.reduce((s, r) => s + r, 0);
  const sumB = rb.reduce((s, r) => s + r, 0);
  const byAverage = sumA * rb.length - sumB * ra.length;
  if (byAverage !== 0) return byAverage;
  if (ra.length !== rb.length) return rb.length - ra.length;
  return comparePlayers(a.player, b.player);
}

/** The first board of each game on the day (a game can't normally have two puzzles on one date). */
export function boardsByGame(daily: Daily): Partial<Record<GameSlug, Board>> {
  const boards: Partial<Record<GameSlug, Board>> = {};
  for (const board of daily.boards) {
    const game = board.game as GameSlug;
    if (!boards[game]) boards[game] = board;
  }
  return boards;
}

/**
 * One row per player who played anything that day, by name; one cell per game they played.
 * There is no total and no cross-game order: the games' scores are not comparable.
 */
export function scoreboardRows(daily: Daily): ScoreRow[] {
  const rows = new Map<string, ScoreRow>();
  const boards = boardsByGame(daily);
  for (const [game, board] of Object.entries(boards) as Array<[GameSlug, Board]>) {
    const winners = board.entries.filter((e) => e.winner).length;
    for (const entry of board.entries) {
      let row = rows.get(entry.player.slug);
      if (!row) {
        row = { player: entry.player, cells: {} };
        rows.set(entry.player.slug, row);
      }
      row.cells[game] = { board, entry, tied: entry.winner && winners > 1 };
    }
  }
  return [...rows.values()].sort(compareScoreRows);
}

export type WinnerSummary =
  /** {@code result} is the winning entry (tied winners share its value). */
  | { kind: "winners"; players: Player[]; result: BoardEntry }
  | { kind: "solo"; player: Player; result: BoardEntry }
  | { kind: "no-winner"; reason: string }
  | { kind: "no-results" };

/** Who won each game on the day, or why nobody did. */
export function winnerSummary(board: Board | undefined): WinnerSummary {
  if (!board) return { kind: "no-results" };
  const winners = board.entries.filter((e) => e.winner);
  if (winners.length > 0) return { kind: "winners", players: winners.map((e) => e.player), result: winners[0] };
  if (board.participants === 1) return { kind: "solo", player: board.entries[0].player, result: board.entries[0] };
  return { kind: "no-winner", reason: board.game === "tradle" ? "Nobody solved it" : "No winner" };
}

// --- MapTap round heatmap -------------------------------------------------------------------

/** A recorded GeoHistory round: its symbol as shared, and the API's tier ("unknown" for null). */
export interface HeatSymbol {
  symbol: string;
  tier: GeoTier | "unknown";
}

export interface HeatmapRow {
  player: Player;
  /** Values out of 100 (MapTap), coloured on the heat ramp. */
  values: Array<number | null>;
  /** Or recorded symbols (GeoHistory), coloured by their tier; never turned into numbers. */
  symbols?: HeatSymbol[];
  total?: string;
  highlight?: boolean;
}

/** The day's MapTap board as players × rounds (round scores out of 100), in board order; figures only, no emoji (D85). */
export function mapTapDayHeatmap(board: Board | undefined): HeatmapRow[] {
  if (!board) return [];
  return board.entries.map((entry) => {
    const rounds = (entry.details.rounds ?? []) as MapTapRoundDetail[];
    return {
      player: entry.player,
      values: rounds.map((r) => r.score),
      total: entry.score === undefined ? undefined : String(entry.score),
      highlight: entry.winner,
    };
  });
}

/**
 * The day's GeoHistory board as players × rounds: each round's recorded symbol and tier, the
 * final score, and the winners (ties included). Board order is the API's ranking (score, then
 * the tie order), so it is kept.
 */
export function geoHistoryDayHeatmap(board: Board | undefined): HeatmapRow[] {
  if (!board) return [];
  return board.entries.map((entry) => {
    const rounds = (entry.details.rounds ?? []) as GeoHistoryRoundDetail[];
    return {
      player: entry.player,
      values: [],
      symbols: rounds.map((r) => ({ symbol: r.symbol, tier: r.tier ?? "unknown" })),
      total: entry.score === undefined ? undefined : String(entry.score),
      highlight: entry.winner,
    };
  });
}

// --- Distributions --------------------------------------------------------------------------

export interface ShareRow {
  key: string;
  count: number;
  /** The count's share of the total, in percent (0 when the total is 0). For drawing only. */
  share: number;
}

export function shares(counts: Count[]): ShareRow[] {
  const total = counts.reduce((sum, c) => sum + c.count, 0);
  return counts.map((c) => ({ key: c.key, count: c.count, share: total === 0 ? 0 : (c.count * 100) / total }));
}

/**
 * Whole-number ticks from 0 for a count axis: steps of 1, 2, 5, 10, 20, 50… so there are at most
 * five steps above zero, and the last tick reaches the largest count (at least 1).
 */
export function countTicks(max: number): number[] {
  const top = Math.max(1, Math.ceil(max));
  for (let unit = 1; ; unit *= 10) {
    for (const step of [unit, 2 * unit, 5 * unit]) {
      const steps = Math.ceil(top / step);
      if (steps <= 5) return Array.from({ length: steps + 1 }, (_, i) => i * step);
    }
  }
}

// --- Leaderboards ---------------------------------------------------------------------------

export interface SplitLeaderboard {
  ranked: LeaderboardEntry[];
  ineligible: LeaderboardEntry[];
}

/** Ranked (eligible) players and the others, each in the API's order. */
export function splitLeaderboard(board: Leaderboard): SplitLeaderboard {
  return {
    ranked: board.players.filter((p) => p.eligible),
    ineligible: board.players.filter((p) => !p.eligible),
  };
}

export type SortKey =
  | "rank"
  | "player"
  | "played"
  | "average"
  | "best"
  | "wins"
  | "winPercent"
  | "form"
  | "streak"
  | "longest"
  | "solveRate"
  | "failed"
  | "firstGuess"
  | "solveStreak";

export type SortDir = "asc" | "desc";

/** The direction a column sorts in first: the "better" end first. */
export function defaultDirection(key: SortKey, lowerIsBetter: boolean): SortDir {
  switch (key) {
    case "rank":
    case "player":
      return "asc";
    case "average":
    case "best":
    case "form":
      return lowerIsBetter ? "asc" : "desc";
    case "failed":
      return "asc";
    default:
      return "desc";
  }
}

function sortValue(entry: LeaderboardEntry, key: SortKey): number | string | null {
  switch (key) {
    case "rank":
      return entry.rank ?? null;
    case "player":
      return entry.player.name.toLowerCase();
    case "played":
      return entry.played;
    case "average":
      return entry.average;
    case "best":
      return entry.best?.value ?? null;
    case "wins":
      return entry.wins;
    case "winPercent":
      return entry.winPercent ?? null;
    case "form":
      return entry.form.recent;
    case "streak":
      return entry.streak.current ?? null;
    case "longest":
      return entry.streak.longest;
    case "solveRate":
      return entry.attempts?.solveRate ?? null;
    case "failed":
      return entry.attempts?.failed ?? null;
    case "firstGuess":
      return entry.attempts?.firstGuessSolves ?? null;
    case "solveStreak":
      return entry.attempts?.solveStreak?.current ?? null;
  }
}

/**
 * The rows reordered by a column for display. Ranks are the API's and are never recomputed;
 * missing values go last, and equal values keep the API's order (a stable sort).
 */
export function sortEntries(entries: LeaderboardEntry[], key: SortKey, dir: SortDir): LeaderboardEntry[] {
  const sign = dir === "asc" ? 1 : -1;
  return entries
    .map((entry, index) => ({ entry, index, value: sortValue(entry, key) }))
    .sort((a, b) => {
      if (a.value === null && b.value === null) return a.index - b.index;
      if (a.value === null) return 1;
      if (b.value === null) return -1;
      if (a.value < b.value) return -sign;
      if (a.value > b.value) return sign;
      return a.index - b.index;
    })
    .map((row) => row.entry);
}

// --- Series for charts ----------------------------------------------------------------------

export interface PerformancePoint {
  /** The calendar day (every day of the window is present). */
  date: string;
  key?: string;
  /** Group average score, or Tradle's failure-adjusted average guesses; null on a day without a
   * public puzzle, which a chart draws as a gap (never as zero). */
  value: number | null;
  /** Tradle only: the share of participants who solved it, in percent. */
  solveRate?: number;
  participants?: number;
}

function groupValue(p: PuzzleList["puzzles"][number]): number | null {
  return p.average ?? p.adjustedAverage ?? null;
}

/** Every day from `from` to `to` (inclusive, at most 400 days), in order. */
export function daysOf(from: string, to: string): string[] {
  const count = Math.min(Math.max(daysBetween(from, to) + 1, 0), 400);
  return Array.from({ length: count }, (_, i) => addDays(from, i));
}

/**
 * The group's value for each day of the window (average score, or Tradle's adjusted guesses).
 * Days without a dated public puzzle are null, so the line breaks there. If two puzzles share a
 * date, the first in the API's order is kept.
 */
export function performanceByDay(list: PuzzleList | undefined, from: string, to: string): PerformancePoint[] {
  const byDate = new Map<string, PuzzleList["puzzles"][number]>();
  for (const p of list?.puzzles ?? []) {
    if (p.puzzleDate && !byDate.has(p.puzzleDate)) byDate.set(p.puzzleDate, p);
  }
  return daysOf(from, to).map((date) => {
    const p = byDate.get(date);
    return p
      ? { date, key: p.puzzleKey, value: groupValue(p), solveRate: p.solveRate, participants: p.participants }
      : { date, value: null };
  });
}

/** One row per day with each game's own value side by side (null where it has no puzzle). */
export type CombinedPerformanceRow = { date: string } & Record<GameSlug, number | null>;

/**
 * The three games' daily group values joined by date, for one chart with separate axes. Values
 * are never added, averaged or compared across games; each column keeps its own game's scale.
 */
export function combinedPerformance(
  lists: Partial<Record<GameSlug, PuzzleList>>,
  from: string,
  to: string,
): CombinedPerformanceRow[] {
  const series = {
    maptap: performanceByDay(lists.maptap, from, to),
    geohistory: performanceByDay(lists.geohistory, from, to),
    tradle: performanceByDay(lists.tradle, from, to),
  };
  return daysOf(from, to).map((date, i) => ({
    date,
    maptap: series.maptap[i].value,
    geohistory: series.geohistory[i].value,
    tradle: series.tradle[i].value,
  }));
}

/**
 * A score axis fitted to the values shown (D111): from a round hundred under the lowest value
 * (with a little room) up to 1,000, so a line uses the plot's height; 0 to 1,000 without values.
 * Steps of 100 up to a 500-point span, 200 beyond. Presentation only: no value changes.
 */
export function scoreAxis(values: Array<number | null | undefined>): { domain: [number, number]; ticks: number[] } {
  const shown = values.filter((v): v is number => typeof v === "number" && Number.isFinite(v));
  if (shown.length === 0) return { domain: [0, 1000], ticks: [0, 200, 400, 600, 800, 1000] };
  const low = Math.max(0, Math.min(900, Math.floor((Math.min(...shown) - 25) / 100) * 100));
  const step = 1000 - low <= 500 ? 100 : 200;
  const start = 1000 - Math.floor((1000 - low) / step) * step;
  const ticks: number[] = [];
  for (let t = start; t <= 1000; t += step) ticks.push(t);
  return { domain: [Math.min(low, start), 1000], ticks };
}

export interface HistorySeriesPoint {
  key: string;
  date?: string;
  /** The score, or the guesses with a failure as max + 1 (the API's adjusted value). */
  value: number;
  label: string;
  rolling: number;
  winner: boolean;
  rank: number;
  participants: number;
}

/** A failure counts as maxAttempts + 1, as in the API's averages (D8). */
export function pointValue(point: HistoryPoint): number {
  if (point.score !== undefined) return point.score;
  return point.solved ? (point.attempts ?? 0) : (point.maxAttempts ?? 6) + 1;
}

export function historySeries(history: History | undefined): HistorySeriesPoint[] {
  if (!history) return [];
  return history.points.map((p) => ({
    key: p.puzzleKey,
    date: p.puzzleDate,
    value: pointValue(p),
    label: p.score !== undefined ? String(p.score) : p.solved ? `${p.attempts}/${p.maxAttempts}` : `X/${p.maxAttempts}`,
    rolling: p.rollingAverage,
    winner: p.winner,
    rank: p.rank,
    participants: p.participants,
  }));
}

// --- Calendars ------------------------------------------------------------------------------

export interface CalendarCell {
  date: string;
  /** Outside the requested window: drawn empty, never as a missed day. */
  outside: boolean;
  /** In the window but before the earliest public result: unknown, not a missed day. */
  uncollected: boolean;
  point?: HistoryPoint;
}

/**
 * Weeks (Sunday first) covering `from`..`to`, each a column of seven days. Days before
 * `collectedFrom` (the first date with any public result, when known) are marked uncollected.
 */
export function calendarWeeks(points: HistoryPoint[], from: string, to: string, collectedFrom?: string): CalendarCell[][] {
  const byDate = new Map<string, HistoryPoint>();
  for (const p of points) if (p.puzzleDate) byDate.set(p.puzzleDate, p);
  const start = addDays(from, -weekday(from));
  const end = addDays(to, 6 - weekday(to));
  const weeks: CalendarCell[][] = [];
  for (let offset = 0; offset <= daysBetween(start, end); offset += 7) {
    const week: CalendarCell[] = [];
    for (let day = 0; day < 7; day++) {
      const date = addDays(start, offset + day);
      const outside = date < from || date > to;
      const point = byDate.get(date);
      week.push({ date, outside, uncollected: !outside && !point && collectedFrom !== undefined && date < collectedFrom, point });
    }
    weeks.push(week);
  }
  return weeks;
}

/**
 * Month labels for a calendar's columns, GitHub-style: a label over the first week in which a
 * month's first in-window day falls. A label with fewer than `minGap` weeks before the next one
 * (a sliver of a month at the start) is dropped, so labels never overlap.
 */
export function calendarMonths(weeks: CalendarCell[][], minGap = 3): Array<{ week: number; month: string }> {
  const marks: Array<{ week: number; month: string }> = [];
  weeks.forEach((week, i) => {
    const days = week.filter((c) => !c.outside);
    // A week with a month's 1st starts that month; the first week starts the window's month.
    const start = days.find((c) => c.date.endsWith("-01")) ?? (marks.length === 0 ? days[0] : undefined);
    if (start) marks.push({ week: i, month: start.date.slice(0, 7) });
  });
  return marks.filter((m, i) => i === marks.length - 1 || marks[i + 1].week - m.week >= minGap);
}

/**
 * The earliest public result for a game: the earliest first result of any public player in the
 * directory. It bounds what is known, not when collection began (earlier results may exist
 * unrecorded or hidden). Undefined when nobody has played it (nothing is assumed).
 */
export function collectionStart(directory: PlayerDirectory, game: string): string | undefined {
  let first: string | undefined;
  for (const { games } of directory.players) {
    const date = games.find((g) => g.game === game)?.firstPuzzleDate;
    if (date && (first === undefined || date < first)) first = date;
  }
  return first;
}

/**
 * A performance level 1–4 for a calendar cell, relative to the game's scale: scores in quarters
 * of the maximum, Tradle by guesses (1–2, 3, 4–5, 6), a failure 0. Display only.
 */
export function performanceLevel(point: HistoryPoint): number {
  if (point.score !== undefined) {
    const max = point.maxScore ?? 1000;
    return Math.max(1, Math.min(4, Math.ceil((point.score / max) * 4)));
  }
  if (!point.solved) return 0;
  const a = point.attempts ?? 6;
  return a <= 2 ? 4 : a === 3 ? 3 : a <= 5 ? 2 : 1;
}

export interface GeoTierRoundCell {
  count: number;
  /** The round's results with any tier, the share's denominator. */
  total: number;
  /** Percent of the round's results, or null for a round with none. */
  share: number | null;
}

/**
 * GeoHistory's per-round tier counts (from the API) as one row per tier, with a cell per round,
 * for display: each cell is the tier's share of that round's results. Shares come from counts
 * only; nothing is converted into scores. "Unknown" appears only when it holds something.
 */
export function geoRoundTiers(rounds: RoundSymbols[]): Array<{ tier: string; cells: GeoTierRoundCell[] }> {
  const ordered = [...rounds].sort((a, b) => a.round - b.round);
  const totals = ordered.map((r) => r.tiers.reduce((sum, t) => sum + t.count, 0));
  return GEO_TIERS.map((tier) => ({
    tier,
    cells: ordered.map((r, i): GeoTierRoundCell => {
      const count = r.tiers.find((t) => t.key === tier)?.count ?? 0;
      return { count, total: totals[i], share: totals[i] ? (count * 100) / totals[i] : null };
    }),
  })).filter((row) => row.tier !== "unknown" || row.cells.some((c) => c.count > 0));
}

export interface GuessMixRow {
  player: Player;
  /** Results in the range: solved plus failed (a missed puzzle is not a result). */
  results: number;
  /** One cell per key, in key order; share is a percent of the player's results. */
  cells: Array<{ key: string; count: number; share: number }>;
}

/**
 * Tradle guesses by player, from the leaderboard's per-player distributions (the API's counts),
 * laid out on one shared set of keys: "1" up to the largest attempt limit any player's results
 * allow, then "X". A player whose puzzles allowed fewer attempts gets zero counts for the rest.
 * Failures (X) are results; missed puzzles are not, so they are in no denominator. Players are
 * in the API's name order; shares are for drawing only.
 */
export function guessMix(entries: LeaderboardEntry[]): { keys: string[]; rows: GuessMixRow[] } {
  const withAttempts = entries.filter((e) => e.attempts && e.attempts.distribution.length > 0);
  let max = 0;
  for (const e of withAttempts) {
    for (const c of e.attempts!.distribution) {
      const n = Number(c.key);
      if (c.key !== "X" && Number.isInteger(n)) max = Math.max(max, n);
    }
  }
  const keys = [...Array.from({ length: max }, (_, i) => String(i + 1)), "X"];
  const rows = withAttempts
    .map((e) => {
      const counts = new Map(e.attempts!.distribution.map((c) => [c.key, c.count]));
      const results = e.attempts!.distribution.reduce((sum, c) => sum + c.count, 0);
      return {
        player: e.player,
        results,
        cells: keys.map((key) => {
          const count = counts.get(key) ?? 0;
          return { key, count, share: results ? (count * 100) / results : 0 };
        }),
      };
    })
    .filter((r) => r.results > 0)
    .sort((a, b) => comparePlayers(a.player, b.player));
  return { keys, rows };
}

/** The tiers to show for some GeoHistory rounds: the five named ones, and "unknown" only if used. */
export function geoTiersShown(rounds: RoundSymbols[]): string[] {
  const used = rounds.some((r) => r.tiers.some((t) => t.key === "unknown" && t.count > 0));
  return GEO_TIERS.filter((t) => t !== "unknown" || used);
}

export interface GeoRoundMix {
  round: number;
  /** The round's results with any tier, the shares' denominator. */
  total: number;
  /** One cell per shown tier, in tier order; share is a percent (0 for a round with none). */
  cells: Array<{ tier: string; count: number; share: number }>;
  /** Recorded symbols without a tier (counted as "unknown"). */
  odd: Count[];
}

/** One GeoHistory round's tier mix for a 100% bar: counts and shares only, never scores. */
export function geoRoundMix(round: RoundSymbols, tiers: readonly string[]): GeoRoundMix {
  const total = round.tiers.reduce((sum, t) => sum + t.count, 0);
  return {
    round: round.round,
    total,
    odd: unrecognisedGeoSymbols(round.symbols),
    cells: tiers.map((tier) => {
      const count = round.tiers.find((t) => t.key === tier)?.count ?? 0;
      return { tier, count, share: total ? (count * 100) / total : 0 };
    }),
  };
}

/** Variation selectors don't change which symbol it is. */
function plainSymbol(symbol: string): string {
  return symbol.replace(/[\uFE0E\uFE0F]/g, "");
}

/**
 * Recorded GeoHistory symbols the parser doesn't map to a tier (counted as "unknown" by the
 * API), with their counts, so they can be listed rather than lost. The tier symbols are omitted.
 */
export function unrecognisedGeoSymbols(symbols: Count[]): Count[] {
  const known = new Set(Object.values(GEO_TIER_SYMBOLS).map(plainSymbol));
  return symbols.filter((s) => s.count > 0 && !known.has(plainSymbol(s.key)));
}
