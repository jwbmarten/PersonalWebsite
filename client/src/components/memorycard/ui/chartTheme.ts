// Recharts styling from the dashboard tokens. Charts sit on dark panels in both themes.

/** Recharts props built from the dashboard tokens (dark panels in both themes). */
export const chart = {
  grid: { stroke: "var(--mc-chart-grid)", strokeDasharray: "3 4" },
  axisTick: { fill: "var(--mc-chart-axis)", fontSize: 12.5, fontFamily: "var(--mc-font-data)" },
  axisLine: { stroke: "var(--mc-chart-grid)" },
  tooltip: {
    contentStyle: {
      background: "var(--color-charcoal-950)",
      border: "2px solid var(--color-sun-500)",
      borderRadius: 0,
      color: "var(--color-cream-100)",
      fontFamily: "var(--mc-font-data)",
      fontSize: 12,
    },
    labelStyle: { color: "var(--color-sun-300)", fontWeight: 700 },
    itemStyle: { color: "var(--color-cream-100)" },
    cursor: { stroke: "var(--color-sun-500)", strokeWidth: 1, fill: "rgb(245 233 206 / 0.06)" },
  },
  line: (game: string) => `var(--mc-${game}-line)`,
};

/** Recharts animates on mount; skip it for viewers who prefer reduced motion. */
export function animate(): boolean {
  return typeof window === "undefined" || !window.matchMedia("(prefers-reduced-motion: reduce)").matches;
}
