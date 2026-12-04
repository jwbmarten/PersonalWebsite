// Round tables. MapTap: only averages out of 100 get the heat colours (the Overview heatmap's
// fixed bands), counts and weighted losses are printed plainly, so the colour scale always means
// "round score out of 100". GeoHistory: shares of each tier per round, tinted in the tier's colour.
import { Fragment, useId, useState, type CSSProperties, type JSX } from "react";
import { Link } from "react-router-dom";
import { formatDecimal, formatInteger, formatPercent } from "../../../lib/memorycard/format";
import { GEO_TIER_LABELS, GEO_TIER_NAMES, GEO_TIER_SYMBOLS, MAPTAP_WEIGHTS } from "../../../lib/memorycard/games";
import { routes } from "../../../lib/memorycard/routes";
import { geoRoundMix, geoRoundTiers, geoTiersShown, guessMix, type GeoRoundMix, type GeoTierRoundCell, type GuessMixRow } from "../../../lib/memorycard/transform";
import type { LeaderboardEntry, PlayerRoundSymbols, PlayerRounds, RoundSymbols } from "../../../lib/memorycard/types";
import { TierKey } from "./Charts";
import { GeoSymbol } from "../ui/GeoSymbol";
import { Heatmap } from "../ui/Heatmap";
import { heatStep } from "../ui/heat";
import { SegmentedControl } from "../ui/SegmentedControl";

const ROUND_HEADERS = MAPTAP_WEIGHTS.map((w, i) => `R${i + 1} ×${w}`);

type Metric = "average" | "perfect" | "loss";
const METRICS: Array<{ value: Metric; label: string }> = [
  { value: "average", label: "Average / 100" },
  { value: "perfect", label: "Perfect rounds" },
  { value: "loss", label: "Weighted loss" },
];

/** Players × rounds, for one metric at a time (Analysis). */
export function PlayersRoundsMatrix({ players }: { players: PlayerRounds[] }): JSX.Element {
  const [metric, setMetric] = useState<Metric>("average");
  return (
    <div className="mc-pbr flex flex-col gap-2">
      <div className="mc-metric">
        <span className="mc-metric__label mc-display" aria-hidden="true">Show</span>
        <SegmentedControl className="mc-seg--large" label="Round metric" options={METRICS} value={metric} onChange={setMetric} />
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

/** "Great 35% (8 of 23)" for each tier a round holds. */
function mixText(mix: GeoRoundMix): string {
  return mix.cells
    .filter((c) => c.count > 0)
    .map((c) => `${GEO_TIER_NAMES[c.tier]?.name ?? c.tier} ${formatPercent(c.share)} (${formatInteger(c.count)} of ${formatInteger(mix.total)})`)
    .join(" · ");
}

/**
 * GeoHistory players × rounds (Analysis): each cell is the player's tier mix for that round as a
 * small 100% bar in the tier colours. Shares and counts are in each cell's tooltip, its screen
 * reader text and the data table; the symbols carry tiers, not scores, so none are shown.
 */
export function GeoPlayersRounds({ players }: { players: PlayerRoundSymbols[] }): JSX.Element {
  const [showTable, setShowTable] = useState(false);
  const tableId = useId();
  const tiers = geoTiersShown(players.flatMap((p) => p.rounds));
  const rows = players.map((p) => ({
    player: p.player,
    results: p.results,
    rounds: [...p.rounds].sort((a, b) => a.round - b.round).map((r) => geoRoundMix(r, tiers)),
  }));
  const roundCount = Math.max(5, ...rows.map((r) => r.rounds.length));
  const roundNumbers = Array.from({ length: roundCount }, (_, i) => i + 1);
  const anyOdd = rows.some((r) => r.rounds.some((m) => m.odd.length > 0));
  const name = (tier: string) => GEO_TIER_NAMES[tier]?.name ?? tier;
  return (
    <div className="mc-pbr flex flex-col gap-2">
      <div className="mc-metric mc-metric--key">
        <TierKey tiers={tiers} />
      </div>
      <div className="mc-table-wrap">
        <table className="mc-table mc-table--compact mc-heat mc-geopbr">
          <caption className="mc-sr-only">GeoHistory tiers by round and player, as a share of each player's results</caption>
          <thead>
            <tr>
              <th scope="col" className="mc-sticky">Player</th>
              {roundNumbers.map((n) => (
                <th key={n} scope="col" className="mc-center">R{n}</th>
              ))}
              <th scope="col" className="mc-num">Results</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr key={row.player.slug}>
                <th scope="row" className="mc-sticky">
                  <Link className="mc-link" to={routes.player(row.player.slug, "geohistory")}>{row.player.name}</Link>
                </th>
                {roundNumbers.map((n) => {
                  const mix = row.rounds.find((m) => m.round === n);
                  if (!mix || mix.total === 0) {
                    return <td key={n} className="mc-geopbr__cell mc-center">–</td>;
                  }
                  const text = mixText(mix);
                  return (
                    <td key={n} className="mc-geopbr__cell" title={`${row.player.name} · R${n}: ${text}`}>
                      <span className="mc-ministack" aria-hidden="true">
                        {mix.cells.filter((c) => c.count > 0).map((c) => (
                          <span key={c.tier} style={{ width: `${c.share}%`, background: `var(--mc-tier-${c.tier})` }} />
                        ))}
                      </span>
                      <span className="mc-sr-only">{text}</span>
                    </td>
                  );
                })}
                <td className="mc-num font-bold">{formatInteger(row.results)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <div className="mc-geopbr__foot">
        <button type="button" className="mc-label underline decoration-2 underline-offset-4 opacity-80 hover:opacity-100"
          aria-expanded={showTable} aria-controls={tableId} onClick={() => setShowTable((v) => !v)}>
          {showTable ? "Hide data table" : "Show data table"}
        </button>
      </div>
      <div id={tableId} hidden={!showTable} className="mc-geopbr__data">
        <div className="mc-table-wrap">
          <table className="mc-table mc-table--compact mc-table--striped">
            <caption className="mc-sr-only">GeoHistory tiers per player and round: share of the round's results (count)</caption>
            <thead>
              <tr>
                <th scope="col">Player</th>
                <th scope="col">Round</th>
                {tiers.map((t) => (
                  <th key={t} scope="col" className="mc-num">{name(t)}</th>
                ))}
                <th scope="col" className="mc-num">Results</th>
                {anyOdd && <th scope="col">Unrecognised</th>}
              </tr>
            </thead>
            <tbody>
              {rows.map((row) => (
                <Fragment key={row.player.slug}>
                  {row.rounds.map((mix, i) => (
                    <tr key={mix.round}>
                      {i === 0 && <th scope="rowgroup" rowSpan={row.rounds.length}>{row.player.name}</th>}
                      <th scope="row">R{mix.round}</th>
                      {mix.cells.map((c) => (
                        <td key={c.tier} className="mc-num">
                          {formatPercent(mix.total ? c.share : null)} <span className="text-xs opacity-70">({formatInteger(c.count)})</span>
                        </td>
                      ))}
                      <td className="mc-num">{formatInteger(mix.total)}</td>
                      {anyOdd && <td>{mix.odd.map((o) => `${o.key} ${o.count}`).join(", ") || "–"}</td>}
                    </tr>
                  ))}
                </Fragment>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}

// --- Tradle guesses by player ----------------------------------------------------------------

/**
 * A guess count's colour: a progressive scale from dark green (first guess) through lighter
 * greens, yellow and orange, with red for X. Puzzles allowing more than six guesses stretch the
 * scale (blending its steps) rather than repeating colours.
 */
function guessColour(key: string, max: number): CSSProperties {
  if (key === "X") return { background: "var(--mc-guess-x)", color: "var(--color-cream-50)" };
  const t = max <= 1 ? 0 : ((Number(key) - 1) * 5) / (max - 1);
  const lo = Math.floor(t);
  const hi = Math.ceil(t);
  const background = lo === hi
    ? `var(--mc-guess-${lo})`
    : `color-mix(in oklab, var(--mc-guess-${lo}) ${Math.round((1 - (t - lo)) * 100)}%, var(--mc-guess-${hi}))`;
  return { background, color: t < 0.5 ? "var(--color-cream-50)" : undefined };
}

function guessName(key: string): string {
  return key === "X" ? "X (failed)" : key === "1" ? "1 guess" : `${key} guesses`;
}

/** A whole-percent label; a non-zero share under 1% reads "<1%". */
function wholePercentLabel(share: number): string {
  return share > 0 && share < 0.5 ? "<1%" : `${Math.round(share)}%`;
}

function guessText(row: GuessMixRow): string {
  return row.cells
    .filter((c) => c.count > 0)
    .map((c) => `${guessName(c.key)} ${formatPercent(c.share)} (${formatInteger(c.count)} of ${formatInteger(row.results)})`)
    .join(" · ");
}

/**
 * Tradle guesses by player (Analysis): each public player with results in the period, with their
 * guess distribution as a 100% bar (solves by guess count, then X for failures; missed puzzles
 * are not results) and their result count. Shares are labelled where a segment has room; exact
 * shares and counts are in each bar's tooltip, its screen reader text and the data table.
 */
export function GuessesByPlayer({ entries }: { entries: LeaderboardEntry[] }): JSX.Element {
  const [showTable, setShowTable] = useState(false);
  const tableId = useId();
  const { keys, rows } = guessMix(entries);
  const max = keys.length - 1;
  return (
    <div className="mc-pbr flex flex-col gap-2">
      <div className="mc-table-wrap">
        <table className="mc-table mc-table--compact mc-heat mc-guesses">
          <caption className="mc-sr-only">Tradle guesses by player, as a share of each player's results</caption>
          <colgroup>
            <col className="mc-guesses__player" />
            <col />
            <col className="mc-guesses__results" />
          </colgroup>
          <thead>
            <tr>
              <th scope="col" className="mc-sticky">Player</th>
              <th scope="col">Guesses <span className="mc-guesses__sub">share of results</span></th>
              <th scope="col" className="mc-num">Results</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => {
              const text = guessText(row);
              return (
                <tr key={row.player.slug}>
                  <th scope="row" className="mc-sticky">
                    <Link className="mc-link" to={routes.player(row.player.slug, "tradle")}>{row.player.name}</Link>
                  </th>
                  <td className="mc-guesses__cell" title={`${row.player.name}: ${text}`}>
                    <div className="mc-guessbar" aria-hidden="true">
                      {row.cells.filter((c) => c.count > 0).map((c) => (
                        <div key={c.key} style={{ width: `${c.share}%`, ...guessColour(c.key, max) }}
                          data-size={c.share >= 22 ? "l" : c.share >= 14 ? "m" : c.share >= 8 ? "s" : undefined}>
                          <span>{wholePercentLabel(c.share)}</span>
                        </div>
                      ))}
                    </div>
                    <span className="mc-sr-only">{text}</span>
                  </td>
                  <td className="mc-num font-bold">{formatInteger(row.results)}</td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
      <div className="mc-guesses__foot">
        <ul className="mc-guesskey" aria-label="Guesses">
          {keys.map((k) => (
            <li key={k}>
              <span className="mc-swatch" style={{ background: guessColour(k, max).background }} aria-hidden="true" />
              {k === "X" ? <span>X <span className="mc-guesskey__note">failed</span></span> : <span>{k}</span>}
            </li>
          ))}
        </ul>
        <button type="button" className="mc-label underline decoration-2 underline-offset-4 opacity-80 hover:opacity-100"
          aria-expanded={showTable} aria-controls={tableId} onClick={() => setShowTable((v) => !v)}>
          {showTable ? "Hide data table" : "Show data table"}
        </button>
      </div>
      <div id={tableId} hidden={!showTable} className="mc-geopbr__data">
        <div className="mc-table-wrap">
          <table className="mc-table mc-table--compact mc-table--striped">
            <caption className="mc-sr-only">Tradle guesses per player: count (share of the player's results)</caption>
            <thead>
              <tr>
                <th scope="col">Player</th>
                {keys.map((k) => (
                  <th key={k} scope="col" className="mc-num">{k}</th>
                ))}
                <th scope="col" className="mc-num">Results</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((row) => (
                <tr key={row.player.slug}>
                  <th scope="row">{row.player.name}</th>
                  {row.cells.map((c) => (
                    <td key={c.key} className="mc-num">
                      {formatInteger(c.count)} <span className="text-xs opacity-70">({formatPercent(c.share)})</span>
                    </td>
                  ))}
                  <td className="mc-num">{formatInteger(row.results)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}

/**
 * One player's rounds: average (coloured on the Overview heatmap's fixed bands, the same for
 * every player), perfect rounds and weighted loss (Players).
 */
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

/** A whole percent; a non-zero share under 1% reads "<1%" rather than "0%". */
function wholePercent(cell: GeoTierRoundCell): string {
  if (cell.share === null) return "–";
  if (cell.count > 0 && cell.share < 0.5) return "<1%";
  return `${Math.round(cell.share)}%`;
}

/**
 * A cell's tint: from the theme's base towards the tier's heatmap colour (the Overview's
 * GeoHistory cells), stronger for a larger share. Every step stays between two colours that
 * already carry the cell text (charcoal in paper, cream in night), so it stays readable.
 */
function tierTint(tier: string, cell: GeoTierRoundCell): CSSProperties | undefined {
  if (!cell.count || cell.share === null) return undefined;
  const strength = Math.min(100, Math.round(20 + cell.share * 1.25));
  return { background: `color-mix(in srgb, var(--mc-geo-cell-${tier}) ${strength}%, var(--mc-geo-mix))` };
}

/**
 * One player's GeoHistory rounds: for each tier, its share of each round's results. Shares only
 * report tier symbols, so no round scores or averages are shown or estimated.
 */
export function PlayerGeoRoundsTable({ rounds, results, name }: { rounds: RoundSymbols[]; results: number; name: string }): JSX.Element {
  const rows = geoRoundTiers(rounds);
  const count = rows[0]?.cells.length ?? 0;
  return (
    <div className="mc-table-wrap">
      <table className="mc-table mc-table--compact mc-heat mc-rounds mc-georounds">
        <caption className="mc-sr-only">
          {name}'s GeoHistory tiers by round, as a share of {formatInteger(results)} results
        </caption>
        <thead>
          <tr>
            <th scope="col" className="mc-sticky">Tier</th>
            {Array.from({ length: count }, (_, i) => (
              <th key={i} scope="col" className="mc-center">
                <span className="mc-rounds__round">R{i + 1}</span>
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map(({ tier, cells }) => (
            <tr key={tier}>
              <th scope="row" className="mc-sticky">
                <span className="mc-georounds__tier">
                  <span className="mc-geo-key__swatch" style={{ background: `var(--mc-geo-cell-${tier})` }} aria-hidden="true">
                    {GEO_TIER_SYMBOLS[tier] && <GeoSymbol symbol={GEO_TIER_SYMBOLS[tier]} size="key" />}
                  </span>
                  <span>{GEO_TIER_NAMES[tier]?.name ?? tier}</span>
                  {GEO_TIER_NAMES[tier]?.band && <span className="mc-rounds__weight">{GEO_TIER_NAMES[tier].band}</span>}
                </span>
                <span className="mc-sr-only"> ({GEO_TIER_LABELS[tier] ?? tier})</span>
              </th>
              {cells.map((cell, i) => (
                <td key={i} className={`mc-heat__cell${cell.count ? "" : " mc-georounds__none"}`} style={tierTint(tier, cell)}>
                  {wholePercent(cell)}
                  <span className="mc-sr-only"> ({formatInteger(cell.count)} of {formatInteger(cell.total)})</span>
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
