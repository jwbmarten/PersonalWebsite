import { useId, useState, type JSX, type ReactNode } from "react";

interface ChartFrameProps {
  /** A one-sentence description of what the chart shows, read in place of the graphic. */
  summary: string;
  /** The same data as a table: the chart's accessible alternative, also shown on request. */
  table: ReactNode;
  /** The plot's height in px; null lets the content set it (charts drawn with HTML). */
  height?: number | null;
  /** Shown above the plot: a colour key and axis titles. Not part of the graphic's summary. */
  header?: ReactNode;
  /** Shown under the plot and above the data-table toggle, e.g. a StatStrip. */
  below?: ReactNode;
  children: ReactNode;
}

/**
 * Wraps a chart: the graphic is described for screen readers by `summary`, and a toggle reveals
 * the underlying data table for everyone.
 */
export function ChartFrame({ summary, table, height = 220, header, below, children }: ChartFrameProps): JSX.Element {
  const [showTable, setShowTable] = useState(false);
  const id = useId();
  return (
    <figure className="m-0 flex flex-col gap-2">
      {header && <div className="flex flex-col gap-1.5">{header}</div>}
      <div role="img" aria-label={summary} style={height === null ? undefined : { height: `calc(${height}px * var(--mc-chart-scale, 1))` }} className="w-full min-w-0">
        {children}
      </div>
      {below}
      <figcaption className="flex justify-end">
        <button
          type="button"
          className="mc-label underline decoration-2 underline-offset-4 opacity-80 hover:opacity-100"
          aria-expanded={showTable}
          aria-controls={id}
          onClick={() => setShowTable((v) => !v)}
        >
          {showTable ? "Hide data table" : "Show data table"}
        </button>
      </figcaption>
      <div id={id} hidden={!showTable}>
        {table}
      </div>
    </figure>
  );
}
