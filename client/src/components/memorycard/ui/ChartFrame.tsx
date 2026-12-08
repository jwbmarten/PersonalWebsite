import { useId, useState, type JSX, type ReactNode } from "react";
import { Inset } from "./Inset";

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
  /** A heading that puts the chart in an inset panel with it (D107, the Overview's Tradle
   *  guesses); the data-table toggle and the table stay outside, under the panel. */
  inset?: ReactNode;
  children: ReactNode;
}

/**
 * Wraps a chart: the graphic is described for screen readers by `summary`, and a toggle reveals
 * the underlying data table for everyone.
 */
export function ChartFrame({ summary, table, height = 220, header, below, inset, children }: ChartFrameProps): JSX.Element {
  const graphic = (
    <>
      {header && <div className="flex flex-col gap-1.5">{header}</div>}
      <div role="img" aria-label={summary} style={height === null ? undefined : { height: `calc(${height}px * var(--mc-chart-scale, 1))` }}
        className={`w-full min-w-0${inset ? " mc-chartpanel__plot" : ""}`}>
        {children}
      </div>
      {below}
    </>
  );
  return (
    <figure className={`m-0 flex flex-col gap-2${inset ? " mc-chartframe--inset" : ""}`}>
      {inset ? (
        <Inset className="mc-chartpanel">
          {inset}
          {graphic}
        </Inset>
      ) : graphic}
      <DataTableToggle table={table} />
    </figure>
  );
}

/** A chart's data table behind a Show / Hide toggle (in a figure, as its caption): ChartFrame's,
 *  and the Overview's stacked performance charts' (D111). */
export function DataTableToggle({ table }: { table: ReactNode }): JSX.Element {
  const [showTable, setShowTable] = useState(false);
  const id = useId();
  return (
    <>
      <figcaption className="flex justify-end">
        <button
          type="button"
          className="mc-label mc-datatoggle"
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
    </>
  );
}
