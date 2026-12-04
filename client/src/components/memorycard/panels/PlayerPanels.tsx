// A player's pages: per-game all-time cards, personal records and GitHub-style calendars.
import type { JSX } from "react";
import { Link } from "react-router-dom";
import {
  DASH,
  formatDecimal,
  formatInteger,
  formatMediumDate,
  formatPercent,
  formatResult,
  formatShortDate,
  plural,
} from "../../../lib/memorycard/format";
import { GAMES } from "../../../lib/memorycard/games";
import { routes } from "../../../lib/memorycard/routes";
import { calendarWeeks, performanceLevel, type CalendarCell } from "../../../lib/memorycard/transform";
import type { GameSlug, History, LeaderboardEntry, Records } from "../../../lib/memorycard/types";
import { Stat } from "./Charts";

export function GameCard({ entry, game, available }: { entry: LeaderboardEntry | undefined; game: GameSlug; available: number }): JSX.Element {
  if (!entry) return <p className="m-0 text-sm">No public {GAMES[game].name} results yet.</p>;
  const tradle = game === "tradle";
  return (
    <dl className="m-0 grid grid-cols-2 gap-x-3 gap-y-3 sm:grid-cols-3">
      <Stat label="Played" value={formatInteger(entry.played)} note={`of ${available} puzzles`} />
      <Stat label={tradle ? "Avg guesses" : "Avg score"} value={formatDecimal(entry.average)}
        note={entry.rank ? `Rank ${entry.rank}` : "Not yet ranked"} />
      <Stat label={tradle ? "Fewest guesses" : "Best"} value={entry.best ? formatInteger(entry.best.value) : DASH}
        note={entry.best && entry.best.count > 1 ? `${entry.best.count} times` : undefined} />
      <Stat label="Wins" value={formatInteger(entry.wins)} note={entry.winPercent === undefined ? "No contests" : `${formatPercent(entry.winPercent)} of ${entry.competitivePlayed}`} />
      <Stat label="Current streak" value={entry.streak.current === undefined ? DASH : plural(entry.streak.current, "day")}
        note={`Longest ${plural(entry.streak.longest, "day")}`} />
      {tradle && entry.attempts ? (
        <Stat label="Solve streak" value={plural(entry.attempts.solveStreak?.current ?? 0, "solve")}
          note={`Longest ${entry.attempts.solveStreak?.longest ?? 0} · ${formatPercent(entry.attempts.solveRate)} solved`} />
      ) : (
        <Stat label="Recent form" value={formatDecimal(entry.form.recent)} note={`Last ${entry.form.results} results`} />
      )}
    </dl>
  );
}

export function RecordsList({ records, game, showPlayer }: { records: Records; game: GameSlug; showPlayer: boolean }): JSX.Element {
  const unit = game === "tradle" ? "guesses" : "points";
  return (
    <div className="grid gap-5 [grid-template-columns:repeat(auto-fit,minmax(min(100%,19rem),1fr))]">
      <div>
        <h3 className="mc-label m-0 mb-1">{showPlayer ? "Best results" : "Personal bests"}</h3>
        {records.topResults.length === 0 ? (
          <p className="m-0 text-sm">{game === "tradle" ? "No solves yet." : "No results yet."}</p>
        ) : (
          <div className="mc-table-wrap">
          <table className="mc-table mc-table--compact">
            <caption className="mc-sr-only">Best {GAMES[game].name} results</caption>
            <tbody>
              {records.topResults.map((r) => (
                <tr key={`${r.player.slug}-${r.puzzleKey}`}>
                  <td className="mc-num font-bold">{formatResult(r)}</td>
                  {showPlayer && (
                    <th scope="row">
                      <Link className="mc-link" to={routes.player(r.player.slug, game)}>{r.player.name}</Link>
                    </th>
                  )}
                  <td>
                    {r.puzzleDate ? (
                      <Link className="mc-link" to={routes.overview(r.puzzleDate)}>{formatMediumDate(r.puzzleDate)}</Link>
                    ) : (
                      `#${r.puzzleKey}`
                    )}
                  </td>
                  <td className="text-xs opacity-75">{r.winner ? "Won" : `#${r.rank} of ${r.participants}`}</td>
                </tr>
              ))}
            </tbody>
          </table>
          </div>
        )}
      </div>
      <div>
        <h3 className="mc-label m-0 mb-1">{showPlayer ? "Biggest winning margins" : "Biggest wins"}</h3>
        {records.biggestMargins.length === 0 ? (
          <p className="m-0 text-sm">No outright wins yet.</p>
        ) : (
          <div className="mc-table-wrap">
          <table className="mc-table mc-table--compact">
            <caption className="mc-sr-only">Biggest {GAMES[game].name} winning margins</caption>
            <tbody>
              {records.biggestMargins.map((m) => (
                <tr key={m.puzzleKey}>
                  <td className="mc-num font-bold">+{formatInteger(m.margin)} <span className="text-xs font-medium opacity-70">{unit}</span></td>
                  {showPlayer && (
                    <th scope="row">
                      <Link className="mc-link" to={routes.player(m.winner.slug, game)}>{m.winner.name}</Link>
                    </th>
                  )}
                  <td>
                    {m.puzzleDate ? (
                      <Link className="mc-link" to={routes.overview(m.puzzleDate)}>{formatMediumDate(m.puzzleDate)}</Link>
                    ) : (
                      `#${m.puzzleKey}`
                    )}
                  </td>
                  <td className="text-xs opacity-75">{m.participants} players</td>
                </tr>
              ))}
            </tbody>
          </table>
          </div>
        )}
      </div>
    </div>
  );
}

// --- Calendars ------------------------------------------------------------------------------

const LEVEL_TEXT = ["failed", "low", "fair", "good", "excellent"];

function cellTitle(cell: CalendarCell, game: GameSlug): string {
  if (cell.outside) return "";
  if (!cell.point) return `${formatShortDate(cell.date)}: not played`;
  const p = cell.point;
  return `${formatShortDate(cell.date)}: ${formatResult(p)}${game === "tradle" ? "" : " points"}${p.winner ? ", won" : ""}`;
}

/**
 * GitHub-style calendars from a player's history: participation (played or not) and performance
 * (a level from the game's own scale). Days outside the window are blank, never "missed".
 */
export function PlayerCalendar({ history, game, from, to, kind }: {
  history: History;
  game: GameSlug;
  from: string;
  to: string;
  kind: "participation" | "performance";
}): JSX.Element {
  const weeks = calendarWeeks(history.points, from, to);
  const played = history.points.length;
  const wins = history.points.filter((p) => p.winner).length;
  return (
    <div className="flex flex-col gap-2">
      <div className="mc-table-wrap pb-1">
        <div className="mc-cal" role="img"
          aria-label={kind === "participation"
            ? `${history.player.name} played ${GAMES[game].name} on ${played} days between ${formatMediumDate(from)} and ${formatMediumDate(to)}.`
            : `${history.player.name}'s ${GAMES[game].name} results by day; ${wins} wins. The data table under the history chart lists every result.`}>
          {weeks.flat().map((cell) => (
            <span key={cell.date} data-outside={cell.outside}
              data-level={cell.point ? (kind === "participation" ? "played" : String(performanceLevel(cell.point))) : undefined}
              data-win={kind === "performance" && cell.point?.winner ? "true" : undefined}
              title={cellTitle(cell, game)} />
          ))}
        </div>
      </div>
      <p className="m-0 flex flex-wrap items-center gap-x-3 gap-y-1 text-xs opacity-80">
        {kind === "participation" ? (
          <>
            <span><span className="mc-swatch mr-1" style={{ background: "var(--mc-maptap-line)" }} />Played</span>
            <span><span className="mc-swatch mr-1" style={{ background: "rgb(245 233 206 / 0.08)" }} />Not played</span>
            <span>{plural(played, "day")} played</span>
          </>
        ) : (
          <>
            {game === "tradle" && <span><span className="mc-swatch mr-1" style={{ background: "var(--mc-failed)" }} />X</span>}
            {[1, 2, 3, 4].map((level) => (
              <span key={level}>
                <span className="mc-swatch mr-1" style={{ background: ["", "#5b7d63", "#4a9a6f", "#4fb287", "#a8e4bd"][level] }} />
                {LEVEL_TEXT[level]}
              </span>
            ))}
            <span><span className="mc-swatch mr-1" style={{ outline: "2px solid var(--color-sun-300)", outlineOffset: "-2px" }} />Won</span>
          </>
        )}
      </p>
    </div>
  );
}
