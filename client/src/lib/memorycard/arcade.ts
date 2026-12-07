// The arcade cabinet's geometry (D104): the artwork's size, its screen opening and the crops the
// full and compact cabinets show, all in the artwork's own pixels. Everything else (the image,
// the screen's background and the HTML on it) is placed from these as percentages, so the text
// stays aligned with the opening at any size. Swapping or adjusting the artwork means changing
// only this file (and the images in assets/memorycard/arcade/).
import { headlineSize, type HeadlineSize } from "./achievements.ts";

export type ArcadeVariant = "full" | "compact";

export interface ArcadeRect {
  x: number;
  y: number;
  width: number;
  height: number;
}

/** The supplied artwork: one transparent PNG per game, all with the same geometry. */
export const ARCADE_ART = {
  width: 1082,
  height: 934,
  /** The transparent screen opening (its bounding box; the corners are rounded). */
  screen: { x: 160, y: 225, width: 762, height: 508 },
} as const;

/**
 * What each variant shows of the artwork. Full: the whole cabinet, marquee, joystick and
 * buttons. Compact: the screen in its coloured frame, from the trim under the marquee to the top
 * edge of the control panel, without the marquee, the joystick and buttons, or the side flares.
 */
export const ARCADE_CROPS: Record<ArcadeVariant, ArcadeRect> = {
  full: { x: 0, y: 0, width: 1082, height: 934 },
  compact: { x: 40, y: 159, width: 1002, height: 634 },
};

/**
 * Parts of a crop covered with the artwork's mirror image, where the cabinet is symmetrical:
 * the compact crop's bottom edge runs through the joystick's ball, which overlaps the bezel
 * under the screen, so the bezel and panel trim from the right-hand side cover it. The files
 * are never changed.
 */
export const ARCADE_MIRROR_PATCH: Partial<Record<ArcadeVariant, ArcadeRect>> = {
  compact: { x: 190, y: 726, width: 170, height: 68 },
};

/**
 * The longest names (joined with " & ", in characters) shown on each variant's screen; longer
 * ones (long names, three or more joint winners) are shown beside the cabinet instead, and the
 * screen keeps the result.
 */
export const ARCADE_NAME_LIMIT: Record<ArcadeVariant, number> = { full: 24, compact: 16 };

const pct = (n: number): string => `${Math.round(n * 1e6) / 1e4}%`;

/**
 * The CSS custom properties that place the artwork and the screen inside a variant's crop:
 * the crop's aspect ratio, the image's width and offset, and the screen's box, as percentages
 * of the cropped frame; and, where there is one, the mirror patch's clip on the image.
 */
export function arcadeLayout(variant: ArcadeVariant): Record<string, string> {
  const crop = ARCADE_CROPS[variant];
  const art = ARCADE_ART;
  const screen = art.screen;
  const patch = ARCADE_MIRROR_PATCH[variant];
  return {
    "--mc-arcade-ratio": `${crop.width} / ${crop.height}`,
    "--mc-arcade-art-w": pct(ARCADE_ART.width / crop.width),
    "--mc-arcade-art-x": pct(-crop.x / crop.width),
    "--mc-arcade-art-y": pct(-crop.y / crop.height),
    "--mc-arcade-screen-x": pct((screen.x - crop.x) / crop.width),
    "--mc-arcade-screen-y": pct((screen.y - crop.y) / crop.height),
    "--mc-arcade-screen-w": pct(screen.width / crop.width),
    "--mc-arcade-screen-h": pct(screen.height / crop.height),
    ...(patch && {
      // clip-path applies before the mirroring transform, so the inset names the other side.
      "--mc-arcade-patch": `inset(${pct(patch.y / art.height)} ${pct(patch.x / art.width)} ${pct(
        (art.height - patch.y - patch.height) / art.height,
      )} ${pct((art.width - patch.x - patch.width) / art.width)})`,
    }),
  };
}

/**
 * Whether names (joined with " & ") fit on a variant's screen, and at which size; undefined when
 * they are shown beside the cabinet instead.
 */
export function screenNames(text: string, variant: ArcadeVariant): HeadlineSize | undefined {
  return [...text].length <= ARCADE_NAME_LIMIT[variant] ? headlineSize(text) : undefined;
}
