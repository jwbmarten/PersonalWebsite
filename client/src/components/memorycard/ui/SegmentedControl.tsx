import type { JSX, ReactNode } from "react";

export interface SegmentOption<T extends string> {
  value: T;
  label: ReactNode;
  /** Accessible name when the label is an icon or abbreviation. */
  title?: string;
}

interface Props<T extends string> {
  /** What the group chooses, for screen readers ("Game", "Period"). */
  label: string;
  options: ReadonlyArray<SegmentOption<T>>;
  value: T;
  onChange: (value: T) => void;
  className?: string;
}

/** A row of toggle buttons (aria-pressed): reachable with Tab, chosen with Enter or Space. */
export function SegmentedControl<T extends string>({ label, options, value, onChange, className = "" }: Props<T>): JSX.Element {
  return (
    <div className={`mc-seg ${className}`} role="group" aria-label={label}>
      {options.map((option) => (
        <button
          key={option.value}
          type="button"
          aria-pressed={option.value === value}
          data-value={option.value}
          aria-label={option.title}
          title={option.title}
          onClick={() => onChange(option.value)}
        >
          <span>{option.label}</span>
        </button>
      ))}
    </div>
  );
}
