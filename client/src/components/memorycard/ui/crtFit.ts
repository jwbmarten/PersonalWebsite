// The wide CRT screen's height (ui/CrtScreen.tsx): its smallest plus whole scanline periods.
import { WIDE_SCREEN_SCALE, wideScreenRows } from "../../../lib/memorycard/arcade";

/** The rows a screen (an `.mc-crt`) needs for its content now. */
function neededRows(box: HTMLElement): number | undefined {
  const inner = box.querySelector<HTMLElement>(":scope > .mc-crt__content");
  if (!inner) return undefined;
  const style = getComputedStyle(box);
  const needed = inner.getBoundingClientRect().height + parseFloat(style.paddingTop) + parseFloat(style.paddingBottom);
  const scale = Number(box.dataset.crtScale) || WIDE_SCREEN_SCALE; // CrtScreen's data-crt-scale
  return wideScreenRows(needed, scale);
}

/** Sizes a screen (an `.mc-crt`) to its content now, in whole scanline periods: CrtScreen does
 *  this whenever the content resizes, and the winners' layout choice (useWinnersLayout) when it
 *  measures a layout synchronously. A screen marked data-crt-equal (the Daily winners' row of
 *  three, D146) is sized with the others so marked in its list, all to the tallest's rows; the
 *  content's height never depends on the screen's, so this settles at once. */
export function fitCrtScreen(box: HTMLElement): void {
  const list = box.dataset.crtEqual !== undefined ? box.closest("ul") : null;
  const boxes = list ? [...list.querySelectorAll<HTMLElement>(".mc-crt[data-crt-equal]")] : [box];
  const rows = boxes.map(neededRows).filter((n): n is number => n !== undefined);
  if (rows.length === 0) return;
  const max = String(Math.max(...rows));
  for (const b of boxes) b.style.setProperty("--mc-crt-rows", max);
}
