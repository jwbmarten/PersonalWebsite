import { useId, type JSX } from "react";
import { RANKING_LABELS, RANKING_METHODS, type RankingMethod } from "../../../lib/memorycard/ranking";
import { SegmentedControl } from "./SegmentedControl";

const OPTIONS = RANKING_METHODS.map((value) => ({ value, label: RANKING_LABELS[value] }));

/**
 * The Leaderboards page's one ranking selector (D125): a muted "Rank by" and the two methods, in
 * the timeframe's segments. It ranks all three tables, and the Overview and profiles follow.
 */
export function RankingPicker({ value, onChange }: {
  value: RankingMethod;
  onChange: (method: RankingMethod) => void;
}): JSX.Element {
  const id = useId();
  return (
    <div className="mc-rankby">
      <span id={id} className="mc-rankby__label">Rank by</span>
      <SegmentedControl className="mc-seg--large mc-seg--rankby" label="Rank by" labelledBy={id} options={OPTIONS}
        value={value} onChange={onChange} />
    </div>
  );
}
