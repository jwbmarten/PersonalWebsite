// Charts and distributions shared by the views. Each game is drawn on its own scale: scores out
// of 1,000 (rounds out of 100), Tradle in guesses with fewer better. Nothing mixes games.
import type { JSX, ReactNode } from "react";
import {
  Bar,
  BarChart,
  CartesianGrid,
  Cell,
  LabelList,
  Line,
  LineChart,
  ReferenceLine,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
  type TooltipContentProps,
} from "recharts";
import { formatDecimal, formatInteger, formatPercent, formatShortDate } from "../../../lib/memorycard/format";
import { GAME_SLUGS, GAMES, GEO_TIER_NAMES, GEO_TIER_SYMBOLS, TRADLE_X_RULE, TRADLE_X_SHORT } from "../../../lib/memorycard/games";
import {
  combinedPerformance,
  countTicks,
  geoRoundMix,
  geoTiersShown,
  historySeries,
  performanceByDay,
  scoreAxis,
  shares,
  unrecognisedGeoSymbols,
  type HistorySeriesPoint,
} from "../../../lib/memorycard/transform";
import type { AttemptsStats, Count, GameSlug, History, MapTapRound, PuzzleList, RoundSymbols } from "../../../lib/memorycard/types";
import { ChartFrame, DataTableToggle } from "../ui/ChartFrame";
import { GeoSymbol } from "../ui/GeoSymbol";
import { GameIcon } from "../ui/icons";
import { StatStrip } from "../ui/StatStrip";
import { useMediaQuery } from "../useMediaQuery";
import { animate, chart } from "../ui/chartTheme";

function puzzleLabel(key: string, date?: string): string {
  return date ? formatShortDate(date) : `#${key}`;
}

/**
 * Tradle's guesses axis: 1 to at least 7 (an X under today's limit of 6), extended if a longer
 * attempt limit produced larger failure-adjusted values. Fewer is better, so it is drawn reversed.
 */
function guessAxis(values: Array<number | null | undefined>) {
  const top = Math.max(7, Math.ceil(Math.max(0, ...values.filter((v): v is number => typeof v === "number"))));
  return { domain: [1, top] as [number, number], ticks: Array.from({ length: top }, (_, i) => i + 1) };
}

function valueAxis(game: GameSlug, values: Array<number | null | undefined>) {
  return game === "tradle"
    ? { ...guessAxis(values), reversed: true }
    : { domain: [0, 1000] as [number, number], reversed: false, ticks: [0, 200, 400, 600, 800, 1000] };
}

// --- Group performance ----------------------------------------------------------------------

const TRADLE_DASH = "7 4";

function formatGameValue(game: GameSlug, value: number | null | undefined): string {
  if (value === null || value === undefined) return "no puzzle";
  return game === "tradle" ? `${formatDecimal(value)} guesses` : formatDecimal(value);
}

/** The tooltip lists only the games that have a value on the hovered day. */
function PerformanceTooltip({ active, payload, label }: TooltipContentProps<number, string>): JSX.Element | null {
  if (!active || !payload || payload.length === 0) return null;
  const rows = payload.filter((p) => p.value !== null && p.value !== undefined);
  return (
    <div style={chart.tooltip.contentStyle} className="px-3 py-2">
      <p className="m-0 mb-1 font-bold" style={chart.tooltip.labelStyle}>{formatShortDate(String(label))}</p>
      {rows.length === 0 && <p className="m-0">No public puzzle</p>}
      {rows.map((p) => {
        const game = p.dataKey as GameSlug;
        return (
          <p key={game} className="m-0 flex items-center gap-2">
            <span className="inline-block h-[3px] w-3" style={{ background: chart.line(game) }} />
            {GAMES[game]?.name ?? String(p.name)}: <strong>{formatGameValue(game, Number(p.value))}</strong>
          </p>
        );
      })}
    </div>
  );
}

/** One game's group value per day, with days without a public puzzle left as gaps. */
/** Date labels on the x axis: sparser on narrow screens, where "Nov 24" labels would crowd. */
/** Chart tooltips, their cursor and active points, and Recharts' keyboard layer (which makes the
 *  chart focusable) from 640 px only. On phones a finger scrolling across a chart kept opening
 *  them, so there the charts are static: labels, values and the data tables carry the figures. */
function useChartInteractive(): boolean {
  return useMediaQuery("(min-width: 640px)");
}

function useDateTickGap(): number {
  return useMediaQuery("(min-width: 768px)") ? 24 : 36;
}

/** Recent performance's quieter chart styling (D111): lighter grid and axis labels, thinner lines. */
const PERF_TICK = { ...chart.axisTick, fontSize: 11.5 };
const PERF_GRID = { stroke: "var(--mc-perf-grid)", strokeDasharray: "2 5" };
const formatTick = (v: number) => v.toLocaleString("en-US");

/** A game's value axis for the performance charts: scores fitted to the values (scoreAxis),
 *  Tradle's guesses reversed (fewer is better). */
function perfAxis(game: GameSlug, values: Array<number | null | undefined>) {
  return game === "tradle" ? { ...guessAxis(values), reversed: true } : { ...scoreAxis(values), reversed: false };
}

/** The axis's meaning, in one quiet line above a single game's chart. */
function perfCaption(game: GameSlug): string {
  return game === "tradle" ? `Group average guesses (${TRADLE_X_SHORT}) · fewer is better ↑` : "Group average score";
}

export function PerformanceChart({ list, game, from, to, below }: {
  list: PuzzleList;
  game: GameSlug;
  from: string;
  to: string;
  /** Under the plot, above the data-table toggle (the Overview's easiest and hardest puzzles). */
  below?: ReactNode;
}): JSX.Element {
  const interactive = useChartInteractive();
  // Keyed by the game's slug, as in the stacked charts, so the shared tooltip can name it.
  const days = performanceByDay(list, from, to).map((d) => ({ ...d, [game]: d.value }));
  const played = days.filter((d) => d.value !== null);
  const tradle = game === "tradle";
  const axis = perfAxis(game, days.map((d) => d.value));
  const tickGap = useDateTickGap();
  const what = tradle ? `the group's average guesses (${TRADLE_X_RULE})` : "the group's average score out of 1,000";
  return (
    <ChartFrame
      height={260}
      summary={`${GAMES[game].name}: ${what} on each of ${played.length} days with public results; days without a puzzle are gaps.`}
      table={
        <div className="mc-table-wrap max-h-64">
          <table className="mc-table mc-table--compact">
            <caption className="mc-sr-only">{GAMES[game].name} group results per puzzle</caption>
            <thead>
              <tr>
                <th scope="col">Puzzle</th>
                <th scope="col" className="mc-num">{tradle ? "Avg guesses" : "Group avg"}</th>
                {tradle && <th scope="col" className="mc-num">Solved</th>}
                <th scope="col" className="mc-num">Players</th>
              </tr>
            </thead>
            <tbody>
              {played.map((p) => (
                <tr key={p.date}>
                  <th scope="row">{formatShortDate(p.date)}</th>
                  <td className="mc-num">{formatDecimal(p.value)}</td>
                  {tradle && <td className="mc-num">{formatPercent(p.solveRate)}</td>}
                  <td className="mc-num">{p.participants}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      }
      header={<p className="mc-perf__caption">{perfCaption(game)}</p>}
      below={below}
    >
      <ResponsiveContainer width="100%" height="100%">
        <LineChart accessibilityLayer={interactive} data={days} margin={{ top: 8, right: 8, bottom: 0, left: -2 }}>
          <CartesianGrid {...PERF_GRID} vertical={false} />
          <XAxis dataKey="date" tickFormatter={(d: string) => formatShortDate(d)} tick={PERF_TICK}
            axisLine={false} tickLine={false} minTickGap={tickGap} />
          <YAxis domain={axis.domain} reversed={axis.reversed} ticks={axis.ticks} interval={0} tick={PERF_TICK}
            tickFormatter={formatTick} axisLine={false} tickLine={false} width={44} />
          {interactive && <Tooltip {...chart.tooltip} content={PerformanceTooltip} />}
          <Line type="linear" dataKey={game} name={GAMES[game].name} stroke={chart.line(game)} strokeWidth={2}
            strokeDasharray={tradle ? TRADLE_DASH : undefined}
            dot={{ r: 2.25, fill: chart.line(game), strokeWidth: 0 }} activeDot={{ r: 4.5 }}
            isAnimationActive={animate()} connectNulls={false} />
        </LineChart>
      </ResponsiveContainer>
    </ChartFrame>
  );
}

/**
 * All games (D111): one compact chart per game, stacked on the same days so the dates line up
 * (the same data rows, margins and axis width in every chart; the dates are labelled under the
 * last one). Each game keeps its own scale, Tradle's reversed; nothing is combined across games.
 * Each chart is its own described graphic; `aside` puts a summary beside it (the easiest and
 * hardest puzzles), and one data table covers all three.
 */
export function PerformanceStack({ lists, from, to, aside }: {
  lists: Partial<Record<GameSlug, PuzzleList>>;
  from: string;
  to: string;
  aside?: (game: GameSlug, list: PuzzleList) => ReactNode;
}): JSX.Element {
  const interactive = useChartInteractive();
  const rows = combinedPerformance(lists, from, to);
  const games = GAME_SLUGS.filter((g) => lists[g]);
  const tickGap = useDateTickGap();
  const withData = rows.filter((r) => games.some((g) => r[g] !== null));
  return (
    <figure className="m-0 flex flex-col gap-2">
      <div className="mc-perfstack">
        {games.map((game, i) => {
          const last = i === games.length - 1;
          const values = rows.map((r) => r[game]);
          const axis = perfAxis(game, values);
          const played = values.filter((v) => v !== null).length;
          const tradle = game === "tradle";
          const what = tradle ? `average guesses (${TRADLE_X_RULE}; fewer is better)` : "average score out of 1,000";
          return (
            <div key={game} className={`mc-perfstack__row${last ? " mc-perfstack__row--axis" : ""}`}>
              <h4 className="mc-perfstack__name" style={{ color: `var(--mc-${game}-line)` }}>
                <GameIcon game={game} className="mc-perfstack__icon" />
                <span>{GAMES[game].name}</span>
                <span className="mc-perfstack__unit">{tradle ? "avg guesses" : "avg score"}</span>
              </h4>
              <div className="mc-perfstack__plot" role="img"
                aria-label={`${GAMES[game].name}: the group's ${what} on each of ${played} days with public results; days without a puzzle are gaps.`}>
                <ResponsiveContainer width="100%" height="100%">
                  <LineChart accessibilityLayer={interactive} data={rows} margin={{ top: 8, right: 8, bottom: 7, left: -2 }}>
                    <CartesianGrid {...PERF_GRID} vertical={false} />
                    <XAxis dataKey="date" hide={!last} tickFormatter={(d: string) => formatShortDate(d)} tick={PERF_TICK}
                      axisLine={false} tickLine={false} minTickGap={tickGap} height={22} />
                    <YAxis domain={axis.domain} reversed={axis.reversed} ticks={[axis.domain[0], axis.domain[1]]} interval={0}
                      tick={PERF_TICK} tickFormatter={formatTick} axisLine={false} tickLine={false} width={44} />
                    {interactive && <Tooltip {...chart.tooltip} content={PerformanceTooltip} />}
                    <Line type="linear" dataKey={game} name={GAMES[game].name} stroke={chart.line(game)} strokeWidth={2}
                      strokeDasharray={tradle ? TRADLE_DASH : undefined}
                      dot={{ r: 1.75, fill: chart.line(game), strokeWidth: 0 }} activeDot={{ r: 4 }}
                      isAnimationActive={animate()} connectNulls={false} />
                  </LineChart>
                </ResponsiveContainer>
              </div>
              {aside && <div className="mc-perfstack__aside">{aside(game, lists[game]!)}</div>}
            </div>
          );
        })}
      </div>
      <DataTableToggle table={
        <div className="mc-table-wrap max-h-64">
          <table className="mc-table mc-table--compact">
            <caption className="mc-sr-only">Group results per day, each game on its own scale</caption>
            <thead>
              <tr>
                <th scope="col">Day</th>
                {games.map((g) => (
                  <th key={g} scope="col" className="mc-num">{g === "tradle" ? "Tradle avg guesses" : `${GAMES[g].name} avg`}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {withData.map((r) => (
                <tr key={r.date}>
                  <th scope="row">{formatShortDate(r.date)}</th>
                  {games.map((g) => <td key={g} className="mc-num">{formatDecimal(r[g])}</td>)}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      } />
    </figure>
  );
}

// --- A player's history ---------------------------------------------------------------------

export function HistoryChart({ history, game }: { history: History; game: GameSlug }): JSX.Element {
  const interactive = useChartInteractive();
  const series = historySeries(history).map((p) => ({ ...p, x: puzzleLabel(p.key, p.date) }));
  const axis = valueAxis(game, series.map((p) => p.value));
  return (
    <ChartFrame
      height={250}
      summary={`${history.player.name}'s ${GAMES[game].name} results, ${series.length} puzzles, with a rolling average of the last ${history.rollingWindow}.`}
      table={<HistoryTable series={series} game={game} />}
      header={
        <ul className="mc-linekey m-0 flex list-none flex-wrap gap-x-4 gap-y-1 p-0 text-xs" aria-hidden="true">
          <li className="flex items-center gap-1.5">
            <svg width="22" height="10" viewBox="0 0 22 10"><line x1="0" y1="5" x2="22" y2="5" stroke={chart.line(game)} strokeWidth="1.5" strokeOpacity="0.55" /><circle cx="11" cy="5" r="2.5" fill={chart.line(game)} /></svg>
            Each result
          </li>
          <li className="flex items-center gap-1.5">
            <svg width="22" height="10" viewBox="0 0 22 10"><line x1="0" y1="5" x2="22" y2="5" stroke="var(--mc-chart-rolling)" strokeWidth="3" /></svg>
            Rolling average (last {history.rollingWindow})
          </li>
        </ul>
      }
    >
      <ResponsiveContainer width="100%" height="100%">
        <LineChart accessibilityLayer={interactive} data={series} margin={{ top: 10, right: 12, bottom: 0, left: -8 }}>
          <CartesianGrid {...chart.grid} vertical={false} />
          <XAxis dataKey="x" tick={chart.axisTick} axisLine={chart.axisLine} tickLine={false} minTickGap={24} />
          <YAxis domain={axis.domain} reversed={axis.reversed} ticks={axis.ticks} tick={chart.axisTick}
            axisLine={false} tickLine={false} width={44} />
          {interactive && <Tooltip {...chart.tooltip}
            formatter={(v, name, item) =>
              name === "rolling"
                ? [formatDecimal(Number(v)), `Rolling ${history.rollingWindow}`]
                : [(item.payload as HistorySeriesPoint).label, "Result"]
            } />}
          <Line type="linear" dataKey="value" name="result" stroke={chart.line(game)} strokeWidth={1.5}
            strokeOpacity={0.55} dot={{ r: 2.5, fill: chart.line(game), strokeWidth: 0 }} isAnimationActive={animate()} />
          <Line type="linear" dataKey="rolling" name="rolling" stroke="var(--mc-chart-rolling)" strokeWidth={3}
            dot={false} isAnimationActive={animate()} />
        </LineChart>
      </ResponsiveContainer>
    </ChartFrame>
  );
}

function HistoryTable({ series, game }: { series: Array<HistorySeriesPoint & { x: string }>; game: GameSlug }): JSX.Element {
  return (
    <div className="mc-table-wrap max-h-64">
      <table className="mc-table mc-table--compact">
        <caption className="mc-sr-only">Results per puzzle</caption>
        <thead>
          <tr>
            <th scope="col">Puzzle</th>
            <th scope="col" className="mc-num">{game === "tradle" ? "Guesses" : "Score"}</th>
            <th scope="col" className="mc-num">Rank</th>
            <th scope="col" className="mc-num">Rolling avg</th>
          </tr>
        </thead>
        <tbody>
          {series.map((p) => (
            <tr key={p.key}>
              <th scope="row">{p.x}</th>
              <td className="mc-num">{p.label}{p.winner ? " 🏆" : ""}</td>
              <td className="mc-num">{p.rank} of {p.participants}</td>
              <td className="mc-num">{formatDecimal(p.rolling)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

// --- GeoHistory tiers -----------------------------------------------------------------------

/** A tier's text colour on its bar segment: cream on the dark tiers, charcoal on the rest. */
function tierInk(tier: string): string | undefined {
  return tier === "perfect" || tier === "zero" ? "var(--color-cream-50)" : undefined;
}

/** A tier's name and band with its flat symbol, e.g. "🟢 Great 90–100". */
export function TierName({ tier }: { tier: string }): JSX.Element {
  const info = GEO_TIER_NAMES[tier] ?? { name: tier };
  return (
    <span className="mc-tiername">
      {GEO_TIER_SYMBOLS[tier] ? <GeoSymbol symbol={GEO_TIER_SYMBOLS[tier]} size="key" /> : <span className="mc-tiername__nosym" aria-hidden="true" />}
      <span>{info.name}</span>
      {info.band && <span className="mc-tiername__band">{info.band}</span>}
    </span>
  );
}

/** Recorded symbols the parser doesn't recognise (the "unknown" tier), listed as recorded. */
function UnrecognisedSymbols({ symbols }: { symbols?: Count[] }): JSX.Element | null {
  const odd = unrecognisedGeoSymbols(symbols ?? []);
  if (odd.length === 0) return null;
  return (
    <p className="m-0 flex flex-wrap items-center gap-x-3 gap-y-1 text-sm">
      <span className="mc-label opacity-75">Unrecognised symbols</span>
      {odd.map((s) => (
        <span key={s.key} className="inline-flex items-center gap-1 whitespace-nowrap">
          <GeoSymbol symbol={s.key} />
          <span className="mc-num font-semibold">{formatInteger(s.count)}</span>
        </span>
      ))}
    </p>
  );
}

/**
 * Overall round performance: every round of the period by tier, as one 100% bar and a legend
 * that carries the tier definitions, shares and counts. Tiers come from the recorded symbols;
 * no round scores are inferred.
 */
export function GeoTierBreakdown({ tiers, symbols }: { tiers: Count[]; symbols?: Count[] }): JSX.Element {
  const rows = shares(tiers);
  const total = tiers.reduce((sum, t) => sum + t.count, 0);
  // "Unknown symbol" is an anomaly bucket: listed only when it holds something.
  const legend = rows.filter((r) => r.key !== "unknown" || r.count > 0);
  return (
    <div className="flex flex-col gap-4">
      <div className="mc-stack" aria-hidden="true">
        {rows.filter((r) => r.count > 0).map((r) => (
          <div key={r.key} style={{ width: `${r.share}%`, background: `var(--mc-tier-${r.key})`, color: tierInk(r.key) }}
            title={`${GEO_TIER_NAMES[r.key]?.name ?? r.key}: ${formatPercent(r.share)} (${formatInteger(r.count)} rounds)`}>
            {r.share >= 8 ? `${Math.round(r.share)}%` : ""}
          </div>
        ))}
      </div>
      <table className="mc-table mc-geo-legend">
        <caption className="mc-sr-only">GeoHistory rounds by tier, of {formatInteger(total)} rounds</caption>
        <thead className="mc-sr-only">
          <tr>
            <th scope="col">Tier</th>
            <th scope="col">Share</th>
            <th scope="col">Rounds</th>
          </tr>
        </thead>
        <tbody>
          {legend.map((r) => (
            <tr key={r.key}>
              <th scope="row">
                <span className="mc-geo-legend__swatch" style={{ background: `var(--mc-tier-${r.key})` }} />
                <TierName tier={r.key} />
              </th>
              <td className="mc-num mc-geo-legend__share">{formatPercent(r.share)}</td>
              <td className="mc-num mc-geo-legend__count">{formatInteger(r.count)}</td>
            </tr>
          ))}
        </tbody>
        <tfoot>
          <tr>
            <th scope="row">All rounds</th>
            <td className="mc-num mc-geo-legend__share">100%</td>
            <td className="mc-num mc-geo-legend__count">{formatInteger(total)}</td>
          </tr>
        </tfoot>
      </table>
      <UnrecognisedSymbols symbols={symbols} />
    </div>
  );
}

/** A whole-percent segment label, or nothing when the segment is too narrow to hold one. */
function segmentLabel(share: number): string {
  return share >= 6 ? `${Math.round(share)}%` : "";
}

/** The tier colours' key: swatch, flat symbol, name and band. */
export function TierKey({ tiers }: { tiers: readonly string[] }): JSX.Element {
  return (
    <ul className="mc-tierkey" aria-label="Tiers">
      {tiers.map((t) => (
        <li key={t}>
          <span className="mc-swatch" style={{ background: `var(--mc-tier-${t})` }} aria-hidden="true" />
          <TierName tier={t} />
        </li>
      ))}
    </ul>
  );
}

/**
 * Round performance: one 100% bar per round, split by tier, with a compact legend. Exact shares
 * and counts are in each segment's tooltip and in the data table; unrecognised symbols are
 * listed in the table. Tiers only: no round scores are inferred.
 */
export function GeoRoundBars({ rounds }: { rounds: RoundSymbols[] }): JSX.Element {
  const ordered = [...rounds].sort((a, b) => a.round - b.round);
  const tiers = geoTiersShown(ordered);
  const data = ordered.map((r) => geoRoundMix(r, tiers));
  const anyOdd = data.some((r) => r.odd.length > 0);
  const name = (tier: string) => GEO_TIER_NAMES[tier]?.name ?? tier;
  const summary = `GeoHistory rounds by tier: ${data
    .map((r) => `round ${r.round}, ${r.cells.filter((c) => c.count > 0).map((c) => `${name(c.tier)} ${Math.round(c.share)}%`).join(", ")}`)
    .join("; ")}.`;
  return (
    <ChartFrame
      height={null}
      summary={summary}
      header={<TierKey tiers={tiers} />}
      table={
        <div className="mc-table-wrap">
          <table className="mc-table mc-table--compact">
            <caption className="mc-sr-only">GeoHistory tiers per round: share of the round's results (count)</caption>
            <thead>
              <tr>
                <th scope="col">Round</th>
                {tiers.map((t) => (
                  <th key={t} scope="col" className="mc-num">{name(t)}</th>
                ))}
                <th scope="col" className="mc-num">Results</th>
                {anyOdd && <th scope="col">Unrecognised</th>}
              </tr>
            </thead>
            <tbody>
              {data.map((r) => (
                <tr key={r.round}>
                  <th scope="row">R{r.round}</th>
                  {r.cells.map((c) => (
                    <td key={c.tier} className="mc-num">
                      {formatPercent(r.total ? c.share : null)} <span className="text-xs opacity-70">({formatInteger(c.count)})</span>
                    </td>
                  ))}
                  <td className="mc-num">{formatInteger(r.total)}</td>
                  {anyOdd && <td>{r.odd.map((s) => `${s.key} ${s.count}`).join(", ") || "–"}</td>}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      }
    >
      <div className="mc-roundbars">
        {data.map((r) => (
          <div key={r.round} className="mc-roundbar">
            <span className="mc-roundbar__label mc-display">R{r.round}</span>
            <div className="mc-stack mc-stack--round">
              {r.cells.filter((c) => c.count > 0).map((c) => (
                <div key={c.tier} data-size={c.share >= 20 ? "l" : c.share >= 15 ? "m" : "s"}
                  style={{ width: `${c.share}%`, background: `var(--mc-tier-${c.tier})`, color: tierInk(c.tier) }}
                  title={`Round ${r.round} · ${name(c.tier)}: ${formatPercent(c.share)} (${formatInteger(c.count)} of ${formatInteger(r.total)})`}>
                  <span>{segmentLabel(c.share)}</span>
                </div>
              ))}
            </div>
          </div>
        ))}
      </div>
    </ChartFrame>
  );
}

// --- Tradle guesses -------------------------------------------------------------------------

/** A whole-percent label; a non-zero share under 1% reads "<1%" rather than "0%". */
function percentLabel(share: number, count: number): string {
  if (count > 0 && share < 0.5) return "<1%";
  return `${Math.round(share)}%`;
}

/**
 * Tradle results by number of guesses, failures (X) last. By default each bar is a share of the
 * results in whole percent (Analysis, profiles). With {@code counts} (the Overview's single day,
 * D85) each bar is the number of players, on whole-number ticks, with both axes titled.
 */
/** Tradle's guess distribution. `strip` adds the solve rate, average and first-guess solves under
 * the plot; the Overview's game card leaves it out, as the card's own figures already give them. */
export function TradleDistribution({ attempts, height = 210, counts = false, strip = true, inset }: {
  attempts: AttemptsStats;
  /** The plot's height; null leaves it to the stylesheet (the Overview's inset panel fills its column). */
  height?: number | null;
  counts?: boolean;
  strip?: boolean;
  /** A heading that puts the chart in an inset panel (the Overview's Tradle card, D107), drawn with
   *  bolder, brighter axes and labels for that panel's surface. */
  inset?: ReactNode;
}): JSX.Element {
  const interactive = useChartInteractive();
  const rows = shares(attempts.distribution).map((r) => ({
    ...r,
    label: counts ? formatInteger(r.count) : percentLabel(r.share, r.count),
  }));
  let ticks: number[];
  if (counts) {
    ticks = countTicks(Math.max(0, ...rows.map((r) => r.count)));
  } else {
    const top = Math.max(10, Math.ceil(Math.max(0, ...rows.map((r) => r.share)) / 10) * 10);
    const step = top > 50 ? 20 : 10;
    ticks = Array.from({ length: Math.floor(top / step) + 1 }, (_, i) => i * step);
  }
  const top = ticks[ticks.length - 1];
  const players = (n: number) => `${formatInteger(n)} ${n === 1 ? "player" : "players"}`;
  // In the Daily results' raised module (D107, quieter since D114): thin axis lines in the outline
  // colour, muted ticks and axis titles, the bar values in cream and the guess counts a step larger.
  const ink = "var(--mc-chart-axis)";
  const axisTitle = { fill: ink, fontSize: inset ? 12.5 : 12, fontWeight: 600, fontFamily: "var(--mc-font-ui)" };
  const yTick = inset ? { ...chart.axisTick, fontSize: 13 } : chart.axisTick;
  const xTick = { ...chart.axisTick, ...(inset ? { fill: "var(--ink-on-panel)", fontSize: 14 } : {}), fontWeight: 700 };
  const axisLine = inset ? { stroke: "var(--mc-frame)", strokeWidth: 1 } : chart.axisLine;
  const grid = inset ? { ...chart.grid, stroke: "var(--mc-inset-chart-grid)" } : chart.grid;
  return (
    <div className="flex flex-col gap-2">
      <ChartFrame
        height={height}
        inset={inset}
        below={strip && (
          <StatStrip
            stats={[
              { label: "Solve rate", value: formatPercent(attempts.solveRate) },
              { label: "Avg guesses", value: formatDecimal(attempts.solvedAverage), note: "among solvers" },
              { label: "First-guess solves", value: formatInteger(attempts.firstGuessSolves) },
            ]}
          />
        )}
        summary={counts
          ? `Tradle: number of players by number of guesses; ${attempts.solved} solved, ${attempts.failed} failed. ${rows.map((r) => `${r.key}: ${players(r.count)}`).join(", ")}.`
          : `Tradle guesses as a share of results: ${attempts.solved} solved, ${attempts.failed} failed. ${rows.map((r) => `${r.key}: ${r.label}`).join(", ")}.`}
        table={
          <table className="mc-table mc-table--compact">
            <caption className="mc-sr-only">{counts ? "Tradle players by number of guesses" : "Tradle results by number of guesses"}</caption>
            <thead>
              <tr>
                <th scope="col">{counts ? "Number of guesses" : "Guesses"}</th>
                <th scope="col" className="mc-num">{counts ? "Number of players" : "Results"}</th>
                {!counts && <th scope="col" className="mc-num">Share</th>}
              </tr>
            </thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.key}>
                  <th scope="row">{r.key === "X" && counts ? "X (not solved)" : r.key}</th>
                  <td className="mc-num">{formatInteger(r.count)}</td>
                  {!counts && <td className="mc-num">{formatPercent(r.share)}</td>}
                </tr>
              ))}
            </tbody>
          </table>
        }
      >
        <ResponsiveContainer width="100%" height="100%">
          <BarChart accessibilityLayer={interactive} data={rows} margin={{ top: 20, right: 8, bottom: counts ? (inset ? 18 : 14) : 0, left: counts ? 8 : 0 }}>
            <CartesianGrid {...grid} vertical={false} />
            <XAxis dataKey="key" tick={inset ? xTick : { ...chart.axisTick, fontSize: 13, fontWeight: 700 }} axisLine={axisLine} tickLine={false}
              label={counts ? { value: "Number of guesses", position: "insideBottom", offset: inset ? -15 : -12, style: axisTitle } : undefined} />
            <YAxis domain={[0, top]} ticks={ticks} allowDecimals={false}
              tickFormatter={(v: number) => (counts ? formatInteger(v) : `${v}%`)} tick={yTick}
              axisLine={inset ? axisLine : false} tickLine={false} width={counts ? (inset ? 34 : 30) : 38}
              label={counts ? { value: "Number of players", angle: -90, position: "insideLeft", offset: -2, style: { ...axisTitle, textAnchor: "middle" } } : undefined} />
            {interactive && <Tooltip {...chart.tooltip}
              formatter={(v, _name, item) => counts
                ? [players(Number(v)), "Players"]
                : [`${formatPercent(Number(v))} (${(item.payload as { count: number }).count} results)`, "Share"]}
              labelFormatter={(l) => (counts && l === "X" ? "Not solved (X)" : `Guesses: ${l}`)} />}
            <Bar dataKey={counts ? "count" : "share"} isAnimationActive={false}
              stroke={inset ? "none" : "var(--color-charcoal-950)"} strokeWidth={inset ? 0 : 2}>
              {rows.map((r) => (
                <Cell key={r.key} fill={r.key === "X" ? "var(--mc-failed)" : "var(--mc-solved)"} />
              ))}
              <LabelList dataKey="label" position="top" fill={inset ? "var(--ink-on-panel)" : "var(--mc-chart-label)"} fontSize={inset ? 13.5 : 12} fontWeight={700} />
            </Bar>
          </BarChart>
        </ResponsiveContainer>
      </ChartFrame>
    </div>
  );
}

// --- MapTap rounds --------------------------------------------------------------------------

export function MapTapRoundsChart({ rounds }: { rounds: MapTapRound[] }): JSX.Element {
  const interactive = useChartInteractive();
  const rows = rounds.map((r) => ({ ...r, label: `R${r.round} ×${r.weight}` }));
  return (
    <ChartFrame
      height={240}
      header={<p className="mc-axis-title m-0">Average weighted points lost</p>}
      summary={`MapTap average weighted points lost per round: ${rows.map((r) => `${r.label} ${formatDecimal(r.averageWeightedLoss)}`).join(", ")}.`}
      table={
        <table className="mc-table mc-table--compact">
          <caption className="mc-sr-only">MapTap rounds</caption>
          <thead>
            <tr>
              <th scope="col">Round</th>
              <th scope="col" className="mc-num">Avg (of 100)</th>
              <th scope="col" className="mc-num">Perfect</th>
              <th scope="col" className="mc-num">Weighted loss</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((r) => (
              <tr key={r.round}>
                <th scope="row">{r.label}</th>
                <td className="mc-num">{formatDecimal(r.average)}</td>
                <td className="mc-num">{r.perfect}</td>
                <td className="mc-num">{formatDecimal(r.averageWeightedLoss)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      }
    >
      <ResponsiveContainer width="100%" height="100%">
        <BarChart accessibilityLayer={interactive} data={rows} margin={{ top: 24, right: 8, bottom: 0, left: -12 }} barCategoryGap="22%">
          <CartesianGrid {...chart.grid} vertical={false} />
          <XAxis dataKey="label" tick={{ ...chart.axisTick, fontSize: 12.5, fontWeight: 600 }} axisLine={chart.axisLine} tickLine={false} interval={0} />
          <YAxis tick={chart.axisTick} axisLine={false} tickLine={false} width={44} />
          <ReferenceLine y={0} stroke="var(--mc-chart-grid)" />
          {interactive && <Tooltip {...chart.tooltip} formatter={(v) => [formatDecimal(Number(v)), "Avg weighted points lost"]} />}
          <Bar dataKey="averageWeightedLoss" fill="var(--mc-tradle-line)" stroke="var(--color-charcoal-950)" strokeWidth={2}
            isAnimationActive={false}>
            <LabelList dataKey="averageWeightedLoss" position="top" fill="var(--color-cream-100)" fontSize={15} fontWeight={700}
              formatter={(v) => formatDecimal(Number(v))} />
          </Bar>
        </BarChart>
      </ResponsiveContainer>
    </ChartFrame>
  );
}

