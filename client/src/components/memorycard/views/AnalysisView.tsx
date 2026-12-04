// Analysis (/memorycard/analysis?game=&range=…): round, symbol and guess breakdowns, puzzle
// difficulty and results, and records, for one game and period.
import { Fragment, useState, type JSX } from "react";
import { Link, useSearchParams } from "react-router-dom";
import {
  formatDecimal,
  formatInteger,
  formatMediumDate,
  formatPercent,
  formatRange,
  formatResult,
} from "../../../lib/memorycard/format";
import { GAMES, GEO_TIER_LABELS, MAPTAP_WEIGHTS } from "../../../lib/memorycard/games";
import { paths } from "../../../lib/memorycard/paths";
import { routes } from "../../../lib/memorycard/routes";
import { boardsByGame } from "../../../lib/memorycard/transform";
import type { Board, Breakdown, Daily, GameSlug, PuzzleList, PuzzleSummary, Records, RoundSymbols } from "../../../lib/memorycard/types";
import { parseGame, parseRange, withParams } from "../../../lib/memorycard/urlState";
import { useDashboard } from "../context";
import { GeoTierBreakdown, MapTapRoundsChart, TradleDistribution } from "../panels/Charts";
import { RecordsList } from "../panels/PlayerPanels";
import { PlayersRoundsMatrix } from "../panels/RoundsTables";
import { ChartIcon, GameIcon, StarIcon, TrophyIcon } from "../ui/icons";
import { GeoSymbol } from "../ui/GeoSymbol";
import { Panel, type Scope } from "../ui/Panel";
import { RangePicker } from "../ui/RangePicker";
import { SegmentedControl } from "../ui/SegmentedControl";
import { Query } from "../ui/StatusState";
import { useGamesQuery } from "../useGamesQuery";
import { ViewHeader } from "../ViewHeader";
import { gameTabs as GAME_TABS } from "../ui/gameTabs";

export function AnalysisView(): JSX.Element {
  const { today } = useDashboard();
  const [params, setParams] = useSearchParams();
  const game = parseGame(params);
  const range = parseRange(params, today);
  const breakdown = useGamesQuery<Breakdown>(range.range ? paths.rounds(game, range.range) : null);
  const puzzles = useGamesQuery<PuzzleList>(range.range ? paths.puzzles(game, range.range) : null);
  const records = useGamesQuery<Records>(range.range ? paths.records(game, range.range) : null);
  const label = range.range ? formatRange(range.range.from, range.range.to) : "Custom range";
  const scope: { scope: Scope; label: string } = { scope: range.kind === "all" ? "alltime" : "period", label };
  const noResults = <span className="block px-4">No public {GAMES[game].name} results in this period.</span>;

  return (
    <div className="flex flex-col gap-6">
      <ViewHeader title="Analysis">
        <div className="flex flex-wrap items-start gap-4">
          <SegmentedControl label="Game" options={GAME_TABS} value={game}
            onChange={(g: GameSlug) => setParams(withParams(params, { game: g }))} />
          <RangePicker key={range.kind} state={range} today={today}
            onPreset={(kind) => setParams(withParams(params, { range: kind, from: null, to: null }))}
            onCustom={(from, to) => setParams(withParams(params, { range: "custom", from, to }))} />
        </div>
        <p className="m-0 text-sm text-ink-muted">{GAMES[game].scale}.</p>
      </ViewHeader>

      {range.range === null ? (
        <Panel title="Choose a period" tone="light">
          <p className="m-0">{range.problem}</p>
        </Panel>
      ) : (
        <>
          {game === "maptap" && (
            <div className="grid gap-6 xl:grid-cols-[1fr_1.3fr]">
              <Panel title="Points lost by round" icon={<ChartIcon />} scope={scope}
                footer={`Average weighted points lost per round: (100 − round score) × weight (×${MAPTAP_WEIGHTS.join(", ×")}). Late rounds count triple.`}>
                <Query query={breakdown} rows={6} isEmpty={(b) => !b.maptap} empty={noResults}>
                  {(b) => (
                    <div className="flex flex-col gap-3">
                      <MapTapRoundsChart rounds={b.maptap!.rounds} />
                      <RoundsSummary breakdown={b} />
                    </div>
                  )}
                </Query>
              </Panel>
              <Panel title="Players by round" icon={<GameIcon game="maptap" />} scope={scope} flush
                footer="Average round scores out of 100, perfect rounds (exactly 100) and weighted points lost, per player.">
                <Query query={breakdown} rows={6} isEmpty={(b) => !b.maptap} empty={noResults}>
                  {(b) => <PlayersRoundsMatrix players={b.maptap!.players} />}
                </Query>
              </Panel>
            </div>
          )}
          {game === "geohistory" && (
            <div className="grid gap-6 xl:grid-cols-[1fr_1.3fr]">
              <Panel title="Symbols and tiers" icon={<GameIcon game="geohistory" />} scope={scope}
                footer="Tiers as published: 🟢 90–100, 🟡 50–89, 🔴 1–49, ⚫ 0; 📜 is counted as perfect. Round values are never inferred.">
                <Query query={breakdown} rows={6} isEmpty={(b) => !b.geohistory} empty={noResults}>
                  {(b) => <GeoTierBreakdown tiers={b.geohistory!.tiers} symbols={b.geohistory!.symbols} />}
                </Query>
              </Panel>
              <Panel title="Tiers by round" icon={<ChartIcon />} scope={scope} flush>
                <Query query={breakdown} rows={6} isEmpty={(b) => !b.geohistory} empty={noResults}>
                  {(b) => <GeoRoundsTable rounds={b.geohistory!.rounds} />}
                </Query>
              </Panel>
            </div>
          )}
          {game === "tradle" && (
            <Panel title="Guess distribution" icon={<GameIcon game="tradle" />} scope={scope}
              footer="Fewer guesses is better. X is a failure; a missed puzzle is not counted.">
              <Query query={breakdown} rows={6} isEmpty={(b) => !b.attempts} empty={noResults}>
                {(b) => (
                  <div className="mx-auto w-full max-w-3xl">
                    <TradleDistribution attempts={b.attempts!} height={240} />
                  </div>
                )}
              </Query>
            </Panel>
          )}

          <div className="grid gap-6 xl:grid-cols-[1.5fr_1fr]">
            <Panel title="Puzzles" icon={<TrophyIcon />} tone="light" flush scope={scope}
              footer="Difficulty is rated for puzzles with 3 or more players. Open a row for its full board.">
              <Query query={puzzles} rows={8} isEmpty={(l) => l.puzzles.length === 0} empty={noResults}>
                {(list) => <PuzzleTable list={list} game={game} />}
              </Query>
            </Panel>
            <Panel title="Records" icon={<StarIcon />} scope={scope}>
              <Query query={records} rows={6}>
                {(r) => <RecordsList records={r} game={game} showPlayer />}
              </Query>
            </Panel>
          </div>
        </>
      )}
    </div>
  );
}

function RoundsSummary({ breakdown }: { breakdown: Breakdown }): JSX.Element {
  const rounds = breakdown.maptap!.rounds;
  return (
    <div className="mc-table-wrap">
    <table className="mc-table mc-table--compact">
      <caption className="mc-sr-only">MapTap rounds over {breakdown.results} results</caption>
      <thead>
        <tr>
          <th scope="col">Round</th>
          {rounds.map((r) => (
            <th key={r.round} scope="col" className="mc-num">R{r.round}</th>
          ))}
        </tr>
      </thead>
      <tbody>
        <tr>
          <th scope="row">Avg / 100</th>
          {rounds.map((r) => (
            <td key={r.round} className="mc-num">{formatDecimal(r.average)}</td>
          ))}
        </tr>
        <tr>
          <th scope="row">Perfect</th>
          {rounds.map((r) => (
            <td key={r.round} className="mc-num">{formatInteger(r.perfect)}</td>
          ))}
        </tr>
      </tbody>
    </table>
    </div>
  );
}

function GeoRoundsTable({ rounds }: { rounds: RoundSymbols[] }): JSX.Element {
  const tiers = rounds[0]?.tiers.map((t) => t.key) ?? [];
  return (
    <div className="mc-table-wrap">
      <table className="mc-table mc-table--striped">
        <caption className="mc-sr-only">GeoHistory tiers per round: share of results (count)</caption>
        <thead>
          <tr>
            <th scope="col" className="mc-sticky">Round</th>
            {tiers.map((t) => (
              <th key={t} scope="col" className="mc-num">
                <span className="mc-swatch mr-1" style={{ background: `var(--mc-tier-${t})` }} />
                {(GEO_TIER_LABELS[t] ?? t).split(" ")[0]}
              </th>
            ))}
            <th scope="col">Symbols</th>
          </tr>
        </thead>
        <tbody>
          {rounds.map((r) => {
            const total = r.tiers.reduce((sum, t) => sum + t.count, 0);
            return (
              <tr key={r.round}>
                <th scope="row" className="mc-sticky">Round {r.round}</th>
                {r.tiers.map((t) => (
                  <td key={t.key} className="mc-num">
                    {formatPercent(total ? (t.count * 100) / total : null)} <span className="text-xs opacity-60">({t.count})</span>
                  </td>
                ))}
                <td>
                  <span className="mc-sr-only">{r.symbols.map((s) => `${s.key} ${s.count}`).join(", ")}</span>
                  <span className="inline-flex items-center gap-x-2.5" aria-hidden="true">
                    {r.symbols.slice(0, 4).map((s) => (
                      <span key={s.key} className="inline-flex items-center gap-0.5">
                        <GeoSymbol symbol={s.key} />
                        {s.count}
                      </span>
                    ))}
                  </span>
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

function PuzzleTable({ list, game }: { list: PuzzleList; game: GameSlug }): JSX.Element {
  const [open, setOpen] = useState<string | null>(null);
  const hardest = new Set(list.hardest);
  const easiest = new Set(list.easiest);
  const puzzles = [...list.puzzles].reverse(); // most recent first
  return (
    <div className="mc-table-wrap max-h-[560px]">
      <table className="mc-table mc-table--striped">
        <caption className="mc-sr-only">{GAMES[game].name} puzzles, most recent first</caption>
        <thead className="sticky top-0 z-[3]">
          <tr>
            <th scope="col" className="mc-sticky">Puzzle</th>
            <th scope="col" className="mc-num">Players</th>
            <th scope="col" className="mc-num">{game === "tradle" ? "Solved" : "Group avg"}</th>
            {game === "tradle" && <th scope="col" className="mc-num">Avg guesses</th>}
            <th scope="col">Winner</th>
            <th scope="col">Difficulty</th>
          </tr>
        </thead>
        <tbody>
          {puzzles.map((p) => {
            const expanded = open === p.puzzleKey;
            return (
              <Fragment key={p.puzzleKey}>
                <tr>
                  <th scope="row" className="mc-sticky">
                    <button type="button" className="mc-sort" aria-expanded={expanded}
                      aria-label={`${expanded ? "Hide" : "Show"} the board for ${puzzleName(p, game)}`}
                      onClick={() => setOpen(expanded ? null : p.puzzleKey)}>
                      <span aria-hidden="true" className="inline-grid h-4 w-4 place-items-center border-2 border-current text-[0.65rem] leading-none">
                        {expanded ? "−" : "+"}
                      </span>
                      {puzzleName(p, game)}
                    </button>
                  </th>
                  <td className="mc-num">{p.participants}</td>
                  <td className="mc-num">{game === "tradle" ? formatPercent(p.solveRate) : formatDecimal(p.average)}</td>
                  {game === "tradle" && <td className="mc-num">{formatDecimal(p.adjustedAverage)}</td>}
                  <td>
                    {p.winners.length === 0
                      ? <span className="opacity-60">{p.participants < 2 ? "Solo" : "No winner"}</span>
                      : p.winners.map((w, i) => (
                          <Fragment key={w.slug}>
                            {i > 0 && " & "}
                            <Link className="mc-link" to={routes.player(w.slug, game)}>{w.name}</Link>
                          </Fragment>
                        ))}
                  </td>
                  <td>
                    {hardest.has(p.puzzleKey) && <span className="mc-label text-[var(--mc-loss)]">Hardest</span>}
                    {easiest.has(p.puzzleKey) && <span className="mc-label text-[var(--mc-gain)]">Easiest</span>}
                    {!p.difficultyRated && <span className="text-xs opacity-60">Not rated</span>}
                  </td>
                </tr>
                {expanded && (
                  <tr>
                    <td colSpan={game === "tradle" ? 6 : 5} className="whitespace-normal">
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
