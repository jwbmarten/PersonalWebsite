import type { CSSProperties, JSX, ReactNode } from "react";

export interface StripStat {
  label: string;
  value: string;
  /** A short qualifier under the figure ("among solvers"). */
  note?: string;
  icon: ReactNode;
  /** The icon and underline colour (a CSS colour or variable). */
  accent: string;
}

/**
 * A row of headline statistics under a chart: one lighter slate surface with evenly spaced
 * figures, each with a coloured icon, a slanted heading tag, a large value and an accent
 * underline, separated by vertical rules. Reusable on any dark panel.
 */
export function StatStrip({ stats }: { stats: StripStat[] }): JSX.Element {
  return (
    <dl className="mc-strip">
      {stats.map((s) => (
        <div key={s.label} className="mc-strip__item" style={{ "--strip-accent": s.accent } as CSSProperties}>
          <dt className="mc-strip__head">
            <span className="mc-strip__icon">{s.icon}</span>
            <span className="mc-strip__label">
              <span>{s.label}</span>
            </span>
          </dt>
          <dd className="mc-strip__value">{s.value}</dd>
          {s.note && <dd className="mc-strip__note">{s.note}</dd>}
        </div>
      ))}
    </dl>
  );
}
