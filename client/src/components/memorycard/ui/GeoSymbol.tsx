import type { JSX } from "react";

/**
 * Flat colours for GeoHistory's circle symbols. Native colour-emoji circles are drawn by the
 * system font (with gradients, rims or shadows depending on the platform), so the heatmap draws
 * those as plain CSS discs instead. Any other symbol (the 📜 scroll, or an unknown one) is shown
 * exactly as recorded.
 */
// Restrained since D135: muted amber and green (the owner's), the rest toned to match.
const FLAT_CIRCLES: Record<string, string> = {
  "🟢": "#4fb287",
  "🟡": "#cca65e",
  "🟠": "#c98450",
  "🔴": "#c4675c",
  "🟣": "#8f78b5",
  "🔵": "#5e8bc2",
  "⚫": "#0d1318",
  "⚪": "#d8d1c2",
  "🟤": "#8a6a50",
};

/** One recorded GeoHistory symbol, decorative: the cell or key around it names the tier. */
export function GeoSymbol({ symbol, size = "cell" }: { symbol: string; size?: "cell" | "key" }): JSX.Element {
  // Variation selectors don't change which symbol it is.
  const plain = symbol.replace(/️|︎/g, "");
  const colour = FLAT_CIRCLES[plain];
  return colour ? (
    <span className={`mc-geo-symbol mc-geo-symbol--disc mc-geo-symbol--${size}${plain === "⚫" ? " mc-geo-symbol--dark" : ""}`} style={{ background: colour }} aria-hidden="true" />
  ) : (
    <span className={`mc-geo-symbol mc-geo-symbol--${size}`} aria-hidden="true">{symbol}</span>
  );
}
