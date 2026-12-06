// A player's pages: per-game all-time cards, personal records and GitHub-style calendars.
import { useLayoutEffect, useRef, type CSSProperties, type JSX } from "react";
import { Link } from "react-router-dom";
import {
  DASH,
  eligibilityCount,
  formatDecimal,
  formatFraction,
  formatInteger,
  formatMediumDate,
  formatPercent,
  formatResult,
  formatShortDate,
  plural,
} from "../../../lib/memorycard/format";
import { formatCalendarDate } from "../../../lib/dates";
import { GAMES, TRADLE_X_SHORT } from "../../../lib/memorycard/games";
import { routes } from "../../../lib/memorycard/routes";
import { calendarMonths, calendarWeeks, performanceLevel, type CalendarCell } from "../../../lib/memorycard/transform";
import type { GameSlug, History, Leaderboard, LeaderboardEntry, Player, Records } from "../../../lib/memorycard/types";
import { TrophyIcon } from "../ui/icons";
import { RankMark } from "./LeaderboardPanels";

/** "+3.6 vs all-time": recent form against the player's all-time average, to one decimal. */
function formDelta(form: LeaderboardEntry["form"]): string {
  const delta = Math.round((form.recent - form.overall) * 10) / 10;
  if (delta === 0) return "level with all-time";
  return `${delta > 0 ? "+" : "\u2212"}${formatDecimal(Math.abs(delta))} vs all-time`;
}

/** One figure in a card row: label, value, then a short note. */
function CardStat({ label, value, note, title }: { label: string; value: string; note?: string; title?: string }): JSX.Element {
  return (
    <div className="mc-gcard__stat" title={title}>
      <dt className="mc-gcard__label">{label}</dt>
      <dd className="mc-gcard__value">{value}</dd>
      {note && <dd className="mc-gcard__note">{note}</dd>}
    </div>
  );
}

/**
 * A player's all-time card for one game (D86): the average and the rank lead; then best, wins and
 * recent form (Tradle: fewest guesses, wins, solve rate); then participation against the ranking
 * threshold; then streaks. Every figure is the all-time leaderboard's, so the rank here is the
 * one on the Leaderboards and Overview, under the same eligibility rule.
 */
export function GameCard({ board, slug, game }: { board: Leaderboard; slug: string; game: GameSlug }): JSX.Element {
  const entry = board.players.find((p) => p.player.slug === slug);
  if (!entry) return <p className="m-0 text-sm">No public {GAMES[game].name} results yet.</p>;
  const tradle = game === "tradle";
  const ranked = board.players.filter((p) => p.eligible).length;
  const share = board.available === 0 ? 0 : (entry.played * 100) / board.available;
  const threshold = board.available === 0 ? 0 : Math.min(100, (board.minPlayed * 100) / board.available);
  const short = Math.max(0, board.minPlayed - entry.played);
  const rule = formatFraction(board.rule.fraction);
  const rankTitle = `All-time rank by average among players who have played at least ${eligibilityCount(board.available, board.minPlayed)} (${rule})`;
  const solveStreak = entry.attempts?.solveStreak;
  return (
    <div className={`mc-gcard mc-gcard--${game}`}>
      <div className="mc-gcard__hero">
        <dl className="mc-gcard__primary">
          <dt className="mc-gcard__label">{tradle ? "Avg guesses" : "Avg score"}</dt>
          <dd className="mc-gcard__lead">{formatDecimal(entry.average)}</dd>
          <dd className="mc-gcard__note">{tradle ? `Per puzzle · ${TRADLE_X_SHORT}` : "Per puzzle, out of 1,000"}</dd>
        </dl>
        <dl className={`mc-gcard__rank${entry.rank ? "" : " mc-gcard__rank--none"}`} title={rankTitle}>
          <dt className="mc-gcard__label">Rank</dt>
          <dd className="mc-gcard__rank-mark">
            {entry.rank ? <RankMark rank={entry.rank} /> : <span className="mc-gcard__rank-none">Not ranked</span>}
          </dd>
          <dd className="mc-gcard__note">
            {entry.rank ? `of ${plural(ranked, "ranked player")}` : `${plural(short, "more puzzle")} to qualify`}
          </dd>
        </dl>
      </div>

      <dl className="mc-gcard__row">
        <CardStat label={tradle ? "Fewest guesses" : "Best"} value={entry.best ? formatInteger(entry.best.value) : DASH}
          note={entry.best ? (entry.best.count > 1 ? `${entry.best.count} times` : "Once") : undefined} />
        <CardStat label="Wins" value={formatInteger(entry.wins)}
          note={entry.winPercent === undefined ? "No contested puzzles" : `${formatPercent(entry.winPercent)} of ${plural(entry.competitivePlayed, "contested puzzle")}`}
          title="Win rate: wins ÷ puzzles played with at least one other player and a winner; a missed puzzle never counts" />
        {tradle ? (
          <CardStat label="Solve rate" value={formatPercent(entry.attempts?.solveRate)}
            note={entry.attempts ? `${formatInteger(entry.attempts.solved)} of ${formatInteger(entry.played)} solved` : undefined} />
        ) : (
          <CardStat label="Recent form" value={formatDecimal(entry.form.recent)}
            note={`Last ${entry.form.results} · ${formDelta(entry.form)}`}
            title={`Average of the last ${entry.form.results} results, against the all-time average of ${formatDecimal(entry.form.overall)}`} />
        )}
      </dl>

      <div className="mc-gcard__section">
        <div className="mc-gcard__section-head">
          <span className="mc-gcard__label">Participation</span>
          <span className="mc-gcard__pct">{formatPercent(share)}</span>
        </div>
        <p className="mc-gcard__count">
          <strong>{formatInteger(entry.played)}</strong> of {plural(board.available, "puzzle")}
        </p>
        <div className="mc-gcard__bar" aria-hidden="true">
          <span className="mc-gcard__fill" style={{ width: `${Math.min(100, share)}%` }} />
          <span className="mc-gcard__mark" style={{ left: `${threshold}%` }} />
        </div>
        <p className="mc-gcard__note">
          Ranked from {eligibilityCount(board.available, board.minPlayed)} ({rule})
        </p>
      </div>

      <div className="mc-gcard__section">
        <span className="mc-gcard__label">Streaks</span>
        <dl className={`mc-gcard__streaks${tradle ? " mc-gcard__streaks--3" : ""}`}>
          <CardStat label="Current" value={entry.streak.current === undefined ? DASH : plural(entry.streak.current, "day")}
            note="As of today" title="Consecutive puzzles played; it continues while the last one played is today's or yesterday's" />
          <CardStat label="Longest" value={plural(entry.streak.longest, "day")} note="All time" />
          {tradle && (
            <CardStat label="Solve streak" value={formatInteger(solveStreak?.current ?? 0)}
              note={`Longest ${formatInteger(solveStreak?.longest ?? 0)}`}
              title="Consecutive Tradle puzzles solved; a missed puzzle or a failure ends it" />
          )}
        </dl>
      </div>
    </div>
  );
}

/**
 * The records tables' columns: place (a trophy for the leading record), figure, date (with the
 * player on Analysis), then rank or players. Both lists share fixed widths, so figures, dates
 * and counts line up down and across them.
 */
function RecordColumns(): JSX.Element {
  return (
    <colgroup>
      <col className="mc-records__col-pos" />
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

/**
 * One record's row: its place, the figure, who (when listed) and when, then its context. The
 * leading record (D86) is set apart: a highlighted surface, a trophy and a larger figure.
 */
function RecordRow({ place, value, unit, player, date, puzzleKey, meta, won = false, game }: {
  place: number;
  value: string;
  unit: string;
  player?: Player;
  date?: string;
  puzzleKey: string;
  meta: string;
  won?: boolean;
  game: GameSlug;
}): JSX.Element {
  const when = date ? <Link className="mc-link" to={routes.overview(date)}>{formatMediumDate(date)}</Link> : `#${puzzleKey}`;
  const lead = place === 1;
  return (
    <tr className={lead ? "mc-records__lead" : undefined}>
      <td className="mc-records__pos">
        {lead ? <TrophyIcon className="mc-records__trophy" /> : place}
        {lead && <span className="mc-sr-only">1</span>}
      </td>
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
      <td className="mc-records__meta">{won ? <span className="mc-records__won">Won</span> : meta}</td>
    </tr>
  );
}

/** A records list's heading: a small angular label, as on the Overview's statistics strip. */
function RecordsHeading({ children }: { children: string }): JSX.Element {
  return (
    <h3 className="mc-records__title">
      <span>{children}</span>
    </h3>
  );
}

/**
 * Best results and biggest winning margins (Analysis, with players) or a player's personal
 * bests and biggest wins (Players): the leading record highlighted, then alternating rows, in
 * fixed, shared columns. The two lists sit side by side only when each has room, and stack
 * otherwise; a list holds only the records there are (no empty rows).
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
        <RecordsHeading>{showPlayer ? "Best results" : "Personal bests"}</RecordsHeading>
        {topResults.length === 0 ? (
          <p className="mc-records__empty">{game === "tradle" ? "No solves yet." : "No results yet."}</p>
        ) : (
          <table className="mc-table mc-table--compact">
            <caption className="mc-sr-only">Best {GAMES[game].name} results</caption>
            <RecordColumns />
            <tbody>
              {topResults.map((r, i) => (
                <RecordRow key={`${r.player.slug}-${r.puzzleKey}`} place={i + 1} value={formatResult(r)} unit={unit} game={game}
                  player={showPlayer ? r.player : undefined} date={r.puzzleDate} puzzleKey={r.puzzleKey}
                  won={r.winner} meta={`#${r.rank} of ${r.participants}`} />
              ))}
            </tbody>
          </table>
        )}
      </div>
      <div className="mc-records__list">
        <RecordsHeading>{showPlayer ? "Biggest winning margins" : "Biggest wins"}</RecordsHeading>
        {biggestMargins.length === 0 ? (
          <p className="mc-records__empty">No outright wins yet.</p>
        ) : (
          <table className="mc-table mc-table--compact">
            <caption className="mc-sr-only">Biggest {GAMES[game].name} winning margins</caption>
            <RecordColumns />
            <tbody>
              {biggestMargins.map((m, i) => (
                <RecordRow key={m.puzzleKey} place={i + 1} value={`+${formatInteger(m.margin)}`} unit={unit} game={game}
                  player={showPlayer ? m.winner : undefined} date={m.puzzleDate} puzzleKey={m.puzzleKey}
                  meta={plural(m.participants, "player")} />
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
