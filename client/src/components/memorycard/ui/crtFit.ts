// The wide CRT screen's height (ui/CrtScreen.tsx): its smallest plus whole scanline periods.
import { WIDE_SCREEN_SCALE, wideScreenRows } from "../../../lib/memorycard/arcade";

/** Sizes a screen (an `.mc-crt`) to its content now, in whole scanline periods: CrtScreen does
 *  this whenever the content resizes, and the winners' layout choice (useWinnersLayout) when it
 *  measures a layout synchronously. */
export function fitCrtScreen(box: HTMLElement): void {
  const inner = box.querySelector<HTMLElement>(":scope > .mc-crt__content");
  if (!inner) return;
  const style = getComputedStyle(box);
  const needed = inner.getBoundingClientRect().height + parseFloat(style.paddingTop) + parseFloat(style.paddingBottom);
  const scale = Number(box.dataset.crtScale) || WIDE_SCREEN_SCALE; // CrtScreen's data-crt-scale
  box.style.setProperty("--mc-crt-rows", String(wideScreenRows(needed, scale)));
}
