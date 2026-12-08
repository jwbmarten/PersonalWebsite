import type { JSX } from "react";

export interface StripStat {
  label: string;
  value: string;
  /** A short qualifier under the figure ("among solvers"). */
  note?: string;
}

/**
 * A row of headline statistics under a chart, styled like the Daily results' group figures
 * (D115): one flat elevated surface with evenly spaced figures, each over a small muted label,
 * separated by thin rules. The label comes first in the markup; CSS puts the figure on top.
 */
export function StatStrip({ stats }: { stats: StripStat[] }): JSX.Element {
  return (
    <dl className="mc-strip">
      {stats.map((s) => (
        <div key={s.label} className="mc-strip__item">
          <dt className="mc-strip__label">{s.label}</dt>
          <dd className="mc-strip__value">{s.value}</dd>
          {s.note && <dd className="mc-strip__note">{s.note}</dd>}
        </div>
      ))}
    </dl>
  );
}
