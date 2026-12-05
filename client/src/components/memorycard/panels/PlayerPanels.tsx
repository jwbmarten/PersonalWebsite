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
import type { GameSlug, History, LeaderboardEntry, Player, Records } from "../../../lib/memorycard/types";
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
 * The records tables' columns: figure, date (with the player on Analysis), then rank or players.
 * Both lists share fixed widths, so figures, dates and counts line up down and across them.
 */
function RecordColumns(): JSX.Element {
  return (
    <colgroup>
      <col className="mc-records__col-value" />
      <col />
      <col className="mc-records__col-meta" />
    </colgroup>
  );
}

/** A value's unit: small and muted, in a slot of its own so the figures stay aligned. */
function RecordUnit({ unit }: { unit: string }): JSX.Element {
  return <span className="mc-records__unit">{unit}</span>;
}

/** One record's row: the figure, who (when listed) and when, then its context. */
function RecordRow({ value, unit, player, date, puzzleKey, meta, game }: {
  value: string;
  unit: string;
  player?: Player;
  date?: string;
  puzzleKey: string;
  meta: string;
  game: GameSlug;
}): JSX.Element {
  const when = date ? <Link className="mc-link" to={routes.overview(date)}>{formatMediumDate(date)}</Link> : `#${puzzleKey}`;
  return (
    <tr>
      <td className="mc-num mc-records__value"><strong>{value}</strong><RecordUnit unit={unit} /></td>
      {player ? (
        // The player and the date: side by side in two aligned columns when the list is wide
        // enough, the date under the name when it is not.
        <th scope="row" className="mc-records__entry">
          <span className="mc-records__entry-grid">
            <span className="mc-records__who">
              <Link className="mc-link" to={routes.player(player.slug, game)}>{player.name}</Link>
            </span>
            <span className="mc-records__when">{when}</span>
          </span>
        </th>
      ) : (
        <td className="mc-records__date">{when}</td>
      )}
      <td className="mc-records__meta">{meta}</td>
    </tr>
  );
}

/**
 * Best results and biggest winning margins (Analysis, with players) or a player's personal
 * bests and biggest wins (Players): ruled rows and fixed, shared columns. The two lists sit side
 * by side only when each has room, and stack otherwise.
 */
export function RecordsList({ records, game, showPlayer, limit }: {
  records: Records;
  game: GameSlug;
  showPlayer: boolean;
  /** Show only the first n of each list, in the API's order (Analysis shows three). */
  limit?: number;
}): JSX.Element {
  const unit = game === "tradle" ? "guesses" : "points";
  const topResults = records.topResults.slice(0, limit);
  const biggestMargins = records.biggestMargins.slice(0, limit);
  return (
    <div className={`mc-records mc-records--${game}${showPlayer ? " mc-records--players" : ""}`}>
      <div className="mc-records__list">
        <h3 className="mc-label m-0 mb-1">{showPlayer ? "Best results" : "Personal bests"}</h3>
        {topResults.length === 0 ? (
          <p className="m-0 text-sm">{game === "tradle" ? "No solves yet." : "No results yet."}</p>
        ) : (
          <table className="mc-table mc-table--compact">
            <caption className="mc-sr-only">Best {GAMES[game].name} results</caption>
            <RecordColumns />
            <tbody>
              {topResults.map((r) => (
                <RecordRow key={`${r.player.slug}-${r.puzzleKey}`} value={formatResult(r)} unit={unit} game={game}
                  player={showPlayer ? r.player : undefined} date={r.puzzleDate} puzzleKey={r.puzzleKey}
                  meta={r.winner ? "Won" : `#${r.rank} of ${r.participants}`} />
              ))}
            </tbody>
          </table>
        )}
      </div>
      <div className="mc-records__list">
        <h3 className="mc-label m-0 mb-1">{showPlayer ? "Biggest winning margins" : "Biggest wins"}</h3>
        {biggestMargins.length === 0 ? (
          <p className="m-0 text-sm">No outright wins yet.</p>
        ) : (
          <table className="mc-table mc-table--compact">
            <caption className="mc-sr-only">Biggest {GAMES[game].name} winning margins</caption>
            <RecordColumns />
            <tbody>
              {biggestMargins.map((m) => (
                <RecordRow key={m.puzzleKey} value={`+${formatInteger(m.margin)}`} unit={unit} game={game}
                  player={showPlayer ? m.winner : undefined} date={m.puzzleDate} puzzleKey={m.puzzleKey}
                  meta={`${m.participants} players`} />
              ))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}

// --- Calendars ------------------------------------------------------------------------------

const LEVEL_TEXT = ["failed", "low", "fair", "good", "excellent"];

function cellTitle(cell: CalendarCell, game: GameSlug): string {
  if (cell.outside) return "";
  if (cell.uncollected) return `${formatShortDate(cell.date)}: before the earliest public result`;
  if (!cell.point) return `${formatShortDate(cell.date)}: no result`;
  const p = cell.point;
  return `${formatShortDate(cell.date)}: ${formatResult(p)}${game === "tradle" ? "" : " points"}${p.winner ? ", won" : ""}`;
}

// Weekday labels on alternate rows, as GitHub does (weeks run Sunday to Saturday).
const WEEKDAY_LABELS: Array<[row: number, label: string]> = [[1, "Mon"], [3, "Wed"], [5, "Fri"]];

/**
 * GitHub-style calendars from a player's history: participation (played or not) and performance
 * (a level from the game's own scale), with month and weekday labels. Days outside the window
 * are blank. Days before `collectedFrom` (the earliest public result of anyone for the game:
 * the only coverage known, not a confirmed start of collection) are hatched, never "missed";
 * later days without a result say "no result", not that the player missed it. On narrow
 * screens the calendar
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
  const records = collectedFrom && collectedFrom > from ? ` The earliest public ${GAMES[game].name} result is from ${formatMediumDate(collectedFrom)}.` : "";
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
            <span><span className="mc-swatch mr-1" style={{ background: "rgb(245 233 206 / 0.08)" }} />No result</span>
            {hasUncollected && <span><span className="mc-swatch mc-swatch--nodata mr-1" />Before earliest result</span>}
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
            {hasUncollected && <span><span className="mc-swatch mc-swatch--nodata mr-1" />Before earliest result</span>}
          </>
        )}
      </p>
    </div>
  );
}
