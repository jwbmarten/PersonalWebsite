// EXPERIMENT (development server only): the phones' Overview as one screen per section, with CSS
// scroll snapping. ?section-scroll=1 (or =mandatory) turns it on with mandatory snapping,
// =proximity with proximity snapping, =relaxed (or =smooth) with JavaScript-assisted settling
// (components/memorycard/relaxedSnap.ts) instead of CSS snapping, =0 turns it off. Kept for the tab in sessionStorage, like
// ?preview=, so it survives the date stepper and the view tabs. Production builds always get "off".

export type SectionScrollMode = "off" | "mandatory" | "proximity" | "relaxed";

const STORAGE_KEY = "mc-section-scroll";

function parse(value: string | null): SectionScrollMode | undefined {
  switch (value) {
    case "1":
    case "mandatory":
      return "mandatory";
    case "proximity":
      return "proximity";
    case "relaxed":
    case "smooth":
      return "relaxed";
    case "0":
    case "off":
      return "off";
    default:
      return undefined;
  }
}

export function sectionScrollMode(): SectionScrollMode {
  if (!import.meta.env.DEV) return "off";
  try {
    const requested = parse(new URLSearchParams(window.location.search).get("section-scroll"));
    if (requested === "off") sessionStorage.removeItem(STORAGE_KEY);
    else if (requested) sessionStorage.setItem(STORAGE_KEY, requested);
    return parse(sessionStorage.getItem(STORAGE_KEY)) ?? "off";
  } catch {
    return "off";
  }
}

const FADE_KEY = "mc-section-fade";

/** The section fade, toggled on its own: ?section-fade=1 on, =0 off; kept for the tab. Applies
 *  only while a section-scroll mode is on. */
export function sectionFadeEnabled(): boolean {
  if (!import.meta.env.DEV) return false;
  try {
    const requested = new URLSearchParams(window.location.search).get("section-fade");
    if (requested === "0" || requested === "off") sessionStorage.removeItem(FADE_KEY);
    else if (requested === "1" || requested === "on") sessionStorage.setItem(FADE_KEY, "1");
    return sessionStorage.getItem(FADE_KEY) === "1";
  } catch {
    return false;
  }
}
