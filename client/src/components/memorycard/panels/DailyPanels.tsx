// The Overview's day-specific pieces: the date stepper, the winners strip and the combined
// daily scoreboard (one column per game; no total, no cross-game rank).
import { Fragment, useId, useState, type JSX } from "react";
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
import { ChevronLeft, ChevronRight, GameIcon, TrophyIcon } from "../ui/icons";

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
        <span className="mc-display whitespace-nowrap text-lg tracking-[0.1em] sm:text-2xl" aria-live="polite">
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

// --- Winners strip --------------------------------------------------------------------------

function describeWinners(summary: WinnerSummary): string {
  switch (summary.kind) {
    case "winners":
      return summary.players.length > 1
        ? `${summary.players.map((p) => p.name).join(" & ")} (tied)`
        : summary.players[0].name;
    case "solo":
      return `${summary.player.name} (only player)`;
    case "no-winner":
      return summary.reason;
    case "no-results":
      return DASH;
  }
}

export function WinnersStrip({ daily }: { daily: Daily | undefined }): JSX.Element {
  const boards = daily ? boardsByGame(daily) : {};
  return (
    <div className="flex min-w-0 flex-col items-stretch sm:flex-row" style={{ filter: "drop-shadow(4px 4px 0 var(--shadow))" }}>
      <div className="mc-slant flex items-center gap-2 self-start bg-[var(--accent)] px-5 py-2 sm:self-auto text-[var(--ink-on-accent)]"
        style={{ ["--s" as string]: "14px" }}>
        <TrophyIcon className="h-5 w-5 flex-none" />
        <h2 className="mc-display m-0 whitespace-nowrap text-lg">Daily winners</h2>
      </div>
      <ul className="mc-slant -mt-1 flex min-w-0 sm:-ml-2 sm:mt-0 flex-1 flex-wrap items-center gap-x-4 gap-y-1 border-y-[3px] border-r-[3px] border-[var(--rule)] bg-[var(--surface-raised)] py-2 pl-6 pr-6 text-sm sm:text-base"
        style={{ ["--s" as string]: "14px" }}>
        {GAME_SLUGS.map((game) => (
          <li key={game} className="sm:whitespace-nowrap">
            <span className="font-bold">{GAMES[game].name}:</span>{" "}
            {daily ? describeWinners(winnerSummary(boards[game])) : "…"}
          </li>
        ))}
      </ul>
    </div>
  );
}

// --- Combined scoreboard --------------------------------------------------------------------

function Cell({ cell }: { cell: ScoreCell | undefined }): JSX.Element {
  if (!cell) {
    return (
      <td className="mc-num text-ink-muted">
        <span aria-hidden="true">{DASH}</span>
        <span className="mc-sr-only">Did not play</span>
      </td>
    );
  }
  const { entry } = cell;
  return (
    <td className={`mc-num ${entry.winner ? "mc-win" : ""}`}>
      <span className="inline-flex items-center justify-end gap-1">
        {entry.winner && <TrophyIcon className="h-[1.1rem] w-[1.1rem] text-[var(--mc-trophy)]" />}
        <span>{formatResult(entry)}</span>
        <span className="hidden w-6 text-left text-[0.7rem] font-medium opacity-60 sm:inline">#{entry.rank}</span>
      </span>
      {entry.winner && <span className="mc-sr-only">{cell.tied ? ", tied winner" : ", winner"}</span>}
    </td>
  );
}

/**
 * The group's figures for one game, for the row under the column headings: the headline (the
 * average, or Tradle's solve rate) large, the rest beneath it. All values are the API's.
 */
function GroupCell({ board }: { board: Board | undefined }): JSX.Element {
  if (!board) {
    return (
      <td className="mc-num mc-group__cell">
        <span className="mc-group__value opacity-60">{DASH}</span>
        <span className="mc-group__note">No results</span>
      </td>
    );
  }
  const tradle = board.group.solveRate !== undefined;
  const margin = board.winningMargin !== undefined && board.winningMargin > 0 ? ` · won by ${board.winningMargin}` : "";
  return (
    <td className="mc-num mc-group__cell">
      {tradle ? (
        <>
          <span className="mc-group__value">
            {formatPercent(board.group.solveRate)} <span className="mc-group__unit">solved</span>
          </span>
          {board.group.solvedAverage !== undefined && (
            <span className="mc-group__sub">
              {formatDecimal(board.group.solvedAverage)} <span className="mc-group__unit">guesses (solved)</span>
            </span>
          )}
        </>
      ) : (
        <span className="mc-group__value">
          <span className="mc-group__unit">avg</span> {formatDecimal(board.group.average)}
        </span>
      )}
      <span className="mc-group__note">
        {formatInteger(board.participants)} played{margin}
      </span>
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
        <thead>
          <tr>
            <th scope="col" className="mc-sticky">Player</th>
            {GAME_SLUGS.map((game) => (
              <th key={game} scope="col" className={`mc-num mc-game-${game}`}>
                <span className="inline-flex items-center gap-1">
                  <GameIcon game={game} className="h-4 w-4" />
                  <span className="hidden sm:inline">{GAMES[game].name}</span>
                  <span className="mc-sr-only sm:hidden">{GAMES[game].name}</span>
                  <span className="mc-sr-only">{GAMES[game].lowerIsBetter ? ", fewer is better" : ", higher is better"}</span>
                </span>
              </th>
            ))}
          </tr>
          <tr className="mc-group">
            <th scope="row" className="mc-sticky mc-label">Group</th>
            {GAME_SLUGS.map((game) => (
              <GroupCell key={game} board={boards[game]} />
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
      </table>
    </div>
  );
}
