// The Overview's day-specific pieces: the date stepper, the winners strip and the combined
// daily scoreboard (one column per game; no total, no cross-game rank).
import { Fragment, useId, useState, type JSX, type ReactNode } from "react";
import { Link } from "react-router-dom";
import { addDays } from "../../../lib/memorycard/ranges";
import { DASH, formatDecimal, formatInteger, formatLongDate, formatPercent, formatResult } from "../../../lib/memorycard/format";
import { GAME_SLUGS, GAMES } from "../../../lib/memorycard/games";
import { routes } from "../../../lib/memorycard/routes";
import {
  boardsByGame,
  scoreboardRows,
  winnerSummary,
  type ScoreCell,
  type WinnerSummary,
} from "../../../lib/memorycard/transform";
import type { Board, Daily, GameSlug, GeoHistoryRoundDetail, MapTapRoundDetail } from "../../../lib/memorycard/types";
import { ChevronLeft, ChevronRight, GameIcon, TargetIcon, TrophyIcon, UsersIcon } from "../ui/icons";

// --- Date stepper ---------------------------------------------------------------------------

interface DateStepperProps {
  date: string;
  max: string;
  onChange: (date: string) => void;
}

export function DateStepper({ date, max, onChange }: DateStepperProps): JSX.Element {
  const inputId = useId();
  const previous = addDays(date, -1);
  const next = addDays(date, 1);
  return (
    <div className="mc-stepper" role="group" aria-label="Puzzle date">
      <button type="button" className="mc-stepper__button mc-slant" onClick={() => onChange(previous)}
        aria-label={`Previous day, ${formatLongDate(previous)}`}>
        <ChevronLeft />
      </button>
      <div className="mc-stepper__date mc-slant">
        <label htmlFor={inputId} className="mc-sr-only">
          Choose a puzzle date
        </label>
        <span className="mc-display whitespace-nowrap text-lg tracking-[0.1em] sm:text-[length:var(--mc-date-size)]" aria-live="polite">
          {formatLongDate(date)}
        </span>
        <input
          id={inputId}
          type="date"
          value={date}
          max={max}
          onChange={(e) => {
            const value = e.target.value;
            if (value && value <= max) onChange(value);
          }}
        />
      </div>
      <button type="button" className="mc-stepper__button mc-slant" onClick={() => onChange(next)}
        disabled={next > max} aria-label={`Next day, ${formatLongDate(next)}`}>
        <ChevronRight />
      </button>
    </div>
  );
}

// --- Daily winners ---------------------------------------------------------------------------

/**
 * One game's showcase card (D91): the game named in its colour, a trophy in that colour, the
 * winner(s) large and the winning result beneath, all centred (a compact row on phones). Ties,
 * solo days, no-winner days and days without results say so; the trophy dims when nobody won.
 */
function WinnerCard({ game, summary }: { game: GameSlug; summary: WinnerSummary | undefined }): JSX.Element {
  const unit = game === "tradle" ? "guesses" : "points";
  let body: JSX.Element;
  let won = false;
  if (!summary) {
    body = <span className="mc-winners__none">…</span>;
  } else if (summary.kind === "winners" || summary.kind === "solo") {
    won = true;
    const names = summary.kind === "winners" ? summary.players.map((p) => p.name) : [summary.player.name];
    const tied = names.length > 1;
    body = (
      <>
        <span className="mc-winners__name">{names.join(" & ")}</span>
        <span className="mc-winners__result">
          <strong className="mc-winners__score">{formatResult(summary.result)}</strong>{" "}
          <span className="mc-winners__unit">
            {unit}
            {tied && <span className="mc-winners__note mc-winners__note--tied"> · tied</span>}
            {summary.kind === "solo" && <span className="mc-winners__note"> · only player</span>}
          </span>
        </span>
      </>
    );
  } else {
    body = <span className="mc-winners__none">{summary.kind === "no-winner" ? summary.reason : "No results"}</span>;
  }
  return (
    <li className={`mc-winners__card mc-winners__card--${game}`}>
      <div className="mc-winners__face">
        <span className="mc-winners__game">
          <GameIcon game={game} className="h-3.5 w-3.5 flex-none" />
          {GAMES[game].name}
        </span>
        <TrophyIcon className={`mc-winners__cup${won ? "" : " mc-winners__cup--none"}`} />
        <span className="mc-winners__body">{body}</span>
      </div>
    </li>
  );
}

/**
 * The Overview's lead (D88, a showcase since D91): a "Daily winners" heading with the date
 * controls on the same row (below it under 1,024 px), then one card per game, set well apart
 * from the masthead above and the panels below.
 */
export function WinnersStrip({ daily, controls }: { daily: Daily | undefined; controls: ReactNode }): JSX.Element {
  const boards = daily ? boardsByGame(daily) : {};
  return (
    <section className="mc-winners" aria-labelledby="mc-winners-title">
      <div className="mc-winners__head">
        <h2 className="mc-winners__title mc-display" id="mc-winners-title">
          <TrophyIcon className="mc-winners__trophy" />
          Daily winners
        </h2>
        <span className="mc-winners__rule" aria-hidden="true" />
        <div className="mc-winners__controls">{controls}</div>
      </div>
      <ul className="mc-winners__list">
        {GAME_SLUGS.map((game) => (
          <WinnerCard key={game} game={game} summary={daily ? winnerSummary(boards[game]) : undefined} />
        ))}
      </ul>
    </section>
  );
}

// --- Combined scoreboard --------------------------------------------------------------------

/**
 * A player's result, centred in its game column. Trophy, score and rank sit in fixed slots, so
 * scores line up down the column whether or not a row has a trophy.
 */
function Cell({ cell }: { cell: ScoreCell | undefined }): JSX.Element {
  if (!cell) {
    return (
      <td className="mc-score mc-score--none">
        <span aria-hidden="true">{DASH}</span>
        <span className="mc-sr-only">Did not play</span>
      </td>
    );
  }
  const { entry } = cell;
  return (
    <td className={`mc-score ${entry.winner ? "mc-win" : ""}`}>
      <span className="mc-score__slots">
        <span className="mc-score__trophy">{entry.winner && <TrophyIcon className="h-[1.1rem] w-[1.1rem] text-[var(--mc-trophy)]" />}</span>
        <span className="mc-score__value">{formatResult(entry)}</span>
        <span className="mc-score__rank">#{entry.rank}</span>
      </span>
      {entry.winner && <span className="mc-sr-only">{cell.tied ? ", tied winner" : ", winner"}</span>}
    </td>
  );
}

/** A small labelled figure inside a group card; the words shorten to the icon on phones. */
function Chip({ icon, value, words, wordsFirst, tone, title }: {
  icon: JSX.Element;
  value?: string;
  words: string;
  /** "Won by 65" rather than "5 played". */
  wordsFirst?: boolean;
  tone?: "win";
  title?: string;
}): JSX.Element {
  const label = <span className="mc-chip__words">{words}</span>;
  return (
    <span className={`mc-chip ${tone === "win" ? "mc-chip--win" : ""}`} title={title}>
      <span className="mc-chip__inner">
        {icon}
        {wordsFirst && label}
        {value && <strong>{value}</strong>}
        {!wordsFirst && label}
      </span>
    </span>
  );
}

/**
 * The group's figures for one game, as an outlined card in the game's colour, in the scoreboard's
 * foot under the game's column (D91; D85 had it above the headings), naming its game for screen
 * readers itself: the headline (average score, or Tradle's solve rate) large and labelled, then participation,
 * the winning margin or the solvers' average guesses. All values are the API's.
 */
function GroupCard({ game, board }: { game: GameSlug; board: Board | undefined }): JSX.Element {
  const tradle = game === "tradle";
  return (
    <td className="mc-group__cell">
      <div className={`mc-group-card mc-group-card--${game} mc-bevel`}>
        <div className="mc-group-card__body mc-bevel">
          <span className="mc-sr-only">{GAMES[game].name}: </span>
          {!board ? (
            <>
              <span className="mc-group-card__value opacity-60">{DASH}</span>
              <span className="mc-group-card__label">No results</span>
            </>
          ) : (
            <>
              <span className="mc-group-card__value">
                {tradle ? formatPercent(board.group.solveRate) : formatDecimal(board.group.average)}
              </span>
              <span className="mc-group-card__label">{tradle ? "Solved" : "Avg score"}</span>
              <span className="mc-group-card__chips">
                <Chip icon={<UsersIcon />} value={formatInteger(board.participants)} words="played" />
                {tradle
                  ? board.group.solvedAverage !== undefined && (
                      <Chip icon={<TargetIcon />} value={formatDecimal(board.group.solvedAverage)} words="guesses"
                        title="Average guesses of those who solved it" />
                    )
                  : board.winningMargin !== undefined &&
                    (board.winningMargin > 0 ? (
                      <Chip icon={<TrophyIcon />} value={formatInteger(board.winningMargin)} words="won by" wordsFirst tone="win"
                        title={`Won by ${formatInteger(board.winningMargin)} points`} />
                    ) : (
                      <Chip icon={<TrophyIcon />} words="Tied" tone="win" title="Tied for first" />
                    ))}
              </span>
            </>
          )}
        </div>
      </div>
    </td>
  );
}

function Details({ cells }: { cells: Partial<Record<GameSlug, ScoreCell>> }): JSX.Element {
  const maptap = cells.maptap?.entry.details.rounds as MapTapRoundDetail[] | undefined;
  const geo = cells.geohistory?.entry.details.rounds as GeoHistoryRoundDetail[] | undefined;
  const grid = cells.tradle?.entry.details.grid;
  return (
    <div className="grid gap-3 py-1 sm:grid-cols-3">
      <div>
        <p className="mc-label m-0 mb-1">MapTap rounds (out of 100)</p>
        {maptap ? (
          <ol className="m-0 flex list-none gap-2 p-0">
            {maptap.map((r, i) => (
              <li key={i} className="text-center">
                <span className="block text-xs opacity-70">R{i + 1}</span>
                <span className="font-bold">{r.score}</span> <span aria-hidden="true">{r.emoji}</span>
              </li>
            ))}
          </ol>
        ) : (
          <p className="m-0">{DASH}</p>
        )}
      </div>
      <div>
        <p className="mc-label m-0 mb-1">GeoHistory symbols</p>
        {geo ? (
          <p className="m-0 text-lg tracking-[0.2em]" aria-label={geo.map((r, i) => `round ${i + 1} ${r.tier ?? "unknown"}`).join(", ")}>
            {geo.map((r) => r.symbol).join("")}
          </p>
        ) : (
          <p className="m-0">{DASH}</p>
        )}
      </div>
      <div>
        <p className="mc-label m-0 mb-1">Tradle guesses</p>
        {grid ? (
          <pre className="m-0 font-[inherit] text-sm leading-tight" aria-label={`${grid.length} guesses`}>
            {grid.join("\n")}
          </pre>
        ) : (
          <p className="m-0">{DASH}</p>
        )}
      </div>
    </div>
  );
}

export function DailyScoreboard({ daily }: { daily: Daily }): JSX.Element {
  const rows = scoreboardRows(daily);
  const boards = boardsByGame(daily);
  const [open, setOpen] = useState<string | null>(null);
  return (
    <div className="mc-table-wrap">
      <table className="mc-table mc-table--striped mc-scoreboard">
        <caption className="mc-sr-only">
          Results for {formatLongDate(daily.date)}: one column per game. Each game is ranked on its own; there is no total.
        </caption>
        <colgroup>
          <col />
          {GAME_SLUGS.map((game) => (
            <col key={game} className="mc-scoreboard__game" />
          ))}
        </colgroup>
        <thead>
          <tr>
            <th scope="col" className="mc-sticky">Player</th>
            {GAME_SLUGS.map((game) => (
              <th key={game} scope="col" className={`mc-center mc-game-${game}`}>
                <span className="inline-flex items-center justify-center gap-1.5">
                  <GameIcon game={game} className="h-4 w-4" />
                  <span className="hidden sm:inline">{GAMES[game].name}</span>
                  <span className="mc-sr-only sm:hidden">{GAMES[game].name}</span>
                  <span className="mc-sr-only">{GAMES[game].lowerIsBetter ? ", fewer is better" : ", higher is better"}</span>
                </span>
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => {
            const expanded = open === row.player.slug;
            return (
              <Fragment key={row.player.slug}>
                <tr>
                  <th scope="row" className="mc-sticky">
                    <span className="inline-flex items-center gap-1.5 sm:gap-2">
                      <button
                        type="button"
                        className="grid h-5 w-5 place-items-center border-2 border-current text-xs leading-none"
                        aria-expanded={expanded}
                        aria-label={`${expanded ? "Hide" : "Show"} ${row.player.name}'s rounds and guesses`}
                        onClick={() => setOpen(expanded ? null : row.player.slug)}
                      >
                        {expanded ? "−" : "+"}
                      </button>
                      <Link className="mc-link" to={routes.player(row.player.slug)}>
                        {row.player.name}
                      </Link>
                    </span>
                  </th>
                  {GAME_SLUGS.map((game) => (
                    <Cell key={game} cell={row.cells[game]} />
                  ))}
                </tr>
                {expanded && (
                  <tr>
                    <td colSpan={4} className="whitespace-normal">
                      <Details cells={row.cells} />
                    </td>
                  </tr>
                )}
              </Fragment>
            );
          })}
        </tbody>
        {/* The group's figures close the table, under every player's result (D91). */}
        <tfoot>
          <tr className="mc-group">
            <th scope="row" className="mc-sticky mc-group__head">
              <span className="mc-group__label">
                <UsersIcon className="mc-group__icon" />
                <span className="mc-display">
                  <span className="mc-group__word">Group</span> <span className="mc-group__word">stats</span>
                </span>
              </span>
            </th>
            {GAME_SLUGS.map((game) => (
              <GroupCard key={game} game={game} board={boards[game]} />
            ))}
          </tr>
        </tfoot>
      </table>
    </div>
  );
}
