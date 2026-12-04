import { useId, useState, type FormEvent, type JSX } from "react";
import { customRangeProblem, MAX_RANGE_DAYS, type RangeKind } from "../../../lib/memorycard/ranges";
import type { RangeState } from "../../../lib/memorycard/urlState";
import { SegmentedControl } from "./SegmentedControl";

const KINDS: Array<{ value: RangeKind; label: string }> = [
  { value: "7d", label: "Last 7 days" },
  { value: "30d", label: "Last 30 days" },
  { value: "all", label: "All time" },
  { value: "custom", label: "Custom" },
];

interface Props {
  state: RangeState;
  today: string;
  onPreset: (kind: Exclude<RangeKind, "custom">) => void;
  onCustom: (from: string, to: string) => void;
}

/** The period presets (ending today in New York) and a validated custom range of up to 366 days. */
export function RangePicker({ state, today, onPreset, onCustom }: Props): JSX.Element {
  const [custom, setCustom] = useState(state.kind === "custom");
  const [from, setFrom] = useState(state.from ?? "");
  const [to, setTo] = useState(state.to ?? today);
  const [problem, setProblem] = useState<string | null>(null);
  const id = useId();

  const submit = (event: FormEvent) => {
    event.preventDefault();
    const issue = customRangeProblem(from || undefined, to || undefined);
    setProblem(issue);
    if (!issue) onCustom(from, to);
  };

  return (
    <div className="flex flex-col gap-2">
      <SegmentedControl
        label="Period"
        options={KINDS}
        value={custom ? "custom" : state.kind}
        onChange={(kind) => {
          if (kind === "custom") setCustom(true);
          else {
            setCustom(false);
            onPreset(kind);
          }
        }}
      />
      {custom && (
        <form className="flex flex-wrap items-end gap-2 text-sm" onSubmit={submit} noValidate>
          <label className="flex flex-col" htmlFor={`${id}-from`}>
            <span className="mc-label">From</span>
            <input id={`${id}-from`} className="mc-input" type="date" value={from} max={today}
              onChange={(e) => setFrom(e.target.value)} />
          </label>
          <label className="flex flex-col" htmlFor={`${id}-to`}>
            <span className="mc-label">To</span>
            <input id={`${id}-to`} className="mc-input" type="date" value={to} max={today}
              onChange={(e) => setTo(e.target.value)} />
          </label>
          <button type="submit" className="mc-button mc-slant">Apply</button>
          <span className="w-full text-xs opacity-75">Up to {MAX_RANGE_DAYS} days.</span>
          {(problem ?? state.problem) && (
            <span role="alert" className="w-full font-bold text-[var(--color-wine-600)]">
              {problem ?? state.problem}
            </span>
          )}
        </form>
      )}
    </div>
  );
}
