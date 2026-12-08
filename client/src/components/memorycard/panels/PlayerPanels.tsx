// A player's pages: personal bests, per-game all-time cards, records and GitHub-style calendars.
import { useLayoutEffect, useRef, type CSSProperties, type JSX, type ReactNode } from "react";
import { Link } from "react-router-dom";
import {
  DASH,
  eligibilityCount,
  formatDecimal,
  formatFraction,
  formatInteger,
  formatMediumDate,
  formatOrdinal,
  formatPercent,
  formatResult,
  formatShortDate,
  plural,
} from "../../../lib/memorycard/format";
import { formatCalendarDate } from "../../../lib/dates";
import { bestPlacing, personalBest, resultUnit, type ContextPart } from "../../../lib/memorycard/achievements";
import type { ArcadeVariant } from "../../../lib/memorycard/arcade";
import { describeError } from "../../../lib/memorycard/errors";
import { GAME_SLUGS, GAMES, TRADLE_X_SHORT } from "../../../lib/memorycard/games";
import { appliedRanking, rankingMetric } from "../../../lib/memorycard/ranking";
import { routes } from "../../../lib/memorycard/routes";
import { calendarMonths, calendarWeeks, performanceLevel, type CalendarCell } from "../../../lib/memorycard/transform";
import type { GameSlug, History, Leaderboard, LeaderboardEntry, Player, Records } from "../../../lib/memorycard/types";
import { ArcadeLabel, ArcadeNote, ArcadeResult, ArcadeTitle } from "../ui/ArcadeCabinet";
import { FeatureCard } from "../ui/FeatureCard";
import { FlameIcon, TrophyIcon } from "../ui/icons";
import type { QueryState } from "../useGamesQuery";
import { RankMark } from "./LeaderboardPanels";

/** "+3.6 vs all-time": recent form against the player's all-time average, to one decimal. */
function formDelta(form: LeaderboardEntry["form"]): string {
  const delta = Math.round((form.recent - form.overall) * 10) / 10;
  if (delta === 0) return "level with the all-time average";
  return `${delta > 0 ? "+" : "\u2212"}${formatDecimal(Math.abs(delta))} against the all-time average`;
}

/** One figure in a card row: label, value, then a short note. */
function CardStat({ label, value, note, title, icon }: {
  label: string;
  value: string;
  note?: string;
  title?: string;
  icon?: JSX.Element;
}): JSX.Element {
  return (
    <div className="mc-gcard__stat" title={title}>
      <dt className="mc-gcard__label">{label}</dt>
      <dd className="mc-gcard__value">{icon}{value}</dd>
      {note && <dd className="mc-gcard__note">{note}</dd>}
    </div>
  );
}

/**
 * A player's all-time card for one game (D86, compacted in D87; horizontal since D103): the
 * average and the rank, then wins and recent form (Tradle: wins and solve rate), the streaks,
 * and participation against the ranking threshold. Where the card is at least 42 rem wide
 * (container query), the average and rank sit on the left and the rest in one compact band on
 * the right; narrower (phones), the figures stack as before. The personal best is in the
 * Personal bests cards above, so it isn't repeated here. Every figure is the all-time
 * leaderboard's, so the rank here is the one on the Leaderboards and Overview, by the visitor's
 * ranking method (D125) and under the same eligibility rule; the tooltips state each figure's
 * definition and denominator.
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
  const criterion = `ranked from ${eligibilityCount(board.available, board.minPlayed)} played (${rule} of the available puzzles)`;
  const solveStreak = entry.attempts?.solveStreak;
  const current = entry.streak.current;
  return (
    <div className={`mc-gcard mc-gcard--${game}`}>
      <div className="mc-gcard__top">
        <dl className="mc-gcard__primary">
          <dt className="mc-gcard__label">{tradle ? "Average guesses" : "Average score"}</dt>
          <dd className="mc-gcard__lead">{formatDecimal(entry.average)}</dd>
          <dd className="mc-gcard__note">{tradle ? <>Fewer is better · <span className="whitespace-nowrap">{TRADLE_X_SHORT}</span></> : "Out of 1,000 points"}</dd>
        </dl>
        <dl className="mc-gcard__rank" title={`All-time rank by ${rankingMetric(appliedRanking(board), game)}; ${criterion}`}>
          <dt className="mc-gcard__label">Rank by {appliedRanking(board) === "win-rate" ? "win rate" : "average"}</dt>
          <dd className="mc-gcard__rank-mark">
            {entry.rank ? (
              <>
                {entry.rank <= 3 && <span aria-hidden="true"><RankMark rank={entry.rank} /></span>}
                <span className="mc-gcard__rank-num">#{entry.rank}</span>
              </>
            ) : (
              <span className="mc-gcard__rank-none">Not ranked</span>
            )}
          </dd>
          <dd className="mc-gcard__note">
            {entry.rank ? `of ${plural(ranked, "ranked player")}` : `${formatInteger(short)} more to qualify`}
          </dd>
        </dl>
      </div>

      <div className="mc-gcard__stats">
        <dl className="mc-gcard__row">
          <CardStat label="Wins" value={formatInteger(entry.wins)}
            note={entry.winPercent === undefined ? "No contested puzzles" : `${formatPercent(entry.winPercent)} win rate`}
            title={entry.winPercent === undefined
              ? "No puzzles played with at least one other player and a winner yet"
              : `Win rate: ${formatInteger(entry.wins)} wins of ${plural(entry.competitivePlayed, "contested puzzle")} (played with at least one other player and a winner); a missed puzzle never counts`} />
          {tradle ? (
            <CardStat label="Solve rate" value={formatPercent(entry.attempts?.solveRate)}
              note={entry.attempts ? `${formatInteger(entry.attempts.solved)} of ${formatInteger(entry.played)} solved` : undefined} />
          ) : (
            <CardStat label="Recent form" value={formatDecimal(entry.form.recent)}
              note={`Last ${plural(entry.form.results, "result")}`}
              title={`Average of the last ${plural(entry.form.results, "result")}: ${formDelta(entry.form)} (${formatDecimal(entry.form.overall)})`} />
          )}
        </dl>

        <div className="mc-gcard__part" title={`Puzzles played of those available all time; ${criterion}`}>
          <div className="mc-gcard__part-head">
            <span className="mc-gcard__label">Participation</span>
            <span className="mc-gcard__part-figures">
              {formatInteger(entry.played)} / {formatInteger(board.available)} · {formatPercent(share)}
              <span className="mc-sr-only"> ({formatInteger(entry.played)} of {plural(board.available, "puzzle")} played)</span>
            </span>
          </div>
          <div className="mc-gcard__bar" aria-hidden="true">
            <span className="mc-gcard__fill" style={{ width: `${Math.min(100, share)}%` }} />
            <span className="mc-gcard__mark" style={{ left: `${threshold}%` }} />
          </div>
          <p className="mc-gcard__note">{rule} minimum to qualify</p>
        </div>

        <dl className={`mc-gcard__streaks${tradle ? " mc-gcard__streaks--3" : ""}`}>
          <CardStat label="Current streak" value={current === undefined ? DASH : plural(current, "day")}
            icon={current ? <FlameIcon className="mc-gcard__flame" /> : undefined}
            title="Consecutive puzzles played, as of today; it continues while the last one played is today's or yesterday's" />
          <CardStat label="Longest streak" value={plural(entry.streak.longest, "day")} title="Most consecutive puzzles played, all time" />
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

// --- Personal bests (D103) ----------------------------------------------------------------

/**
 * One game's personal best, as a featured achievement card: MapTap's and GeoHistory's highest
 * score, Tradle's fewest guesses of a solve. The figure and its date come from the player's
 * all-time records (the most recent, when it was reached more than once), linked to that day's
 * Overview; how often it was reached comes from the all-time leaderboard. The figure is on an
 * arcade cabinet's screen (D104: the full cabinet from 640 px, the compact one on phones); the
 * name isn't, as the page is already the player's. From 640 px the screen reads like an arcade
 * high-score table (D105): the game, "High score" ("Best solve" for Tradle, where fewer is
 * better), the figure and its unit, with no chip above or label below.
 */
function PersonalBestCard({ game, records, board, slug }: {
  game: GameSlug;
  records: QueryState<Records>;
  board: QueryState<Leaderboard>;
  slug: string;
}): JSX.Element {
  const tradle = game === "tradle";
  const label = tradle ? "Fewest guesses" : "Highest score";
  // The full cabinet's screen leads with the game and the record's name; the compact one shows
  // only what follows (the chip and label beside it name them).
  const screen = (variant: ArcadeVariant, body?: ReactNode): ReactNode => variant === "full" ? (
    <>
      <ArcadeTitle>{GAMES[game].name}</ArcadeTitle>
      <ArcadeLabel>{tradle ? "Best solve" : "High score"}</ArcadeLabel>
      {body}
    </>
  ) : body;
  if (records.status === "error") {
    return (
      <FeatureCard game={game} wide="full" titled muted label={label} screen={(variant) => screen(variant)}>
        <span className="mc-feat__error" role="alert">{describeError(records.error)}</span>
        <button type="button" className="mc-button" onClick={records.retry}>Retry</button>
      </FeatureCard>
    );
  }
  if (records.status !== "success") {
    return <FeatureCard game={game} wide="full" titled muted label={label} screen={(variant) => screen(variant, <ArcadeNote>Loading…</ArcadeNote>)} />;
  }
  const entry = board.status === "success" ? board.data.players.find((p) => p.player.slug === slug) : undefined;
  const best = personalBest(records.data, entry);
  if (!best) {
    return (
      <FeatureCard game={game} wide="full" titled muted label={label}
        screen={(variant) => screen(variant, <ArcadeNote>{tradle ? "No solves yet" : "No results yet"}</ArcadeNote>)} />
    );
  }
  const { result, times } = best;
  const date = result.puzzleDate ? (
    <Link className="mc-feat__part" to={routes.overview(result.puzzleDate)} title={`${formatMediumDate(result.puzzleDate)}: that day's results`}>
      {formatMediumDate(result.puzzleDate)}
    </Link>
  ) : (
    <span className="mc-feat__part">#{result.puzzleKey}</span>
  );
  const context: Array<ContextPart | JSX.Element> = times && times > 1
    ? [{ text: `${formatInteger(times)} times`, strong: true }, <span key="latest" className="mc-feat__part">latest {date}</span>]
    : [date, { text: bestPlacing(result), strong: result.winner }];
  return (
    <FeatureCard game={game} wide="full" titled label={label} context={context}
      screen={(variant) => screen(variant, <ArcadeResult value={formatResult(result)} unit={resultUnit(result, variant === "compact")} />)} />
  );
}

/** The three personal bests, side by side from 640 px and as compact rows on phones. */
export function PersonalBests({ slug, records, boards }: {
  slug: string;
  records: Record<GameSlug, QueryState<Records>>;
  boards: Record<GameSlug, QueryState<Leaderboard>>;
}): JSX.Element {
  return (
    <ul className="mc-feats mc-feats--bests">
      {GAME_SLUGS.map((g) => (
        <PersonalBestCard key={g} game={g} records={records[g]} board={boards[g]} slug={slug} />
      ))}
    </ul>
  );
}

/** A record's context, on the leading record and in the rows: "Won" in gold, or "2nd of 6". */
function RecordContext({ won, rank, participants, margin, long }: {
  won?: boolean;
  rank?: number;
  participants: number;
  margin: boolean;
  long: boolean;
}): JSX.Element {
  if (margin) return <span className="mc-recs__ctx">{plural(participants, "player")}</span>;
  if (won) return <span className="mc-recs__ctx mc-recs__ctx--won">Won</span>;
  return (
    <span className="mc-recs__ctx">
      {formatOrdinal(rank ?? 0)} of {long ? plural(participants, "player") : formatInteger(participants)}
    </span>
  );
}

interface RecordItem {
  key: string;
  value: string;
  player?: Player;
  date?: string;
  puzzleKey: string;
  won?: boolean;
  rank?: number;
  participants: number;
}

/**
 * One records list (D86, redesigned in D87): a simple uppercase label; the leading record in a
 * shaded box with a trophy, a large figure, its date and context; then compact rows with
 * alternating backgrounds (figure, the player on Analysis, then date over context). Dates link
 * to that day's Overview. Only the records there are are shown.
 */
function RecordGroup({ title, items, unit, game, margin, empty }: {
  title: string;
  items: RecordItem[];
  unit: string;
  game: GameSlug;
  margin: boolean;
  empty: string;
}): JSX.Element {
  const [lead, ...rest] = items;
  // Rows drop the year only when every record in the list shares one, so a date is never ambiguous.
  const oneYear = items.every((i) => i.date !== undefined && i.date.slice(0, 4) === items[0].date?.slice(0, 4));
  const who = (player?: Player) =>
    player && <Link className="mc-link mc-recs__who" to={routes.player(player.slug, game)}>{player.name}</Link>;
  const when = (item: RecordItem, long: boolean) =>
    item.date ? (
      <Link className="mc-link" to={routes.overview(item.date)} title={long ? undefined : formatMediumDate(item.date)}>
        {long || !oneYear ? formatMediumDate(item.date) : formatShortDate(item.date)}
      </Link>
    ) : (
      `#${item.puzzleKey}`
    );
  return (
    <section className="mc-recs__group" aria-label={title}>
      <h3 className="mc-recs__title">{title}</h3>
      {!lead ? (
        <p className="mc-recs__empty">{empty}</p>
      ) : (
        <ol className="mc-recs__list">
          <li className="mc-recs__lead">
            <span className="mc-recs__lead-value">
              <TrophyIcon className="mc-recs__trophy" />
              <strong>{lead.value}</strong>
              <span className="mc-recs__unit">{unit}</span>
            </span>
            <span className="mc-recs__lead-when">
              {who(lead.player)}
              {when(lead, true)}
            </span>
            <RecordContext won={lead.won} rank={lead.rank} participants={lead.participants} margin={margin} long />
          </li>
          {rest.map((item) => (
            <li key={item.key} className={`mc-recs__row${item.player ? " mc-recs__row--player" : ""}`}>
              <span className="mc-recs__value">
                {item.value}
                <span className="mc-sr-only"> {unit}</span>
              </span>
              {item.player && <span className="mc-recs__player">{who(item.player)}</span>}
              <span className="mc-recs__meta">
                <span className="mc-recs__date">{when(item, false)}</span>
                <RecordContext won={item.won} rank={item.rank} participants={item.participants} margin={margin} long={false} />
              </span>
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}

/**
 * Best results and biggest winning margins (Analysis, with players) or a player's top results
 * and biggest wins (Players; the single best is also in the profile's Personal bests, D103), side by side when each has room and stacked otherwise.
 */
export function RecordsList({ records, game, showPlayer, limit }: {
  records: Records;
  game: GameSlug;
  showPlayer: boolean;
  /** Show only the first n of each list, in the API's order (Analysis shows three). */
  limit?: number;
}): JSX.Element {
  const unit = game === "tradle" ? "guesses" : "pts";
  const best: RecordItem[] = records.topResults.slice(0, limit).map((r) => ({
    key: `${r.player.slug}-${r.puzzleKey}`, value: formatResult(r), player: showPlayer ? r.player : undefined,
    date: r.puzzleDate, puzzleKey: r.puzzleKey, won: r.winner, rank: r.rank, participants: r.participants,
  }));
  const margins: RecordItem[] = records.biggestMargins.slice(0, limit).map((m) => ({
    key: m.puzzleKey, value: `+${formatInteger(m.margin)}`, player: showPlayer ? m.winner : undefined,
    date: m.puzzleDate, puzzleKey: m.puzzleKey, participants: m.participants,
  }));
  return (
    <div className={`mc-recs${showPlayer ? " mc-recs--players" : ""}`}>
      <RecordGroup title={showPlayer ? "Best results" : "Top results"} items={best} unit={unit} game={game} margin={false}
        empty={game === "tradle" ? "No solves yet." : "No results yet."} />
      <RecordGroup title={showPlayer ? "Biggest winning margins" : "Biggest wins"} items={margins} unit={unit} game={game} margin
        empty="No outright wins yet." />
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
