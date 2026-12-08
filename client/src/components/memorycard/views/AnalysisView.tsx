// Analysis (/memorycard/analysis?game=&range=…): one game's round breakdowns, game history
// (each puzzle, its difficulty and board) and records over a timeframe. The game bar and the
// shared timeframe drive everything below; both live in the URL, so links, Back and Forward work.
import { Fragment, useState, type JSX } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { formatDecimal, formatInteger, formatMediumDate, formatPercent, formatResult } from "../../../lib/memorycard/format";
import { GAMES, MAPTAP_WEIGHTS, TRADLE_X_RULE } from "../../../lib/memorycard/games";
import { paths } from "../../../lib/memorycard/paths";
import { routes } from "../../../lib/memorycard/routes";
import { boardsByGame } from "../../../lib/memorycard/transform";
import type { Board, Breakdown, Daily, GameSlug, Leaderboard, PuzzleList, PuzzleSummary, Records } from "../../../lib/memorycard/types";
import { parseGame, parseRange, periodLabel, withParams } from "../../../lib/memorycard/urlState";
import { useDashboard } from "../context";
import { GeoRoundBars, MapTapRoundsChart, TradleDistribution } from "../panels/Charts";
import { RecordsList } from "../panels/PlayerPanels";
import { GeoPlayersRounds, GuessesByPlayer, PlayersRoundsMatrix } from "../panels/RoundsTables";
import { GameNav } from "../ui/GameNav";
import { ChartIcon, GameIcon, StarIcon, TrophyIcon, UsersIcon } from "../ui/icons";
import { Panel } from "../ui/Panel";
import { RangePicker } from "../ui/RangePicker";
import { Query } from "../ui/StatusState";
import { useRanking } from "../useRanking";
import { useGamesQuery } from "../useGamesQuery";
import { ViewHeader } from "../ViewHeader";

const RECORDS_NOTE = "Ranks and margins are against every public player on the day.";

export function AnalysisView(): JSX.Element {
  const { today } = useDashboard();
  const [params, setParams] = useSearchParams();
  const game = parseGame(params);
  const range = parseRange(params, today);
  const [ranking] = useRanking(); // no ranks here; it only shares the leaderboard request
  const breakdown = useGamesQuery<Breakdown>(range.range ? paths.rounds(game, range.range) : null);
  const puzzles = useGamesQuery<PuzzleList>(range.range ? paths.puzzles(game, range.range) : null);
  const records = useGamesQuery<Records>(range.range ? paths.records(game, range.range) : null);
  // Tradle's guesses by player come from the leaderboard's per-player distributions (every
  // public player with results in the period, eligible or not).
  const leaderboard = useGamesQuery<Leaderboard>(game === "tradle" && range.range ? paths.leaderboard(game, range.range, ranking) : null);
  const period = periodLabel(range);
  const name = GAMES[game].name;
  const noResults = <span className="block px-4">No public {name} results in this period.</span>;
  // A new game or timeframe starts the history list afresh (seven rows, nothing open).
  const listKey = `${game}|${range.range?.from ?? ""}|${range.range?.to ?? ""}`;

  const recordsPanel = (
    <Panel title="Records" icon={<StarIcon />} period={period} footer={RECORDS_NOTE}>
      <Query query={records} rows={4}>
        {(r) => <RecordsList records={r} game={game} showPlayer limit={3} />}
      </Query>
    </Panel>
  );
  const historyPanel = (
    <Panel title={`${name} game history`} icon={<TrophyIcon />} flush period={period}
      footer={HISTORY_NOTES[game]}>
      <Query query={puzzles} rows={8} isEmpty={(l) => l.puzzles.length === 0} empty={noResults}>
        {(list) => <GameHistoryTable key={listKey} list={list} game={game} />}
      </Query>
    </Panel>
  );

  return (
    <div className="flex flex-col gap-[var(--mc-gap)]">
      <ViewHeader title="Analysis" />
      <div className="flex flex-col items-center gap-4">
        <GameNav game={game} label="Game" />
        <div className="mc-timeframe mc-timeframe--center">
          <RangePicker key={range.kind} state={range} today={today} large
            onPreset={(kind) => setParams(withParams(params, { range: kind, from: null, to: null }))}
            onCustom={(from, to) => setParams(withParams(params, { range: "custom", from, to }))} />
        </div>
      </div>

      {range.range === null ? (
        <Panel title="Choose a period">
          <p className="m-0">{range.problem}</p>
        </Panel>
      ) : (
        <>
          {/* Source order is the phone reading order; wide screens place the panels in a grid. */}
          {game === "maptap" && (
            <>
              <div className="grid items-start gap-[var(--mc-gap)] xl:grid-cols-[minmax(0,7fr)_minmax(0,5fr)]">
                <Panel title="Players by round" icon={<GameIcon game="maptap" />} game="maptap" period={period} flush
                  footer="Average round scores out of 100 (coloured on the Overview heatmap's fixed bands), perfect rounds (exactly 100) or weighted points lost, per player.">
                  <Query query={breakdown} rows={6} isEmpty={(b) => !b.maptap} empty={noResults}>
                    {(b) => <PlayersRoundsMatrix players={b.maptap!.players} />}
                  </Query>
                </Panel>
                {recordsPanel}
              </div>
              <div className="grid items-start gap-[var(--mc-gap)] xl:grid-cols-[minmax(0,7fr)_minmax(0,5fr)]">
                <div className="min-w-0 xl:col-start-2 xl:row-start-1">
                  <Panel title="Points lost by round" icon={<ChartIcon />} game="maptap" period={period}
                    footer={`Weighted loss = (100 − round score) × the round's weight (×${MAPTAP_WEIGHTS.join(", ×")}), averaged over the period's results; the last two rounds count triple.`}>
                    <Query query={breakdown} rows={6} isEmpty={(b) => !b.maptap} empty={noResults}>
                      {(b) => (
                        <div className="flex flex-col gap-4">
                          <MapTapRoundsChart rounds={b.maptap!.rounds} />
                          <RoundsSummary breakdown={b} />
                        </div>
                      )}
                    </Query>
                  </Panel>
                </div>
                <div className="min-w-0 xl:col-start-1 xl:row-start-1">{historyPanel}</div>
              </div>
            </>
          )}
          {game === "geohistory" && (
            <>
              <div className="grid items-start gap-[var(--mc-gap)] xl:grid-cols-[minmax(0,7fr)_minmax(0,5fr)]">
                <Panel title="Players by round" icon={<GameIcon game="geohistory" />} game="geohistory" period={period} flush
                  footer="Each player's results per round by tier, from the symbol shared for it. Hover or open the data table for exact shares and counts; shares don't include round scores, so none are shown.">
                  <Query query={breakdown} rows={6} isEmpty={(b) => !b.geohistory} empty={noResults}>
                    {(b) => <GeoPlayersRounds players={b.geohistory!.players} />}
                  </Query>
                </Panel>
                {recordsPanel}
              </div>
              <div className="grid items-start gap-[var(--mc-gap)] xl:grid-cols-[minmax(0,7fr)_minmax(0,5fr)]">
                <div className="min-w-0 xl:col-start-2 xl:row-start-1">
                  <Panel title="Round performance" icon={<ChartIcon />} game="geohistory" period={period}
                    footer="Each round's results by tier, from the symbol shared for it. Shares don't include round scores, so none are shown.">
                    <Query query={breakdown} rows={6} isEmpty={(b) => !b.geohistory} empty={noResults}>
                      {(b) => <GeoRoundBars rounds={b.geohistory!.rounds} />}
                    </Query>
                  </Panel>
                </div>
                <div className="min-w-0 xl:col-start-1 xl:row-start-1">{historyPanel}</div>
              </div>
            </>
          )}
          {game === "tradle" && (
            <>
              <div className="grid items-start gap-[var(--mc-gap)] xl:grid-cols-[minmax(0,5fr)_minmax(0,7fr)]">
                <Panel title="Guess distribution" icon={<GameIcon game="tradle" />} game="tradle" period={period}
                  footer="Fewer guesses is better. X is a failure; a missed puzzle is not counted.">
                  <Query query={breakdown} rows={6} isEmpty={(b) => !b.attempts} empty={noResults}>
                    {(b) => <TradleDistribution attempts={b.attempts!} height={240} />}
                  </Query>
                </Panel>
                <Panel title="Guesses by player" icon={<UsersIcon />} game="tradle" period={period} flush
                  footer="Each public player's results by guesses, X for a failure; a missed puzzle is not counted. Hover a bar or open the data table for exact shares and counts.">
                  <Query query={leaderboard} rows={6} isEmpty={(l) => l.players.length === 0} empty={noResults}>
                    {(l) => <GuessesByPlayer entries={l.players} />}
                  </Query>
                </Panel>
              </div>
              <div className="grid items-start gap-[var(--mc-gap)] xl:grid-cols-[minmax(0,5fr)_minmax(0,7fr)]">
                {recordsPanel}
                {historyPanel}
              </div>
            </>
          )}
        </>
      )}
    </div>
  );
}

/** Each game history's footnote: what its figures mean. */
const HISTORY_NOTES: Record<GameSlug, string> = {
  maptap: "Group average score out of 1,000. Difficulty is rated for puzzles with 3 or more players. Open a row for its full board.",
  geohistory: "Group average score out of 1,000. Difficulty is rated for puzzles with 3 or more players. Open a row for its full board.",
  tradle: `Solved: the share of players who solved it. Avg guesses: ${TRADLE_X_RULE}. Difficulty is rated for puzzles with 3 or more players. Open a row for its full board.`,
};

function RoundsSummary({ breakdown }: { breakdown: Breakdown }): JSX.Element {
  const rounds = breakdown.maptap!.rounds;
  return (
    <div className="mc-table-wrap">
      <table className="mc-table mc-table--compact mc-roundsum">
        <caption className="mc-sr-only">MapTap rounds over {breakdown.results} results</caption>
        <thead>
          <tr>
            <th scope="col">Round</th>
            {rounds.map((r) => (
              <th key={r.round} scope="col" className="mc-center">R{r.round}</th>
            ))}
          </tr>
        </thead>
        <tbody>
          <tr>
            <th scope="row">Avg / 100</th>
            {rounds.map((r) => (
              <td key={r.round} className="mc-center">{formatDecimal(r.average)}</td>
            ))}
          </tr>
          <tr>
            <th scope="row">Perfect</th>
            {rounds.map((r) => (
              <td key={r.round} className="mc-center">{formatInteger(r.perfect)}</td>
            ))}
          </tr>
        </tbody>
      </table>
    </div>
  );
}

/** How many puzzles the history shows at first, and adds per "Show more". */
const HISTORY_PAGE = 7;

/** A chevron that turns down when its row is open. */
function Chevron(): JSX.Element {
  return (
    <svg className="mc-chevron" viewBox="0 0 16 16" aria-hidden="true">
      <path d="M6 3.5 10.5 8 6 12.5" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="square" />
    </svg>
  );
}

function Difficulty({ hard, easy, rated }: { hard: boolean; easy: boolean; rated: boolean }): JSX.Element | null {
  if (hard) return <span className="mc-diff mc-diff--hard">Hardest</span>;
  if (easy) return <span className="mc-diff mc-diff--easy">Easiest</span>;
  if (!rated) return <span className="mc-diff mc-diff--none">Not rated</span>;
  return null;
}

/**
 * The period's puzzles, most recent first: seven at first, then seven more per "Show more" until
 * all are shown (nothing in the period is left out). Rows open to that puzzle's board; open rows
 * stay open while more are shown.
 */
function GameHistoryTable({ list, game }: { list: PuzzleList; game: GameSlug }): JSX.Element {
  const [open, setOpen] = useState<ReadonlySet<string>>(new Set());
  const [shown, setShown] = useState(HISTORY_PAGE);
  const hardest = new Set(list.hardest);
  const easiest = new Set(list.easiest);
  const puzzles = [...list.puzzles].reverse(); // most recent first
  const visible = puzzles.slice(0, shown);
  const columns = game === "tradle" ? 6 : 5;
  const toggle = (key: string) =>
    setOpen((current) => {
      const next = new Set(current);
      if (next.has(key)) next.delete(key);
      else next.add(key);
      return next;
    });
  return (
    <div className="flex flex-col">
      <div className="mc-table-wrap">
        <table className={`mc-table mc-lb mc-lb--${game} mc-history`}>
          <caption className="mc-sr-only">{GAMES[game].name} game history, most recent first</caption>
          <thead>
            <tr>
              <th scope="col" className="mc-history__date">Puzzle</th>
              <th scope="col" className="mc-num mc-history__wide">Players</th>
              {game === "tradle" ? (
                <>
                  <th scope="col" className="mc-num mc-history__wide">Solved</th>
                  <th scope="col" className="mc-num">Avg guesses</th>
                </>
              ) : (
                <th scope="col" className="mc-num">Group avg</th>
              )}
              <th scope="col">Winner</th>
              <th scope="col" className="mc-history__wide">Difficulty</th>
            </tr>
          </thead>
          <tbody>
            {visible.map((p) => {
              const expanded = open.has(p.puzzleKey);
              const difficulty = (
                <Difficulty hard={hardest.has(p.puzzleKey)} easy={easiest.has(p.puzzleKey)} rated={p.difficultyRated} />
              );
              return (
                <Fragment key={p.puzzleKey}>
                  <tr className={expanded ? "is-open" : undefined}>
                    <th scope="row" className="mc-history__date">
                      <button type="button" className="mc-history__toggle" aria-expanded={expanded}
                        aria-label={`${expanded ? "Hide" : "Show"} the board for ${puzzleName(p, game)}`}
                        onClick={() => toggle(p.puzzleKey)}>
                        <Chevron />
                        <span className="mc-history__when">
                          <span className="mc-history__day">{p.puzzleDate ? formatMediumDate(p.puzzleDate) : `#${p.puzzleKey}`}</span>
                          {game === "tradle" && p.puzzleDate && <span className="mc-history__key">#{p.puzzleKey}</span>}
                        </span>
                      </button>
                      {/* Phones: the player count and difficulty sit under the date (their columns are
                          hidden there), so the essential columns fit without sideways scrolling. */}
                      <span className="mc-history__meta">
                        <span>{p.participants} {p.participants === 1 ? "player" : "players"}</span>
                        {game === "tradle" && <span>Solved {formatPercent(p.solveRate)}</span>}
                        {difficulty}
                      </span>
                    </th>
                    <td className="mc-num mc-history__wide">{p.participants}</td>
                    {game === "tradle" ? (
                      <>
                        <td className="mc-num mc-history__wide">{formatPercent(p.solveRate)}</td>
                        <td className="mc-num"><strong className="mc-lb__avg">{formatDecimal(p.adjustedAverage)}</strong></td>
                      </>
                    ) : (
                      <td className="mc-num"><strong className="mc-lb__avg">{formatDecimal(p.average)}</strong></td>
                    )}
                    <td className="mc-history__winner">
                      {p.winners.length === 0
                        ? <span className="mc-history__none">{p.participants < 2 ? "Solo" : "No winner"}</span>
                        : p.winners.map((w, i) => (
                            <Fragment key={w.slug}>
                              {i > 0 && " & "}
                              <Link className="mc-link" to={routes.player(w.slug, game)}>{w.name}</Link>
                            </Fragment>
                          ))}
                    </td>
                    <td className="mc-history__wide">{difficulty}</td>
                  </tr>
                  {expanded && (
                    <tr className="mc-history__board">
                      <td colSpan={columns}>
                        <PuzzleBoard summary={p} game={game} />
                      </td>
                    </tr>
                  )}
                </Fragment>
              );
            })}
          </tbody>
        </table>
      </div>
      <div className="mc-history__more">
        <span aria-live="polite">
          Showing {formatInteger(visible.length)} of {formatInteger(puzzles.length)} puzzles
        </span>
        {visible.length < puzzles.length && (
          <button type="button" className="mc-button mc-button--quiet"
            onClick={() => setShown((n) => n + HISTORY_PAGE)}>
            Show {Math.min(HISTORY_PAGE, puzzles.length - visible.length)} more
          </button>
        )}
      </div>
    </div>
  );
}

function puzzleName(p: PuzzleSummary, game: GameSlug): string {
  const date = p.puzzleDate ? formatMediumDate(p.puzzleDate) : "";
  return game === "tradle" ? `#${p.puzzleKey}${date ? ` · ${date}` : ""}` : date;
}

/** One puzzle's board: from that day's boards (the daily endpoint), or by key when it has no date. */
function PuzzleBoard({ summary, game }: { summary: PuzzleSummary; game: GameSlug }): JSX.Element {
  const daily = useGamesQuery<Daily>(summary.puzzleDate ? paths.daily(summary.puzzleDate) : null);
  const byKey = useGamesQuery<Board>(summary.puzzleDate ? null : paths.board(game, summary.puzzleKey));
  const board: Board | undefined =
    daily.status === "success" ? boardsByGame(daily.data)[game] : byKey.status === "success" ? byKey.data : undefined;
  const status = summary.puzzleDate ? daily : byKey;
  return (
    <Query<Daily | Board> query={status} rows={3}>
      {() =>
        board ? (
          <ol className="m-0 flex list-none flex-wrap gap-x-5 gap-y-1 p-0 py-1 text-sm">
            {board.entries.map((e) => (
              <li key={e.player.slug}>
                <span className="opacity-70">{e.rank}.</span> <strong>{e.player.name}</strong> {formatResult(e)}
                {e.winner && <span className="mc-sr-only"> (winner)</span>}
                {e.winner && <TrophyIcon className="ml-1 inline h-3.5 w-3.5 text-[var(--mc-trophy)]" />}
              </li>
            ))}
            {summary.puzzleDate && (
              <li>
                <Link className="mc-link" to={routes.overview(summary.puzzleDate)}>Open the day</Link>
              </li>
            )}
          </ol>
        ) : (
          <p className="m-0 text-sm">No board.</p>
        )
      }
    </Query>
  );
}
