import type { JSX, ReactNode } from "react";
import { Link } from "react-router-dom";
import { formatDecimal } from "../../../lib/memorycard/format";
import { GEO_TIER_LABELS } from "../../../lib/memorycard/games";
import type { HeatmapRow } from "../../../lib/memorycard/transform";
import { GeoSymbol } from "./GeoSymbol";
import { TrophyIcon } from "./icons";
import { heatStep } from "./heat";

interface HeatmapProps {
  caption: string;
  columns: string[];
  rows: HeatmapRow[];
  /** Header for the optional total column. */
  totalLabel?: string;
  decimals?: boolean;
  playerLink?: (slug: string) => string;
  footer?: ReactNode;
  /** The Overview's day heatmaps: rounded row strips, centred names and totals, the winner's
      total in yellow (styles under .mc-heat--day). */
  day?: boolean;
}

/**
 * Players × columns of values out of 100 (or of recorded GeoHistory symbols, coloured by tier).
 * It is a real table with every value or symbol printed, and each symbol's tier is spelled out
 * for screen readers, so colour is never the only carrier of the information.
 */
export function Heatmap({ caption, columns, rows, totalLabel, decimals, playerLink, day }: HeatmapProps): JSX.Element {
  return (
    <div className="mc-table-wrap">
      <table className={`mc-table mc-table--compact mc-heat${day ? " mc-heat--day" : ""}`}>
        <caption className="mc-sr-only">{caption}</caption>
        <thead>
          <tr>
            <th scope="col" className="mc-sticky">
              Player
            </th>
            {columns.map((c) => (
              <th key={c} scope="col" className="mc-center">
                {c}
              </th>
            ))}
            {totalLabel && (
              <th scope="col" className="mc-num">
                {totalLabel}
              </th>
            )}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={row.player.slug}>
              <th scope="row" className="mc-sticky">
                <span className="inline-flex items-center gap-1">
                  {row.highlight && (
                    <>
                      <TrophyIcon className="h-4 w-4 text-[var(--mc-heat-trophy,var(--accent-strong))]" />
                      <span className="mc-sr-only">Winner: </span>
                    </>
                  )}
                  {playerLink ? (
                    <Link className="mc-link" to={playerLink(row.player.slug)}>
                      {row.player.name}
                    </Link>
                  ) : (
                    row.player.name
                  )}
                </span>
              </th>
              {row.symbols?.map((cell, i) => (
                <td key={i} className="mc-heat__cell mc-heat__cell--symbol" style={{ background: `var(--mc-geo-cell-${cell.tier})` }}>
                  <GeoSymbol symbol={cell.symbol} />
                  <span className="mc-sr-only">{GEO_TIER_LABELS[cell.tier] ?? cell.tier}</span>
                </td>
              ))}
              {!row.symbols && row.values.map((value, i) => (
                <td
                  key={i}
                  className="mc-heat__cell"
                  style={value === null ? undefined : { background: `var(--mc-heat-${heatStep(value)})` }}
                >
                  {value === null ? "–" : decimals ? formatDecimal(value) : value}
                  {row.labels?.[i] && (
                    <span className="mc-heat__emoji" aria-hidden="true">
                      {row.labels[i]}
                    </span>
                  )}
                </td>
              ))}
              {totalLabel && (
                <td className={`mc-num font-bold mc-heat__total${row.highlight ? " mc-heat__total--win" : ""}`}>
                  {row.total ?? "–"}
                </td>
              )}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
