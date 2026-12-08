// Leaderboards, the Overview's snapshot and the streaks list. Ranks, eligibility, averages,
// form and streaks are the API's; sorting by a column only reorders the rows on screen. The
// ranking method (D125) is the one the API reports it applied.
import type { JSX, ReactNode } from "react";
import { Link } from "react-router-dom";
import {
  DASH,
  describeEligibility,
  formatDecimal,
  formatInteger,
  formatPercent,
} from "../../../lib/memorycard/format";
import { GAMES, TRADLE_X_RULE } from "../../../lib/memorycard/games";
import { appliedRanking, explainRanking, rankingColumn, rankingMetric, type RankingMethod } from "../../../lib/memorycard/ranking";
import { routes } from "../../../lib/memorycard/routes";
import {
  defaultDirection,
  sortEntries,
  splitLeaderboard,
  type SortDir,
  type SortKey,
} from "../../../lib/memorycard/transform";
import type { GameSlug, Leaderboard, LeaderboardEntry } from "../../../lib/memorycard/types";
import { FlameIcon, SortIcon } from "../ui/icons";

function bestText(entry: LeaderboardEntry): string {
  if (!entry.best) return DASH;
  const value = formatInteger(entry.best.value);
  return entry.best.count > 1 ? `${value} ×${entry.best.count}` : value;
}


/** Recent form against the period average, in the game's own direction (Tradle: fewer is better). */
function formTrend(entry: LeaderboardEntry, lowerIsBetter: boolean): { symbol: string; text: string; tone: "up" | "down" | "flat" } {
  const diff = entry.form.recent - entry.form.overall;
  if (Math.abs(diff) < 0.05) return { symbol: "→", text: "steady", tone: "flat" };
  const better = lowerIsBetter ? diff < 0 : diff > 0;
  return better ? { symbol: "▲", text: "improving", tone: "up" } : { symbol: "▼", text: "declining", tone: "down" };
}

// --- Full table -----------------------------------------------------------------------------

interface Column {
  key: SortKey;
  header: string;
  title?: string;
  /** An explanation for the column guide and screen readers; it starts with whether the figure
      covers the selected period or is current (as of today). Also the column's tooltip. */
  note?: string;
  render: (entry: LeaderboardEntry) => ReactNode;
}

// What the less obvious columns mean, in the API's own definitions (StatsCalculator): form, the
// longest streaks and averages cover the selected period; current streaks are as of today, over
// all time, whatever the period.
function columnNotes(game: GameSlug): Partial<Record<SortKey, string>> {
  const better = GAMES[game].lowerIsBetter ? "better (fewer guesses)" : "better (higher scores)";
  return {
    average: game === "tradle"
      ? `This period. Average guesses per puzzle played, failed puzzles included: ${TRADLE_X_RULE}.`
      : undefined,
    winPercent: "This period. Wins out of contested puzzles played: puzzles with at least one other player and a winner. A shared first place is a win for each; solo results and puzzles nobody solved don't count.",
    form: `This period. The average of the player's most recent results in the period against their average for the whole period: ▲ ${better}, ▼ worse, → about the same.`,
    streak: "Current, as of today. Consecutive puzzles played up to the player's latest, counted over all time; it stays current while they have played today's or yesterday's puzzle.",
    longest: "This period. The longest run of consecutive puzzles played within the period.",
    solveStreak: "Current / longest. Consecutive puzzles solved; a missed or failed puzzle ends it. The current run is as of today, over all time; the longest is within the period.",
  };
}

/** The ranking metric's figure, larger and bold (D125); the other metric reads like any column. */
function metric(text: string, key: boolean): ReactNode {
  return key ? <strong className="mc-lb__key">{text}</strong> : text;
}

// The standard order (D119): average, win %, played, best, wins, form, streak, longest; Tradle's
// solve columns follow. The order never changes with the ranking method (D125): the method's
// column is emphasised instead. Presentation only: the rank is the backend's.
function columns(game: GameSlug, ranking: RankingMethod): Column[] {
  const lower = GAMES[game].lowerIsBetter;
  const key = rankingColumn(ranking);
  const base: Column[] = [
    {
      key: "average",
      header: game === "tradle" ? "Avg guesses" : "Avg",
      title: game === "tradle" ? `Average guesses, ${TRADLE_X_RULE}` : "Average score out of 1,000",
      render: (e) => metric(formatDecimal(e.average), key === "average"),
    },
    { key: "winPercent", header: "Win %", title: "Wins out of competitive puzzles played", render: (e) => metric(formatPercent(e.winPercent), key === "winPercent") },
    { key: "played", header: "Played", render: (e) => formatInteger(e.played) },
    {
      key: "best",
      header: "Best",
      title: game === "tradle" ? "Fewest guesses in a solve (times reached)" : "Highest score (times reached)",
      render: (e) => bestText(e),
    },
    { key: "wins", header: "Wins", render: (e) => formatInteger(e.wins) },
    {
      key: "form",
      header: "Form",
      title: "Average of the last results against the period average",
      render: (e) => {
        const trend = formTrend(e, lower);
        return (
          <span className={`mc-form mc-form--${trend.tone}`}
            title={`Last ${e.form.results}: ${formatDecimal(e.form.recent)} (period ${formatDecimal(e.form.overall)})`}>
            {formatDecimal(e.form.recent)} <span aria-hidden="true">{trend.symbol}</span>
            <span className="mc-sr-only"> {trend.text}</span>
          </span>
        );
      },
    },
    {
      key: "streak",
      header: "Streak",
      title: "Current participation streak, as of today",
      render: (e) => (e.streak.current === undefined ? DASH : formatInteger(e.streak.current)),
    },
    { key: "longest", header: "Longest", title: "Longest participation streak in the period", render: (e) => formatInteger(e.streak.longest) },
  ];
  const notes = columnNotes(game);
  const withNotes = (cols: Column[]) => cols.map((c) => (notes[c.key] ? { ...c, note: notes[c.key], title: notes[c.key] } : c));
  if (game !== "tradle") return withNotes(base);
  return withNotes([
    ...base,
    { key: "solveRate", header: "Solve %", render: (e) => formatPercent(e.attempts?.solveRate) },
    { key: "failed", header: "Fails", render: (e) => formatInteger(e.attempts?.failed) },
    { key: "firstGuess", header: "1st-guess", title: "Solved on the first guess", render: (e) => formatInteger(e.attempts?.firstGuessSolves) },
    {
      key: "solveStreak",
      header: "Solve streak",
      title: "Current solve streak (a miss or a failure ends it), as of today; longest in the period",
      render: (e) =>
        e.attempts?.solveStreak ? `${e.attempts.solveStreak.current ?? DASH} / ${e.attempts.solveStreak.longest}` : DASH,
    },
  ]);
}

const MEDALS = {
  1: { name: "gold", face: "#f2c230", edge: "#a87a00", ribbon: ["#c8402f", "#e05a46"] },
  2: { name: "silver", face: "#cfd5db", edge: "#7d858d", ribbon: ["#2f63b3", "#4a7fd0"] },
  3: { name: "bronze", face: "#d48b4f", edge: "#8a4f21", ribbon: ["#2f8a5c", "#46a674"] },
} as const;

/** The backend's rank, as a gold, silver or bronze medal for ranks 1–3 (tied players share one). */
export function RankMark({ rank }: { rank?: number }): JSX.Element {
  if (rank === undefined) return <span className="mc-lb__norank">{DASH}</span>;
  const medal = rank <= 3 ? MEDALS[rank as 1 | 2 | 3] : undefined;
  if (!medal) return <span className="mc-lb__ranknum">{rank}</span>;
  return (
    <span className="mc-medal" title={`Rank ${rank} (${medal.name})`}>
      <svg viewBox="0 0 24 30" aria-hidden="true">
        <path d="M5 0h6l3 10H8z" fill={medal.ribbon[0]} />
        <path d="M13 0h6l-3 10h-6z" fill={medal.ribbon[1]} />
        <circle cx="12" cy="19.5" r="9.5" fill={medal.face} stroke={medal.edge} strokeWidth="1.6" />
        <text x="12" y="23.6" textAnchor="middle" fontSize="11.5" fontWeight="800" fill="#2a2108">{rank}</text>
      </svg>
      <span className="mc-sr-only">{rank}</span>
    </span>
  );
}

interface TableProps {
  board: Leaderboard;
  game: GameSlug;
  sort: { key: SortKey; dir: SortDir };
  onSort: (key: SortKey, dir: SortDir) => void;
  caption: string;
}

/**
 * One game's leaderboard: the ranked players, then (in the same table, so every column lines
 * up) the players who don't yet qualify, quieter. Sorting reorders each group on its own; the
 * rank column always shows the backend's rank, and choosing it restores the official order. The
 * ranking method's column heading is gold and its figures bold (D125).
 */
export function LeaderboardTable({ board, game, sort, onSort, caption }: TableProps): JSX.Element {
  const { ranked, ineligible } = splitLeaderboard(board);
  const ranking = appliedRanking(board);
  const rankingKey = rankingColumn(ranking);
  const cols = columns(game, ranking);
  const order = (entries: LeaderboardEntry[]) =>
    sort.key === "rank" && sort.dir === "asc" ? entries : sortEntries(entries, sort.key, sort.dir);
  const width = cols.length + 2;
  const header = (key: SortKey, label: string, className: string, title?: string, note?: string) => {
    const active = sort.key === key;
    const next: SortDir = active ? (sort.dir === "asc" ? "desc" : "asc") : defaultDirection(key, GAMES[game].lowerIsBetter);
    const noteId = note ? `mc-lb-${game}-${key}-note` : undefined;
    return (
      <th key={key} scope="col" className={className} data-ranking={key === rankingKey || undefined}
        aria-sort={active ? (sort.dir === "asc" ? "ascending" : "descending") : "none"} title={title}>
        <button type="button" className="mc-sort" data-active={active} onClick={() => onSort(key, next)}
          aria-describedby={noteId}>
          {label}
          <SortIcon dir={active ? sort.dir : undefined} />
        </button>
        {note && <span id={noteId} className="mc-sr-only">{note}</span>}
      </th>
    );
  };
  // The rank entry first: the method and its tiebreaker (D126; the footer keeps the qualification rule).
  const guide = [{ key: "rank", header: "Rank", note: explainRanking(ranking, game) }, ...cols.filter((c) => c.note)];
  const row = (entry: LeaderboardEntry, isRanked: boolean) => (
    <tr key={entry.player.slug} className={isRanked && entry.rank === 1 ? "mc-lb__first" : undefined}>
      <td className="mc-lb__rank">
        <RankMark rank={isRanked ? entry.rank : undefined} />
        {isRanked && entry.rank === 1 && <span className="mc-sr-only">, first place</span>}
      </td>
      <th scope="row" className="mc-lb__player">
        <Link className="mc-link" to={routes.player(entry.player.slug, game)}>
          {entry.player.name}
        </Link>
      </th>
      {cols.map((c) => (
        <td key={c.key} className="mc-num">
          {c.render(entry)}
        </td>
      ))}
    </tr>
  );
  return (
    <>
      <div className="mc-table-wrap">
        <table className={`mc-table mc-lb mc-lb--${game}`}>
          <caption className="mc-sr-only">{caption}, ranked by {rankingMetric(ranking, game)}</caption>
          <thead>
            <tr>
              {header("rank", "#", "mc-lb__rank", `Rank by ${rankingMetric(ranking, game)}`)}
              {header("player", "Player", "mc-lb__player")}
              {cols.map((c) => header(c.key, c.header, "mc-num", c.title, c.note))}
            </tr>
          </thead>
          <tbody>
            {ranked.length > 0 ? (
              order(ranked).map((e) => row(e, true))
            ) : (
              <tr>
                <td colSpan={width} className="mc-lb__note">Nobody has played enough to be ranked yet.</td>
              </tr>
            )}
          </tbody>
          {ineligible.length > 0 && (
            <tbody className="mc-lb__unranked">
              <tr className="mc-lb__divider">
                <th scope="colgroup" colSpan={width}>
                  <span>Not yet ranked</span>
                </th>
              </tr>
              {order(ineligible).map((e) => row(e, false))}
            </tbody>
          )}
        </table>
      </div>
      {guide.length > 0 && (
        <details className="mc-lb-guide">
          <summary>About these columns</summary>
          <dl>
            {guide.map((c) => (
              <div key={c.key}>
                <dt>{c.header}</dt>
                <dd>{c.note}</dd>
              </div>
            ))}
          </dl>
        </details>
      )}
    </>
  );
}

// --- Overview snapshot ----------------------------------------------------------------------

/**
 * The Overview's leaderboard (D110, D111): a compact, data-first list, the top five by the
 * visitor's ranking method (D125), small medals for ranks 1 to 3 and plain numbers after (tied
 * ranks share one), the first place in gold on a faint tint, the ranking figure (win % or the
 * average) right-aligned under a heading that names it. The qualification rule is in the table's
 * caption for screen readers (the Leaderboards page shows it).
 */
export function LeaderboardSnapshot({ board, game }: { board: Leaderboard; game: GameSlug }): JSX.Element {
  const { ranked } = splitLeaderboard(board);
  const ranking = appliedRanking(board);
  const winRate = ranking === "win-rate";
  return (
    <div className="mc-board">
      {ranked.length > 0 ? (
        <table className="mc-table mc-rows">
          <caption className="mc-sr-only">Top {GAMES[game].name} players by {rankingMetric(ranking, game)}. {describeEligibility(board.rule)}</caption>
          <thead>
            <tr>
              <th scope="col" className="mc-rows__rank">
                <span aria-hidden="true">#</span>
                <span className="mc-sr-only">Rank</span>
              </th>
              <th scope="col">Player</th>
              <th scope="col" className="mc-num">{winRate ? "Win %" : game === "tradle" ? "Avg. guesses" : "Avg. score"}</th>
            </tr>
          </thead>
          <tbody>
            {ranked.slice(0, 5).map((entry) => (
              <tr key={entry.player.slug} className={entry.rank === 1 ? "mc-rows__first" : undefined}>
                <td className="mc-rows__rank">
                  <RankMark rank={entry.rank} />
                  {entry.rank === 1 && <span className="mc-sr-only">, first place</span>}
                </td>
                <th scope="row">
                  <Link className="mc-rows__link" to={routes.player(entry.player.slug, game)}>
                    {entry.player.name}
                  </Link>
                </th>
                <td className="mc-num mc-rows__figure">{winRate ? formatPercent(entry.winPercent) : formatDecimal(entry.average)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      ) : (
        <p className="mc-board__empty">Nobody ranked yet in this period. {describeEligibility(board.rule)}</p>
      )}
    </div>
  );
}

// --- Streaks --------------------------------------------------------------------------------

export function StreakList({ board, game }: { board: Leaderboard; game: GameSlug }): JSX.Element {
  const entries = sortEntries(board.players, "streak", "desc").filter((e) => (e.streak.current ?? 0) > 0);
  if (entries.length === 0) return <p className="mc-board__empty">No current streaks. Play today or yesterday to start one.</p>;
  return (
    <div className="mc-board">
      <table className="mc-table mc-rows">
        <caption className="mc-sr-only">Current {GAMES[game].name} streaks, as of today</caption>
        <thead>
          <tr>
            <th scope="col">Player</th>
            <th scope="col" className="mc-num">Current</th>
            <th scope="col" className="mc-num" title="Longest ever">Best</th>
          </tr>
        </thead>
        <tbody>
          {entries.slice(0, 6).map((entry, i) => (
            <tr key={entry.player.slug} className={i === 0 ? "mc-rows__lead" : undefined}>
              <th scope="row">
                <Link className="mc-rows__link" to={routes.player(entry.player.slug, game)}>
                  {entry.player.name}
                </Link>
              </th>
              <td className="mc-num mc-rows__figure">
                {(entry.streak.current ?? 0) >= 7 && <FlameIcon className="mc-rows__flame" />}
                {formatInteger(entry.streak.current)}<span className="mc-rows__unit"> d</span>
              </td>
              <td className="mc-num mc-rows__quiet">
                {formatInteger(entry.streak.longest)}<span className="mc-rows__unit"> d</span>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
