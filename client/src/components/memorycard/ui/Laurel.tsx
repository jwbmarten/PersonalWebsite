// A laurel half-wreath: a curved stem with almond leaves along it, drawn from geometry (no
// artwork). The left half opens to the right, like "("; `side="right"` mirrors it. It inherits
// `currentColor`, so its tone is set in CSS. Decorative only: always aria-hidden.
import type { JSX } from "react";

const W = 40;
const H = 64;
const CX = 37; // the arc's centre, right of the stem
const CY = 32;
const R = 29;
const FROM = 112; // degrees: the stem's foot (bottom) ...
const TO = 246; // ... and its tip (top)
const LEAVES = 6; // pairs along the stem

type Point = [number, number];

const rad = (deg: number) => (deg * Math.PI) / 180;
const at = (deg: number): Point => [CX + R * Math.cos(rad(deg)), CY + R * Math.sin(rad(deg))];
const f = (n: number) => n.toFixed(2);

/** An almond leaf from `base`, pointing along `dir` (a unit vector), `len` long, `width` wide. */
function leaf(base: Point, dir: Point, len: number, width: number): string {
  const [x, y] = base;
  const [dx, dy] = dir;
  const tip: Point = [x + dx * len, y + dy * len];
  const mid: Point = [x + (dx * len) / 2, y + (dy * len) / 2];
  const n: Point = [-dy * width, dx * width];
  return `M${f(x)} ${f(y)}Q${f(mid[0] + n[0])} ${f(mid[1] + n[1])} ${f(tip[0])} ${f(tip[1])}`
    + `Q${f(mid[0] - n[0])} ${f(mid[1] - n[1])} ${f(x)} ${f(y)}Z`;
}

/** The leaves' path, computed once: outer and inner leaves alternate along the stem. */
const PATH = (() => {
  const parts: string[] = [];
  for (let i = 0; i < LEAVES; i++) {
    const t = (i + 0.5) / LEAVES;
    const deg = FROM + 8 + t * (TO - FROM - 14);
    const base = at(deg);
    const tangent: Point = [-Math.sin(rad(deg)), Math.cos(rad(deg))]; // growing towards the tip
    const radial: Point = [Math.cos(rad(deg)), Math.sin(rad(deg))]; // away from the centre
    const scale = 1 - t * 0.28; // leaves shrink towards the tip
    for (const [sign, size] of [[1, 1], [-1, 0.8]] as const) {
      const a = rad(38);
      const d: Point = [
        tangent[0] * Math.cos(a) + sign * radial[0] * Math.sin(a),
        tangent[1] * Math.cos(a) + sign * radial[1] * Math.sin(a),
      ];
      parts.push(leaf(base, d, 11 * scale * size, 2.6 * scale * size));
    }
  }
  const tip = at(TO);
  parts.push(leaf(tip, [-Math.sin(rad(TO)), Math.cos(rad(TO))], 8, 2)); // the crowning leaf
  return parts.join("");
})();

const STEM = (() => {
  const [x0, y0] = at(FROM);
  const [x1, y1] = at(TO);
  return `M${f(x0)} ${f(y0)}A${R} ${R} 0 0 1 ${f(x1)} ${f(y1)}`;
})();

export function Laurel({ side = "left", className }: { side?: "left" | "right"; className?: string }): JSX.Element {
  return (
    <svg className={className} viewBox={`0 0 ${W} ${H}`} aria-hidden="true" focusable="false">
      <g transform={side === "right" ? `translate(${W} 0) scale(-1 1)` : undefined}>
        <path d={STEM} fill="none" stroke="currentColor" strokeWidth="1.3" strokeLinecap="round" />
        <path d={PATH} fill="currentColor" />
      </g>
    </svg>
  );
}
