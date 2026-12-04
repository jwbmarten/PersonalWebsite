// Leaderboards, the Overview's snapshot and the streaks list. Ranks, eligibility, averages,
// form and streaks are the API's; sorting by a column only reorders the rows on screen.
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

function averageText(entry: LeaderboardEntry): string {
  return formatDecimal(entry.average);
}

function formArrow(entry: LeaderboardEntry, lowerIsBetter: boolean): { symbol: string; text: string } {
  const diff = entry.form.recent - entry.form.overall;
  if (Math.abs(diff) < 0.05) return { symbol: "→", text: "steady" };
  const better = lowerIsBetter ? diff < 0 : diff > 0;
  return better ? { symbol: "▲", text: "improving" } : { symbol: "▼", text: "declining" };
}

// --- Full table -----------------------------------------------------------------------------

interface Column {
  key: SortKey;
  header: string;
  title?: string;
  numeric?: boolean;
  render: (entry: LeaderboardEntry) => ReactNode;
}

function columns(game: GameSlug): Column[] {
  const lower = GAMES[game].lowerIsBetter;
  const base: Column[] = [
    { key: "played", header: "Played", numeric: true, render: (e) => formatInteger(e.played) },
    {
      key: "average",
      header: game === "tradle" ? "Avg guesses" : "Avg",
      title: game === "tradle" ? `Average guesses, ${TRADLE_X_RULE}` : "Average score out of 1,000",
      numeric: true,
      render: (e) => <strong>{averageText(e)}</strong>,
    },
    {
      key: "best",
      header: "Best",
      title: game === "tradle" ? "Fewest guesses in a solve (times reached)" : "Highest score (times reached)",
      numeric: true,
      render: (e) => bestText(e),
    },
    { key: "wins", header: "Wins", numeric: true, render: (e) => formatInteger(e.wins) },
    {
      key: "winPercent",
      header: "Win %",
      title: "Wins out of competitive puzzles played",
      numeric: true,
      render: (e) => formatPercent(e.winPercent),
    },
    {
      key: "form",
      header: "Form",
      title: `Average of the last results against the period average`,
      numeric: true,
      render: (e) => {
        const arrow = formArrow(e, lower);
        return (
          <span title={`Last ${e.form.results}: ${formatDecimal(e.form.recent)} (period ${formatDecimal(e.form.overall)})`}>
            {formatDecimal(e.form.recent)} <span aria-hidden="true">{arrow.symbol}</span>
            <span className="mc-sr-only"> {arrow.text}</span>
          </span>
        );
      },
    },
    {
      key: "streak",
      header: "Streak",
      title: "Current participation streak, as of today",
      numeric: true,
      render: (e) => (e.streak.current === undefined ? DASH : formatInteger(e.streak.current)),
    },
    {
      key: "longest",
      header: "Longest",
      title: "Longest participation streak in the period",
      numeric: true,
      render: (e) => formatInteger(e.streak.longest),
    },
  ];
  if (game !== "tradle") return base;
  return [
    ...base,
    { key: "solveRate", header: "Solve %", numeric: true, render: (e) => formatPercent(e.attempts?.solveRate) },
    { key: "failed", header: "Fails", numeric: true, render: (e) => formatInteger(e.attempts?.failed) },
    { key: "firstGuess", header: "1st-guess", title: "Solved on the first guess", numeric: true, render: (e) => formatInteger(e.attempts?.firstGuessSolves) },
    {
      key: "solveStreak",
      header: "Solve streak",
      title: "Current solve streak (a miss or a failure ends it), as of today; longest in the period",
      numeric: true,
      render: (e) =>
        e.attempts?.solveStreak
          ? `${e.attempts.solveStreak.current ?? DASH} / ${e.attempts.solveStreak.longest}`
          : DASH,
    },
  ];
}

interface TableProps {
  board: Leaderboard;
  game: GameSlug;
  sort: { key: SortKey; dir: SortDir };
  onSort: (key: SortKey, dir: SortDir) => void;
  caption: string;
}

function EntriesTable({
  entries,
  game,
  sort,
  onSort,
  caption,
  ranked,
}: Omit<TableProps, "board"> & { entries: LeaderboardEntry[]; ranked: boolean }): JSX.Element {
  const cols = columns(game);
  const sorted = sort.key === "rank" && sort.dir === "asc" ? entries : sortEntries(entries, sort.key, sort.dir);
  const header = (key: SortKey, label: string, title?: string, numeric?: boolean) => {
    const active = sort.key === key;
    const next: SortDir = active ? (sort.dir === "asc" ? "desc" : "asc") : defaultDirection(key, GAMES[game].lowerIsBetter);
    return (
      <th key={key} scope="col" className={numeric ? "mc-num" : ""}
        aria-sort={active ? (sort.dir === "asc" ? "ascending" : "descending") : "none"} title={title}>
        <button type="button" className="mc-sort" data-active={active} onClick={() => onSort(key, next)}>
          {label}
          <SortIcon dir={active ? sort.dir : undefined} />
        </button>
      </th>
    );
  };
  return (
    <div className="mc-table-wrap">
      <table className="mc-table mc-table--striped">
        <caption className="mc-sr-only">{caption}</caption>
        <thead>
          <tr>
            {ranked ? header("rank", "#", "Rank by average", true) : <th scope="col" className="mc-num">#</th>}
            {header("player", "Player")}
            {cols.map((c) => header(c.key, c.header, c.title, c.numeric))}
          </tr>
        </thead>
        <tbody>
          {sorted.map((entry) => (
            <tr key={entry.player.slug}>
              <td className="mc-num font-bold">{entry.rank ?? DASH}</td>
              <th scope="row" className="mc-sticky">
                <Link className="mc-link" to={routes.player(entry.player.slug, game)}>
                  {entry.player.name}
                </Link>
              </th>
              {cols.map((c) => (
                <td key={c.key} className={c.numeric ? "mc-num" : ""}>
                  {c.render(entry)}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** Ranked players, then the players who don't yet qualify, with the rule as applied. */
export function LeaderboardTable({ board, game, sort, onSort, caption }: TableProps): JSX.Element {
  const { ranked, ineligible } = splitLeaderboard(board);
  return (
    <div className="flex flex-col gap-4">
      {ranked.length > 0 ? (
        <EntriesTable entries={ranked} game={game} sort={sort} onSort={onSort} caption={caption} ranked />
      ) : (
        <p className="m-0 px-3 pt-3 text-sm">Nobody has played enough puzzles in this period to be ranked yet.</p>
      )}
      {ineligible.length > 0 && (
        <div className="flex flex-col gap-2">
          <h3 className="mc-display m-0 px-3 text-lg">Not yet ranked</h3>
          <EntriesTable entries={ineligible} game={game} sort={sort} onSort={onSort}
            caption={`Players not yet ranked: ${caption}`} ranked={false} />
        </div>
      )}
      <p className="m-0 px-3 pb-3 text-sm">{describeEligibility(board.rule, board.available, board.minPlayed)}</p>
    </div>
  );
}

// --- Overview snapshot ----------------------------------------------------------------------

export function LeaderboardSnapshot({ board, game }: { board: Leaderboard; game: GameSlug }): JSX.Element {
  const { ranked, ineligible } = splitLeaderboard(board);
  const unit = game === "tradle" ? "guesses" : "avg";
  return (
    <div className="flex flex-col gap-2">
      <table className="mc-table mc-table--compact">
        <caption className="mc-sr-only">Top {GAMES[game].name} players by average</caption>
        <tbody>
          {ranked.slice(0, 5).map((entry) => (
            <tr key={entry.player.slug}>
              <td className="mc-num w-6 text-sm font-semibold opacity-70">{entry.rank}</td>
              <th scope="row" className="text-[1.02rem]">
                <Link className="mc-link" to={routes.player(entry.player.slug, game)}>
                  {entry.player.name}
                </Link>
              </th>
              <td className="mc-num">
                <strong className="text-lg">{formatDecimal(entry.average)}</strong>{" "}
                <span className="inline-block w-12 text-left text-xs opacity-65">{unit}</span>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      {ranked.length === 0 && <p className="m-0 text-sm">Nobody ranked yet in this period.</p>}
      <p className="m-0 text-xs opacity-70">
        {ineligible.length > 0 ? `${ineligible.length} not yet ranked (fewer than ${board.minPlayed} played). ` : ""}
        <Link className="mc-link" to={routes.leaderboards(game)}>
          Full leaderboard
        </Link>
      </p>
    </div>
  );
}

// --- Streaks --------------------------------------------------------------------------------

export function StreakList({ board, game }: { board: Leaderboard; game: GameSlug }): JSX.Element {
  const entries = sortEntries(board.players, "streak", "desc").filter((e) => (e.streak.current ?? 0) > 0);
  if (entries.length === 0) return <p className="m-0 text-sm">No current streaks. Play today or yesterday to start one.</p>;
  return (
    <table className="mc-table mc-table--compact">
      <caption className="mc-sr-only">Current {GAMES[game].name} streaks, as of today</caption>
      <thead>
        <tr>
          <th scope="col">Player</th>
          <th scope="col" className="mc-num">Current</th>
          <th scope="col" className="mc-num" title="Longest ever">Best</th>
          {game === "tradle" && <th scope="col" className="mc-num" title="Current solve streak">Solves</th>}
        </tr>
      </thead>
      <tbody>
        {entries.slice(0, 6).map((entry) => (
          <tr key={entry.player.slug}>
            <th scope="row" className="text-[1.02rem]">
              <Link className="mc-link" to={routes.player(entry.player.slug, game)}>
                {entry.player.name}
              </Link>
            </th>
            <td className="mc-num">
              <span className="inline-flex items-center gap-1 text-lg font-bold">
                {(entry.streak.current ?? 0) >= 7 && <FlameIcon className="h-4 w-4 text-[var(--color-vermilion-400)]" />}
                {formatInteger(entry.streak.current)} d
              </span>
            </td>
            <td className="mc-num text-sm opacity-70">{formatInteger(entry.streak.longest)} d</td>
            {game === "tradle" && <td className="mc-num">{formatInteger(entry.attempts?.solveStreak?.current)}</td>}
          </tr>
        ))}
      </tbody>
    </table>
  );
}
