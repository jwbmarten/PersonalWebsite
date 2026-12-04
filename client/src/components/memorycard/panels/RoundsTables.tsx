// MapTap round tables. Only averages out of 100 get the heat colours; counts and weighted losses
// are printed plainly, so the colour scale always means "round score out of 100".
import { useState, type JSX } from "react";
import { formatDecimal, formatInteger } from "../../../lib/memorycard/format";
import { MAPTAP_WEIGHTS } from "../../../lib/memorycard/games";
import { routes } from "../../../lib/memorycard/routes";
import type { PlayerRounds } from "../../../lib/memorycard/types";
import { Heatmap } from "../ui/Heatmap";
import { heatStep } from "../ui/heat";
import { SegmentedControl } from "../ui/SegmentedControl";

const ROUND_HEADERS = MAPTAP_WEIGHTS.map((w, i) => `R${i + 1} ×${w}`);

type Metric = "average" | "perfect" | "loss";
const METRICS: Array<{ value: Metric; label: string }> = [
  { value: "average", label: "Avg / 100" },
  { value: "perfect", label: "Perfect" },
  { value: "loss", label: "Weighted loss" },
];

/** Players × rounds, for one metric at a time (Analysis). */
export function PlayersRoundsMatrix({ players }: { players: PlayerRounds[] }): JSX.Element {
  const [metric, setMetric] = useState<Metric>("average");
  return (
    <div className="flex flex-col gap-2">
      <div className="px-3 pt-3">
        <SegmentedControl label="Round metric" options={METRICS} value={metric} onChange={setMetric} />
      </div>
      {metric === "average" ? (
        <Heatmap caption="Average MapTap round scores by player, out of 100" columns={ROUND_HEADERS} decimals
          rows={players.map((p) => ({ player: p.player, values: p.averages, total: String(p.results) }))}
          totalLabel="Results" playerLink={(slug) => routes.player(slug, "maptap")} />
      ) : (
        <div className="mc-table-wrap">
          <table className="mc-table mc-table--compact mc-table--striped">
            <caption className="mc-sr-only">
              {metric === "perfect" ? "Perfect MapTap rounds by player" : "Average weighted points lost per MapTap round, by player"}
            </caption>
            <thead>
              <tr>
                <th scope="col" className="mc-sticky">Player</th>
                {ROUND_HEADERS.map((h) => (
                  <th key={h} scope="col" className="mc-num">{h}</th>
                ))}
                <th scope="col" className="mc-num">Results</th>
              </tr>
            </thead>
            <tbody>
              {players.map((p) => (
                <tr key={p.player.slug}>
                  <th scope="row" className="mc-sticky">{p.player.name}</th>
                  {(metric === "perfect" ? p.perfect : p.averageWeightedLoss).map((v, i) => (
                    <td key={i} className="mc-num">{metric === "perfect" ? formatInteger(v) : formatDecimal(v)}</td>
                  ))}
                  <td className="mc-num opacity-75">{p.results}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}

/** One player's rounds: average (coloured), perfect rounds and weighted loss (Players). */
export function PlayerRoundsTable({ rounds }: { rounds: PlayerRounds }): JSX.Element {
  return (
    <div className="mc-table-wrap">
      <table className="mc-table mc-table--compact mc-heat mc-rounds">
        <caption className="mc-sr-only">{rounds.player.name}'s MapTap rounds over {rounds.results} results</caption>
        <thead>
          <tr>
            <th scope="col" className="mc-sticky">Round</th>
            {MAPTAP_WEIGHTS.map((w, i) => (
              <th key={i} scope="col" className="mc-center">
                <span className="mc-rounds__round">R{i + 1}</span>{" "}
                <span className="mc-rounds__weight">×{w}<span className="mc-sr-only"> weight</span></span>
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          <tr>
            <th scope="row" className="mc-sticky">Average / 100</th>
            {rounds.averages.map((v, i) => (
              <td key={i} className="mc-heat__cell" style={v === null ? undefined : { background: `var(--mc-heat-${heatStep(v)})` }}>
                {formatDecimal(v)}
              </td>
            ))}
          </tr>
          <tr>
            <th scope="row" className="mc-sticky">Perfect rounds</th>
            {rounds.perfect.map((v, i) => (
              <td key={i} className="mc-center">{formatInteger(v)}</td>
            ))}
          </tr>
          <tr>
            <th scope="row" className="mc-sticky">Weighted loss</th>
            {rounds.averageWeightedLoss.map((v, i) => (
              <td key={i} className="mc-center">{formatDecimal(v)}</td>
            ))}
          </tr>
        </tbody>
      </table>
    </div>
  );
}
