// The arcade displays' geometry (D104): each artwork's size and screen opening, and what each
// variant shows of which artwork, all in the artwork's own pixels. Everything else (the image,
// the screen's background and the HTML on it) is placed from these as percentages, so the text
// stays aligned with the opening at any size. Swapping or adjusting the artwork means changing
// only this file (and the images in assets/memorycard/arcade/).
//
// Erasable TypeScript only (Node runs the tests directly).
import { headlineSize, type HeadlineSize } from "./achievements.ts";

export interface ArcadeRect {
  x: number;
  y: number;
  width: number;
  height: number;
}

export interface ArcadeArt {
  width: number;
  height: number;
  /** The transparent screen opening (its bounding box; the corners are rounded). */
  screen: ArcadeRect;
}

/**
 * The supplied artwork. Cabinet: one transparent PNG per game in its colour, all with the same
 * geometry (marquee, screen, joystick and buttons, ending under the control panel). Tall
 * cabinet: the same cabinets with the lower base, drawn whole. Screen: one neutral screen and
 * bezel, the same for every game.
 */
export const ARCADE_ART = {
  cabinet: { width: 1082, height: 934, screen: { x: 160, y: 225, width: 762, height: 508 } },
  cabinetTall: { width: 1082, height: 1054, screen: { x: 160, y: 225, width: 762, height: 508 } },
  screen: { width: 811, height: 559, screen: { x: 25, y: 31, width: 762, height: 508 } },
} as const satisfies Record<string, ArcadeArt>;

export type ArcadeArtKind = keyof typeof ARCADE_ART;

/**
 * The display variants: which artwork each shows and how much of it.
 * - full: the whole tall cabinet, uncropped, base included (the Overview's Daily results,
 *   desktop personal bests);
 * - compact: the cabinet down to its control panel, without the base below the buttons, sized
 *   to the height of a phone's featured card (Daily winners and personal bests on phones);
 * - screen: the neutral screen on its own (desktop Daily winners).
 */
export const ARCADE_VARIANTS = {
  full: { art: "cabinetTall", crop: { x: 0, y: 0, width: 1082, height: 1054 } },
  compact: { art: "cabinet", crop: { x: 0, y: 0, width: 1082, height: 884 } },
  screen: { art: "screen", crop: { x: 0, y: 0, width: 811, height: 559 } },
} as const satisfies Record<string, { art: ArcadeArtKind; crop: ArcadeRect }>;

export type ArcadeVariant = keyof typeof ARCADE_VARIANTS;

/**
 * The longest names (joined with " & ", in characters) shown on each variant's screen; longer
 * ones are shown beside it instead, and the screen keeps the result. Daily winners place their
 * names the same way whatever their length (D108): never on the compact cabinet (phones: they go
 * under the game chip, and the screen shows only the result and its unit), always on the neutral
 * screen (from 640 px: long names and ties wrap and step down there; see memorycard.css).
 */
export const ARCADE_NAME_LIMIT: Record<ArcadeVariant, number> = { full: 24, compact: 0, screen: Infinity };

const pct = (n: number): string => `${Math.round(n * 1e6) / 1e4}%`;

/**
 * The CSS custom properties that place the artwork and the screen inside a variant's crop:
 * the crop's aspect ratio, the image's width and offset, and the screen's box, as percentages
 * of the cropped frame.
 */
export function arcadeLayout(variant: ArcadeVariant): Record<string, string> {
  const { art: kind, crop } = ARCADE_VARIANTS[variant];
  const art: ArcadeArt = ARCADE_ART[kind];
  const screen = art.screen;
  return {
    "--mc-arcade-ratio": `${crop.width} / ${crop.height}`,
    "--mc-arcade-art-w": pct(art.width / crop.width),
    "--mc-arcade-art-x": pct(-crop.x / crop.width),
    "--mc-arcade-art-y": pct(-crop.y / crop.height),
    "--mc-arcade-screen-x": pct((screen.x - crop.x) / crop.width),
    "--mc-arcade-screen-y": pct((screen.y - crop.y) / crop.height),
    "--mc-arcade-screen-w": pct(screen.width / crop.width),
    "--mc-arcade-screen-h": pct(screen.height / crop.height),
  };
}

/**
 * Whether names (joined with " & ") fit on a variant's screen, and at which size; undefined when
 * they are shown beside it instead.
 */
export function screenNames(text: string, variant: ArcadeVariant): HeadlineSize | undefined {
  return [...text].length <= ARCADE_NAME_LIMIT[variant] ? headlineSize(text) : undefined;
}

/**
 * The wide CRT screen (D117; the owner's screen-only-wide.png, unmodified): the phones' Daily
 * winners. A nine-slice (memorycard.css, .mc-crt__frame: border-image) at one fixed scale, so the
 * bezel is the same thickness on every card and at every width. Measured from the PNG:
 * - the top corners hold their reflections (to y 154) and the bottom corners theirs (from y 410)
 *   and the whole shallow bottom curve, which reaches about 490 px in from each side; so the
 *   corner slices are 500 px wide, and keep their geometry unscaled;
 * - the glass carries the artwork's own scanlines: 10 lit rows then 10 clear, a 20 px period.
 *   Between the top and bottom slices is exactly one period, repeated (never stretched) as the
 *   screen grows, so the scanlines keep their spacing; the top and bottom edges and the centre
 *   stretch only horizontally, along the lines;
 * - the opening (inside the bezel and its rim) is where the glass and the HTML go.
 */
export const WIDE_SCREEN = {
  width: 2593,
  height: 559,
  slice: { top: 270, right: 500, bottom: 269, left: 500 },
  period: 20,
  opening: { top: 40, right: 44, bottom: 32, left: 44 },
} as const;

/** The phones' scale: about 60 px tall for one line of names, with a bezel of about 4 px. */
export const WIDE_SCREEN_SCALE = 0.11;

/** The desktop Daily winners' scale (from 1,024 px): a bezel of about 6 px and scanlines exactly
 *  3 px apart, so each screen nearly fills the footprint of the card it replaced. */
export const DESKTOP_SCREEN_SCALE = 0.15;

/** The wide screen's smallest height at a scale: the top and bottom slices, no repeated band. */
export function wideScreenMinHeight(scale = WIDE_SCREEN_SCALE): number {
  return (WIDE_SCREEN.slice.top + WIDE_SCREEN.slice.bottom) * scale;
}

/**
 * How many scanline periods the wide screen adds to its smallest height to hold `needed` pixels
 * (its content and padding). Whole periods only, so the repeated band always ends where the
 * bottom slice's scanlines continue it: no seam, however tall the names wrap.
 */
export function wideScreenRows(needed: number, scale = WIDE_SCREEN_SCALE): number {
  const extra = needed - wideScreenMinHeight(scale);
  return extra <= 0 ? 0 : Math.ceil(extra / (WIDE_SCREEN.period * scale) - 1e-6);
}

/** The CSS custom properties that draw the wide screen at a scale (memorycard.css, .mc-crt). */
export function wideScreenLayout(scale = WIDE_SCREEN_SCALE): Record<string, string> {
  const { slice, opening, period } = WIDE_SCREEN;
  const px = (n: number): string => `${Math.round(n * scale * 1e4) / 1e4}px`;
  return {
    "--mc-crt-slice": `${slice.top} ${slice.right} ${slice.bottom} ${slice.left}`,
    "--mc-crt-border": `${px(slice.top)} ${px(slice.right)} ${px(slice.bottom)} ${px(slice.left)}`,
    "--mc-crt-min": px(slice.top + slice.bottom),
    "--mc-crt-period": px(period),
    "--mc-crt-open-t": px(opening.top),
    "--mc-crt-open-r": px(opening.right),
    "--mc-crt-open-b": px(opening.bottom),
    "--mc-crt-open-l": px(opening.left),
    // The dark glass behind the artwork's transparent screen: inset under the opaque bezel, with
    // rounder corners than the bezel's outline, so none of it shows outside the frame.
    "--mc-crt-glass-inset": px(15),
    "--mc-crt-glass-r": px(48),
  };
}
