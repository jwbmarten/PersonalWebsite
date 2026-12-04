// A player's pages: per-game all-time cards, personal records and GitHub-style calendars.
import { useLayoutEffect, useRef, type CSSProperties, type JSX } from "react";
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
import { formatCalendarDate } from "../../../lib/dates";
import { GAMES } from "../../../lib/memorycard/games";
import { routes } from "../../../lib/memorycard/routes";
import { calendarMonths, calendarWeeks, performanceLevel, type CalendarCell } from "../../../lib/memorycard/transform";
import type { GameSlug, History, LeaderboardEntry, Records } from "../../../lib/memorycard/types";
import { Stat } from "./Charts";

export function GameCard({ entry, game, available }: { entry: LeaderboardEntry | undefined; game: GameSlug; available: number }): JSX.Element {
  if (!entry) return <p className="m-0 text-sm">No public {GAMES[game].name} results yet.</p>;
  const tradle = game === "tradle";
  return (
    <dl className="m-0 grid grid-cols-2 gap-x-3 gap-y-3 sm:grid-cols-3">
      <Stat label={tradle ? "Avg guesses" : "Avg score"} value={formatDecimal(entry.average)} emphasis
        note={entry.rank ? `Rank ${entry.rank}` : "Not yet ranked"} />
      <Stat label="Played" value={formatInteger(entry.played)} note={`of ${available} puzzles`} />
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

/**
 * The records tables' columns: value, (player,) date, then rank or players. Both lists share
 * them, so on a profile (fixed widths there) values, dates and counts line up across the lists.
 */
function RecordColumns({ showPlayer }: { showPlayer: boolean }): JSX.Element {
  return (
    <colgroup>
      <col className="mc-records__col-value" />
      {showPlayer && <col />}
      <col className="mc-records__col-date" />
      <col className="mc-records__col-meta" />
    </colgroup>
  );
}

/** A value's unit: small and muted, in a slot of its own so the figures stay aligned. */
function RecordUnit({ unit }: { unit: string }): JSX.Element {
  return <span className="mc-records__unit">{unit}</span>;
}

export function RecordsList({ records, game, showPlayer, roomy = false }: {
  records: Records;
  game: GameSlug;
  showPlayer: boolean;
  /** Ruled rows and slightly larger text (the player profile). */
  roomy?: boolean;
}): JSX.Element {
  const unit = game === "tradle" ? "guesses" : "points";
  return (
    <div className={`grid gap-5 [grid-template-columns:repeat(auto-fit,minmax(min(100%,19rem),1fr))] ${roomy ? `mc-records mc-records--${game}` : ""}`}>
      <div>
        <h3 className="mc-label m-0 mb-1">{showPlayer ? "Best results" : "Personal bests"}</h3>
        {records.topResults.length === 0 ? (
          <p className="m-0 text-sm">{game === "tradle" ? "No solves yet." : "No results yet."}</p>
        ) : (
          <div className="mc-table-wrap">
          <table className="mc-table mc-table--compact">
            <caption className="mc-sr-only">Best {GAMES[game].name} results</caption>
            <RecordColumns showPlayer={showPlayer} />
            <tbody>
              {records.topResults.map((r) => (
                <tr key={`${r.player.slug}-${r.puzzleKey}`}>
                  <td className="mc-num mc-records__value"><strong>{formatResult(r)}</strong><RecordUnit unit={unit} /></td>
                  {showPlayer && (
                    <th scope="row">
                      <Link className="mc-link" to={routes.player(r.player.slug, game)}>{r.player.name}</Link>
                    </th>
                  )}
                  <td className="mc-records__date">
                    {r.puzzleDate ? (
                      <Link className="mc-link" to={routes.overview(r.puzzleDate)}>{formatMediumDate(r.puzzleDate)}</Link>
                    ) : (
                      `#${r.puzzleKey}`
                    )}
                  </td>
                  <td className="mc-records__meta text-xs opacity-75">{r.winner ? "Won" : `#${r.rank} of ${r.participants}`}</td>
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
            <RecordColumns showPlayer={showPlayer} />
            <tbody>
              {records.biggestMargins.map((m) => (
                <tr key={m.puzzleKey}>
                  <td className="mc-num mc-records__value"><strong>+{formatInteger(m.margin)}</strong><RecordUnit unit={unit} /></td>
                  {showPlayer && (
                    <th scope="row">
                      <Link className="mc-link" to={routes.player(m.winner.slug, game)}>{m.winner.name}</Link>
                    </th>
                  )}
                  <td className="mc-records__date">
                    {m.puzzleDate ? (
                      <Link className="mc-link" to={routes.overview(m.puzzleDate)}>{formatMediumDate(m.puzzleDate)}</Link>
                    ) : (
                      `#${m.puzzleKey}`
                    )}
                  </td>
                  <td className="mc-records__meta text-xs opacity-75">{m.participants} players</td>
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
  if (cell.uncollected) return `${formatShortDate(cell.date)}: before records began`;
  if (!cell.point) return `${formatShortDate(cell.date)}: not played`;
  const p = cell.point;
  return `${formatShortDate(cell.date)}: ${formatResult(p)}${game === "tradle" ? "" : " points"}${p.winner ? ", won" : ""}`;
}

// Weekday labels on alternate rows, as GitHub does (weeks run Sunday to Saturday).
const WEEKDAY_LABELS: Array<[row: number, label: string]> = [[1, "Mon"], [3, "Wed"], [5, "Fri"]];

/**
 * GitHub-style calendars from a player's history: participation (played or not) and performance
 * (a level from the game's own scale), with month and weekday labels. Days outside the window
 * are blank and days before the known collection period (`collectedFrom`, the first public
 * result of anyone) are hatched as "no data", never "missed". On narrow screens the calendar
 * scrolls sideways, opening on the most recent weeks, with the weekday labels pinned.
 */
export function PlayerCalendar({ history, game, from, to, kind, collectedFrom }: {
  history: History;
  game: GameSlug;
  from: string;
  to: string;
  kind: "participation" | "performance";
  collectedFrom?: string;
}): JSX.Element {
  const weeks = calendarWeeks(history.points, from, to, collectedFrom);
  const months = calendarMonths(weeks);
  const hasUncollected = weeks.some((w) => w.some((c) => c.uncollected));
  const played = history.points.length;
  const wins = history.points.filter((p) => p.winner).length;
  const scroller = useRef<HTMLDivElement>(null);
  useLayoutEffect(() => {
    const el = scroller.current;
    if (el) el.scrollLeft = el.scrollWidth;
  }, [weeks.length]);
  const records = collectedFrom && collectedFrom > from ? ` Records begin ${formatMediumDate(collectedFrom)}.` : "";
  return (
    <div className="flex flex-col gap-2">
      <div className="mc-table-wrap pb-1" ref={scroller}>
        <div className="mc-cal" role="img" style={{ "--weeks": weeks.length } as CSSProperties}
          aria-label={(kind === "participation"
            ? `${history.player.name} played ${GAMES[game].name} on ${played} days between ${formatMediumDate(from)} and ${formatMediumDate(to)}.`
            : `${history.player.name}'s ${GAMES[game].name} results by day; ${wins} wins. The data table under the history chart lists every result.`) + records}>
          {months.map((m) => (
            // A month starting in the last two weeks ends its label at the calendar's edge
            // (extending left, over weeks without a label) instead of running past it.
            <span key={m.month} className={`mc-cal__month${weeks.length - m.week <= 2 ? " mc-cal__month--end" : ""}`}
              style={{ gridColumn: weeks.length - m.week <= 2 ? `${m.week + 2} / -1` : m.week + 2 }}>
              {formatCalendarDate(`${m.month}-01`, { month: "short" }, "en-US")}
            </span>
          ))}
          {WEEKDAY_LABELS.map(([row, label]) => (
            <span key={label} className="mc-cal__weekday" style={{ gridRow: row + 2 }}>{label}</span>
          ))}
          {weeks.map((week, w) =>
            week.map((cell, d) => (
              <span key={cell.date} className="mc-cal__day" style={{ gridColumn: w + 2, gridRow: d + 2 }}
                data-outside={cell.outside} data-uncollected={cell.uncollected || undefined}
                data-level={cell.point ? (kind === "participation" ? "played" : String(performanceLevel(cell.point))) : undefined}
                data-win={kind === "performance" && cell.point?.winner ? "true" : undefined}
                title={cellTitle(cell, game)} />
            )),
          )}
        </div>
      </div>
      <p className="m-0 flex flex-wrap items-center gap-x-3 gap-y-1 text-xs opacity-80">
        {kind === "participation" ? (
          <>
            <span><span className="mc-swatch mr-1" style={{ background: "var(--mc-maptap-line)" }} />Played</span>
            <span><span className="mc-swatch mr-1" style={{ background: "rgb(245 233 206 / 0.08)" }} />Not played</span>
            {hasUncollected && <span><span className="mc-swatch mc-swatch--nodata mr-1" />No data yet</span>}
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
            {hasUncollected && <span><span className="mc-swatch mc-swatch--nodata mr-1" />No data yet</span>}
          </>
        )}
      </p>
    </div>
  );
}
