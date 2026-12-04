// Shapes API responses into what the dashboard's panels draw. Selection, joining and ordering
// only: every rank, winner, average, streak and distribution comes from the API (design §2, the
// backend computes all statistics). Nothing here combines values across games.
//
// Erasable TypeScript only (Node runs the tests directly).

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
  MapTapRoundDetail,
  Player,
  PuzzleList,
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
  return [...rows.values()].sort((a, b) => comparePlayers(a.player, b.player));
}

export type WinnerSummary =
  | { kind: "winners"; players: Player[] }
  | { kind: "solo"; player: Player }
  | { kind: "no-winner"; reason: string }
  | { kind: "no-results" };

/** Who won each game on the day, or why nobody did. */
export function winnerSummary(board: Board | undefined): WinnerSummary {
  if (!board) return { kind: "no-results" };
  const winners = board.entries.filter((e) => e.winner).map((e) => e.player);
  if (winners.length > 0) return { kind: "winners", players: winners };
  if (board.participants === 1) return { kind: "solo", player: board.entries[0].player };
  return { kind: "no-winner", reason: board.game === "tradle" ? "Nobody solved it" : "No winner" };
}

// --- MapTap round heatmap -------------------------------------------------------------------

export interface HeatmapRow {
  player: Player;
  values: Array<number | null>;
  /** Optional per-round labels, such as MapTap's share emoji. */
  labels?: string[];
  total?: string;
  highlight?: boolean;
}

/** The day's MapTap board as players × rounds (round scores out of 100), in board order. */
export function mapTapDayHeatmap(board: Board | undefined): HeatmapRow[] {
  if (!board) return [];
  return board.entries.map((entry) => {
    const rounds = (entry.details.rounds ?? []) as MapTapRoundDetail[];
    return {
      player: entry.player,
      values: rounds.map((r) => r.score),
      labels: rounds.map((r) => r.emoji),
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
  key: string;
  date?: string;
  /** Group average score, or Tradle's failure-adjusted average guesses. */
  value: number | null;
  /** Tradle only: the share of participants who solved it, in percent. */
  solveRate?: number;
  participants: number;
}

/** The group's value per puzzle (average score, or Tradle's adjusted guesses), in puzzle order. */
export function performanceSeries(list: PuzzleList | undefined): PerformancePoint[] {
  if (!list) return [];
  return list.puzzles.map((p) => ({
    key: p.puzzleKey,
    date: p.puzzleDate,
    value: p.average ?? p.adjustedAverage ?? null,
    solveRate: p.solveRate,
    participants: p.participants,
  }));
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
  point?: HistoryPoint;
}

/** Weeks (Sunday first) covering `from`..`to`, each a column of seven days. */
export function calendarWeeks(points: HistoryPoint[], from: string, to: string): CalendarCell[][] {
  const byDate = new Map<string, HistoryPoint>();
  for (const p of points) if (p.puzzleDate) byDate.set(p.puzzleDate, p);
  const start = addDays(from, -weekday(from));
  const end = addDays(to, 6 - weekday(to));
  const weeks: CalendarCell[][] = [];
  for (let offset = 0; offset <= daysBetween(start, end); offset += 7) {
    const week: CalendarCell[] = [];
    for (let day = 0; day < 7; day++) {
      const date = addDays(start, offset + day);
      week.push({ date, outside: date < from || date > to, point: byDate.get(date) });
    }
    weeks.push(week);
  }
  return weeks;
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
