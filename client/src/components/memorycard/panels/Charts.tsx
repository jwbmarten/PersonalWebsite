// Charts and distributions shared by the views. Each game is drawn on its own scale: scores out
// of 1,000 (rounds out of 100), Tradle in guesses with fewer better. Nothing mixes games.
import type { JSX } from "react";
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
} from "recharts";
import { formatDecimal, formatInteger, formatPercent, formatShortDate } from "../../../lib/memorycard/format";
import { GAMES, GEO_TIER_LABELS, MAPTAP_WEIGHTS } from "../../../lib/memorycard/games";
import {
  historySeries,
  performanceSeries,
  shares,
  type HistorySeriesPoint,
} from "../../../lib/memorycard/transform";
import type { AttemptsStats, Count, GameSlug, History, MapTapRound, PuzzleList } from "../../../lib/memorycard/types";
import { ChartFrame } from "../ui/ChartFrame";
import { animate, chart } from "../ui/chartTheme";

function puzzleLabel(key: string, date?: string): string {
  return date ? formatShortDate(date) : `#${key}`;
}

function valueAxis(game: GameSlug) {
  // Tradle: guesses 1–7 (X counts as 7), fewer is better, so the axis is reversed (best on top).
  return game === "tradle"
    ? { domain: [1, 7] as [number, number], reversed: true, ticks: [1, 2, 3, 4, 5, 6, 7] }
    : { domain: [0, 1000] as [number, number], reversed: false, ticks: [0, 200, 400, 600, 800, 1000] };
}

// --- Group performance ----------------------------------------------------------------------

export function PerformanceChart({ list, game }: { list: PuzzleList; game: GameSlug }): JSX.Element {
  const series = performanceSeries(list).map((p) => ({ ...p, label: puzzleLabel(p.key, p.date) }));
  const axis = valueAxis(game);
  const what = game === "tradle" ? "the group's average guesses (X counts as 7)" : "the group's average score out of 1,000";
  return (
    <ChartFrame
      height={230}
      summary={`${GAMES[game].name}: ${what} for each of ${series.length} puzzles.`}
      table={
        <div className="mc-table-wrap max-h-64">
          <table className="mc-table mc-table--compact">
            <caption className="mc-sr-only">{GAMES[game].name} group results per puzzle</caption>
            <thead>
              <tr>
                <th scope="col">Puzzle</th>
                <th scope="col" className="mc-num">{game === "tradle" ? "Avg guesses" : "Group avg"}</th>
                {game === "tradle" && <th scope="col" className="mc-num">Solved</th>}
                <th scope="col" className="mc-num">Players</th>
              </tr>
            </thead>
            <tbody>
              {series.map((p) => (
                <tr key={p.key}>
                  <th scope="row">{p.label}</th>
                  <td className="mc-num">{formatDecimal(p.value)}</td>
                  {game === "tradle" && <td className="mc-num">{formatPercent(p.solveRate)}</td>}
                  <td className="mc-num">{p.participants}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      }
    >
      <ResponsiveContainer width="100%" height="100%">
        <LineChart data={series} margin={{ top: 10, right: 12, bottom: 0, left: -8 }}>
          <CartesianGrid {...chart.grid} vertical={false} />
          <XAxis dataKey="label" tick={chart.axisTick} axisLine={chart.axisLine} tickLine={false} minTickGap={24} />
          <YAxis domain={axis.domain} reversed={axis.reversed} ticks={axis.ticks} tick={chart.axisTick}
            axisLine={false} tickLine={false} width={44} />
          <Tooltip {...chart.tooltip} formatter={(v) => [formatDecimal(Number(v)), game === "tradle" ? "Avg guesses" : "Group avg"]} />
          <Line type="monotone" dataKey="value" stroke={chart.line(game)} strokeWidth={2.5}
            dot={{ r: 3, fill: chart.line(game), strokeWidth: 0 }} activeDot={{ r: 5 }}
            isAnimationActive={animate()} connectNulls />
        </LineChart>
      </ResponsiveContainer>
    </ChartFrame>
  );
}

// --- A player's history ---------------------------------------------------------------------

export function HistoryChart({ history, game }: { history: History; game: GameSlug }): JSX.Element {
  const series = historySeries(history).map((p) => ({ ...p, x: puzzleLabel(p.key, p.date) }));
  const axis = valueAxis(game);
  return (
    <ChartFrame
      height={250}
      summary={`${history.player.name}'s ${GAMES[game].name} results, ${series.length} puzzles, with a rolling average of the last ${history.rollingWindow}.`}
      table={<HistoryTable series={series} game={game} />}
    >
      <ResponsiveContainer width="100%" height="100%">
        <LineChart data={series} margin={{ top: 10, right: 12, bottom: 0, left: -8 }}>
          <CartesianGrid {...chart.grid} vertical={false} />
          <XAxis dataKey="x" tick={chart.axisTick} axisLine={chart.axisLine} tickLine={false} minTickGap={24} />
          <YAxis domain={axis.domain} reversed={axis.reversed} ticks={axis.ticks} tick={chart.axisTick}
            axisLine={false} tickLine={false} width={44} />
          <Tooltip {...chart.tooltip}
            formatter={(v, name, item) =>
              name === "rolling"
                ? [formatDecimal(Number(v)), `Rolling ${history.rollingWindow}`]
                : [(item.payload as HistorySeriesPoint).label, "Result"]
            } />
          <Line type="linear" dataKey="value" name="result" stroke={chart.line(game)} strokeWidth={1.5}
            strokeOpacity={0.55} dot={{ r: 2.5, fill: chart.line(game), strokeWidth: 0 }} isAnimationActive={animate()} />
          <Line type="monotone" dataKey="rolling" name="rolling" stroke="var(--mc-chart-rolling)" strokeWidth={3}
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

export function GeoTierBreakdown({ tiers, symbols }: { tiers: Count[]; symbols?: Count[] }): JSX.Element {
  const rows = shares(tiers);
  const total = tiers.reduce((sum, t) => sum + t.count, 0);
  return (
    <div className="flex flex-col gap-3">
      <div className="mc-stack" aria-hidden="true">
        {rows.filter((r) => r.count > 0).map((r) => (
          <div key={r.key} style={{ width: `${r.share}%`, background: `var(--mc-tier-${r.key})`,
            color: r.key === "perfect" || r.key === "zero" ? "var(--color-cream-50)" : undefined }}>
            {r.share >= 8 ? `${Math.round(r.share)}%` : ""}
          </div>
        ))}
      </div>
      <table className="mc-table mc-table--compact">
        <caption className="mc-sr-only">GeoHistory rounds by tier, of {formatInteger(total)} rounds</caption>
        <tbody>
          {rows.map((r) => (
            <tr key={r.key}>
              <th scope="row" className="font-medium">
                <span className="mc-swatch mr-2" style={{ background: `var(--mc-tier-${r.key})` }} />
                {GEO_TIER_LABELS[r.key] ?? r.key}
              </th>
              <td className="mc-num">{formatPercent(r.share)}</td>
              <td className="mc-num opacity-75">({formatInteger(r.count)})</td>
            </tr>
          ))}
        </tbody>
      </table>
      {symbols && symbols.length > 0 && (
        <p className="m-0 text-sm opacity-80">
          Symbols:{" "}
          {symbols.map((s) => (
            <span key={s.key} className="mr-3 whitespace-nowrap">
              <span aria-hidden="true">{s.key}</span>
              <span className="mc-sr-only">symbol</span> {formatInteger(s.count)}
            </span>
          ))}
        </p>
      )}
    </div>
  );
}

// --- Tradle guesses -------------------------------------------------------------------------

export function TradleDistribution({ attempts, height = 210 }: { attempts: AttemptsStats; height?: number }): JSX.Element {
  const rows = shares(attempts.distribution).map((r) => ({ ...r, label: `${Math.round(r.share)}%` }));
  return (
    <div className="flex flex-col gap-2">
      <ChartFrame
        height={height}
        summary={`Tradle guesses: ${attempts.solved} solved, ${attempts.failed} failed. ${rows.map((r) => `${r.key}: ${r.count}`).join(", ")}.`}
        table={
          <table className="mc-table mc-table--compact">
            <caption className="mc-sr-only">Tradle results by number of guesses</caption>
            <thead>
              <tr>
                <th scope="col">Guesses</th>
                <th scope="col" className="mc-num">Results</th>
                <th scope="col" className="mc-num">Share</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.key}>
                  <th scope="row">{r.key}</th>
                  <td className="mc-num">{r.count}</td>
                  <td className="mc-num">{formatPercent(r.share)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        }
      >
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={rows} margin={{ top: 20, right: 8, bottom: 0, left: -18 }}>
            <CartesianGrid {...chart.grid} vertical={false} />
            <XAxis dataKey="key" tick={{ ...chart.axisTick, fontSize: 13, fontWeight: 700 }} axisLine={chart.axisLine} tickLine={false} />
            <YAxis tick={chart.axisTick} axisLine={false} tickLine={false} allowDecimals={false} width={40} />
            <Tooltip {...chart.tooltip} formatter={(v) => [String(v), "Results"]} labelFormatter={(l) => `Guesses: ${l}`} />
            <Bar dataKey="count" isAnimationActive={false} stroke="var(--color-charcoal-950)" strokeWidth={2}>
              {rows.map((r) => (
                <Cell key={r.key} fill={r.key === "X" ? "var(--mc-failed)" : "var(--mc-solved)"} />
              ))}
              <LabelList dataKey="label" position="top" fill="var(--color-cream-100)" fontSize={12} fontWeight={700} />
            </Bar>
          </BarChart>
        </ResponsiveContainer>
      </ChartFrame>
      <dl className="m-0 grid grid-cols-3 gap-2 text-center">
        <Stat label="Solve rate" value={formatPercent(attempts.solveRate)} />
        <Stat label="Avg guesses (solved)" value={formatDecimal(attempts.solvedAverage)} />
        <Stat label="First-guess solves" value={formatInteger(attempts.firstGuessSolves)} />
      </dl>
    </div>
  );
}

export function Stat({ label, value, note }: { label: string; value: string; note?: string }): JSX.Element {
  return (
    <div className="min-w-0">
      <dt className="mc-label opacity-75">{label}</dt>
      <dd className="m-0 text-xl font-bold">{value}</dd>
      {note && <dd className="m-0 text-xs opacity-70">{note}</dd>}
    </div>
  );
}

// --- MapTap rounds --------------------------------------------------------------------------

export function MapTapRoundsChart({ rounds }: { rounds: MapTapRound[] }): JSX.Element {
  const rows = rounds.map((r) => ({ ...r, label: `R${r.round} ×${r.weight}` }));
  return (
    <ChartFrame
      height={200}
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
        <BarChart data={rows} margin={{ top: 20, right: 8, bottom: 0, left: -12 }}>
          <CartesianGrid {...chart.grid} vertical={false} />
          <XAxis dataKey="label" tick={chart.axisTick} axisLine={chart.axisLine} tickLine={false} />
          <YAxis tick={chart.axisTick} axisLine={false} tickLine={false} width={44} />
          <ReferenceLine y={0} stroke="var(--mc-chart-grid)" />
          <Tooltip {...chart.tooltip} formatter={(v) => [formatDecimal(Number(v)), "Avg weighted points lost"]} />
          <Bar dataKey="averageWeightedLoss" fill="var(--mc-tradle-line)" stroke="var(--color-charcoal-950)" strokeWidth={2}
            isAnimationActive={false}>
            <LabelList dataKey="averageWeightedLoss" position="top" fill="var(--color-cream-100)" fontSize={12}
              formatter={(v) => formatDecimal(Number(v))} />
          </Bar>
        </BarChart>
      </ResponsiveContainer>
    </ChartFrame>
  );
}

export const WEIGHT_NOTE = `Round weights ×${MAPTAP_WEIGHTS.join(", ×")}: weighted loss is (100 − round score) × weight.`;
