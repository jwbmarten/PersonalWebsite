// Types of the public games API (/api/games/**), mirroring the Java records in
// services/api/src/main/java/com/jake/api/gamestats (Stats.java, GameStatsService.java).
// Design: docs/memorycard-design.md §9.1 and §13. Fields the API leaves out when null are optional.
// Dates are puzzle dates ("YYYY-MM-DD"): never pass them through a timezone (lib/dates.ts).
//
// Erasable TypeScript only, so Node's test runner can load these modules directly.

import type { RankingMethod } from "./ranking.ts";

export type GameSlug = "maptap" | "geohistory" | "tradle";

export interface Player {
  slug: string;
  name: string;
}

export interface LatestPuzzle {
  puzzleKey: string;
  puzzleDate: string | null;
}

export interface CatalogGame {
  slug: string;
  name: string;
  puzzleKind: "date" | "number";
  metric: "score" | "attempts";
  higherIsBetter: boolean;
  maxScore?: number;
  maxAttempts?: number;
  latestPuzzle?: LatestPuzzle;
}

export interface Catalog {
  games: CatalogGame[];
  reportingZone: string;
}

// --- Boards ---------------------------------------------------------------------------------

export interface MapTapRoundDetail {
  score: number;
  emoji: string;
}

export interface GeoHistoryRoundDetail {
  symbol: string;
  tier: GeoTier | null;
}

export type GeoTier = "perfect" | "great" | "ballpark" | "off" | "zero";

/** The validated share detail, as stored: MapTap rounds, GeoHistory rounds or a Tradle grid. */
export interface ResultDetails {
  rounds?: Array<MapTapRoundDetail | GeoHistoryRoundDetail>;
  grid?: string[];
}

export interface GroupStats {
  average?: number;
  median?: number;
  solved?: number;
  failed?: number;
  solveRate?: number;
  solvedAverage?: number;
  adjustedAverage?: number;
}

export interface BoardEntry {
  rank: number;
  player: Player;
  winner: boolean;
  score?: number;
  maxScore?: number;
  solved?: boolean;
  attempts?: number;
  maxAttempts?: number;
  details: ResultDetails;
}

export interface Board {
  game: string;
  puzzleKey: string;
  puzzleDate?: string;
  participants: number;
  competitive: boolean;
  winningMargin?: number;
  group: GroupStats;
  entries: BoardEntry[];
}

export interface Daily {
  date: string;
  boards: Board[];
}

// --- Puzzle lists ---------------------------------------------------------------------------

export interface PuzzleSummary {
  puzzleKey: string;
  puzzleDate?: string;
  participants: number;
  competitive: boolean;
  average?: number;
  solveRate?: number;
  adjustedAverage?: number;
  winners: Player[];
  difficultyRated: boolean;
}

export interface PuzzleList {
  game: string;
  from?: string;
  to?: string;
  puzzles: PuzzleSummary[];
  hardest: string[];
  easiest: string[];
}

// --- Leaderboards ---------------------------------------------------------------------------

/** Ranked after playing ceil(fraction × available) of a range's puzzles (D84); nothing else. */
export interface EligibilityRule {
  /** A share of the available puzzles, 0–1 (0.35 is 35%). */
  fraction: number;
}

export interface Best {
  value: number;
  count: number;
}

export interface Form {
  results: number;
  recent: number;
  overall: number;
}

export interface Streak {
  /** Null (absent) when a number game has no epoch to date it. */
  current?: number;
  longest: number;
}

export interface Count {
  key: string;
  count: number;
}

export interface AttemptsStats {
  solved: number;
  failed: number;
  solveRate?: number;
  solvedAverage?: number;
  firstGuessSolves: number;
  distribution: Count[];
  solveStreak?: Streak;
}

export interface LeaderboardEntry {
  rank?: number;
  player: Player;
  eligible: boolean;
  played: number;
  average: number;
  best?: Best;
  wins: number;
  competitivePlayed: number;
  winPercent?: number;
  form: Form;
  streak: Streak;
  attempts?: AttemptsStats;
}

export interface Leaderboard {
  game: string;
  from?: string;
  to?: string;
  available: number;
  minPlayed: number;
  rule: EligibilityRule;
  /** The method the API ranked by (D125); absent from an API before D125, which ranked by average. */
  ranking?: RankingMethod;
  players: LeaderboardEntry[];
}

// --- History --------------------------------------------------------------------------------

export interface HistoryPoint {
  puzzleKey: string;
  puzzleDate?: string;
  score?: number;
  maxScore?: number;
  solved?: boolean;
  attempts?: number;
  maxAttempts?: number;
  rank: number;
  participants: number;
  winner: boolean;
  rollingAverage: number;
}

export interface History {
  game: string;
  player: Player;
  from?: string;
  to?: string;
  rollingWindow: number;
  points: HistoryPoint[];
}

// --- Breakdowns -----------------------------------------------------------------------------

export interface MapTapRound {
  round: number;
  weight: number;
  average: number | null;
  perfect: number;
  averageWeightedLoss: number | null;
}

export interface PlayerRounds {
  player: Player;
  results: number;
  averages: Array<number | null>;
  perfect: number[];
  averageWeightedLoss: Array<number | null>;
}

export interface RoundSymbols {
  round: number;
  symbols: Count[];
  tiers: Count[];
}

/** One player's GeoHistory symbol and tier counts per round, over their results in the range. */
export interface PlayerRoundSymbols {
  player: Player;
  results: number;
  rounds: RoundSymbols[];
}

export interface Breakdown {
  game: string;
  from?: string;
  to?: string;
  results: number;
  maptap?: { rounds: MapTapRound[]; players: PlayerRounds[] };
  geohistory?: { symbols: Count[]; tiers: Count[]; rounds: RoundSymbols[]; players: PlayerRoundSymbols[] };
  attempts?: AttemptsStats;
}

// --- Records and players --------------------------------------------------------------------

export interface RecordResult {
  player: Player;
  puzzleKey: string;
  puzzleDate?: string;
  score?: number;
  maxScore?: number;
  solved?: boolean;
  attempts?: number;
  maxAttempts?: number;
  rank: number;
  participants: number;
  winner: boolean;
}

export interface RecordMargin {
  puzzleKey: string;
  puzzleDate?: string;
  winner: Player;
  margin: number;
  participants: number;
}

export interface Records {
  game: string;
  from?: string;
  to?: string;
  player?: Player;
  topResults: RecordResult[];
  biggestMargins: RecordMargin[];
}

export interface PlayerGame {
  game: string;
  played: number;
  firstPuzzleDate?: string;
  lastPuzzleDate?: string;
}

export interface PlayerDirectory {
  players: Array<{ player: Player; games: PlayerGame[] }>;
}

/** A medal (D121): a winning streak of `threshold` days, or `threshold` games won on one day. */
export interface MedalInfo {
  key: string;
  name: string;
  kind: "streak" | "multikill";
  threshold: number;
  /** False for a multikill that needs more games than there are (Overkill until a fourth game). */
  achievable: boolean;
}

/** `GET /games/medals`: every public player's lifetime medal counts, by medal key. */
export interface MedalTable {
  medals: MedalInfo[];
  players: Array<{ player: Player; counts: Record<string, number> }>;
}

/** The API's error body: fixed text, never the input. */
export interface ApiErrorBody {
  error: string;
  message: string;
}
