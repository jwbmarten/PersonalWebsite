// The development preview's modes. The preview exists only in `npm run dev` (import.meta.env.DEV)
// and only after an explicit ?preview=… in the URL; see client.ts. Production builds contain
// none of it (scripts/check-memorycard-build.mjs).
//
// Erasable TypeScript only (Node runs the tests directly).

export type PreviewMode =
  | "off"
  | "on"
  | "empty"
  | "error"
  | "slow"
  | "partial"
  | "no-results-today"
  | "medals-full"
  | "medals-error"
  | "medals-loading";

export const PREVIEW_STORAGE_KEY = "memorycard.preview";

/** The mode a ?preview= value asks for, or null to keep the current one. */
export function parsePreviewParam(value: string | null): PreviewMode | null {
  switch (value) {
    case null:
      return null;
    case "1":
    case "on":
    case "true":
      return "on";
    case "0":
    case "off":
    case "false":
      return "off";
    case "empty":
    case "error":
    case "slow":
    case "partial":
    case "no-results-today":
    case "medals-full":
    case "medals-error":
    case "medals-loading":
      return value;
    default:
      return null;
  }
}

export const PREVIEW_DESCRIPTIONS: Record<PreviewMode, string> = {
  off: "Live data",
  on: "Synthetic league",
  empty: "Empty dataset",
  error: "Every request fails",
  slow: "Slow responses",
  partial: "Tradle unavailable",
  "no-results-today": "No results yet today (D143)",
  // The Medal Chest's states (D121); the synthetic league itself has players with no medals
  // (Pixel), only multikills (Comet, Maple) and a partial collection (Falcon).
  "medals-full": "Every medal earned (synthetic counts)",
  "medals-error": "Medals unavailable",
  "medals-loading": "Medals still loading",
};
