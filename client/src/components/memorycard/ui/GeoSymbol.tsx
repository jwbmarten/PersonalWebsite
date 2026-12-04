import type { JSX } from "react";

/**
 * Flat colours for GeoHistory's circle symbols. Native colour-emoji circles are drawn by the
 * system font (with gradients, rims or shadows depending on the platform), so the heatmap draws
 * those as plain CSS discs instead. Any other symbol (the 📜 scroll, or an unknown one) is shown
 * exactly as recorded.
 */
const FLAT_CIRCLES: Record<string, string> = {
  "🟢": "#2f9e5c",
  "🟡": "#f2b705",
  "🟠": "#f0801a",
  "🔴": "#d8392b",
  "🟣": "#8a4fc4",
  "🔵": "#2f6fd1",
  "⚫": "#1d1d1d",
  "⚪": "#f4f1ea",
  "🟤": "#7a4b2a",
};

/** One recorded GeoHistory symbol, decorative: the cell or key around it names the tier. */
export function GeoSymbol({ symbol, size = "cell" }: { symbol: string; size?: "cell" | "key" }): JSX.Element {
  // Variation selectors don't change which symbol it is.
  const colour = FLAT_CIRCLES[symbol.replace(/️|︎/g, "")];
  return colour ? (
    <span className={`mc-geo-symbol mc-geo-symbol--disc mc-geo-symbol--${size}`} style={{ background: colour }} aria-hidden="true" />
  ) : (
    <span className={`mc-geo-symbol mc-geo-symbol--${size}`} aria-hidden="true">{symbol}</span>
  );
}
