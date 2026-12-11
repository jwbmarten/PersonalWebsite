# Experiment: mobile section scroll (shelved 2026-12-11)

A prototype of the phone Overview (below 640 px) as one screen per section: the masthead and Daily winners, MapTap, GeoHistory, Tradle and Historical stats. It has contextual ↑ previous / next ↓ markers, 40 px gaps between screens and optional scroll-linked section fading. It is shelved, not merged: production keeps its normal scrolling. Details are in decision D150 (`docs/decisions.md` on this branch).

## Enabling it

Development server only (`cd client && npm run dev`); production builds always have it off. Use a phone-width viewport and add the flags to the Overview URL, for example
`http://127.0.0.1:5173/memorycard?preview=1&section-scroll=1&section-fade=1`.

| Flag | Effect |
| --- | --- |
| `section-scroll=1` (or `mandatory`) | Native CSS mandatory snapping: the preferred mode |
| `section-scroll=proximity` | Proximity snapping (comparison only) |
| `section-scroll=relaxed` (or `smooth`) | JavaScript settling after `scrollend` (comparison only) |
| `section-scroll=0` | Off |
| `section-fade=1` / `0` | Scroll-linked section fading on or off |

Flags are kept for the browser tab in sessionStorage, so use `=0` to leave. Code: `client/src/components/memorycard/SectionScroll.tsx`, `useSectionScroll.ts`, `relaxedSnap.ts`, `sectionScroll.css`, and `client/src/lib/memorycard/sectionScroll.ts`. `OverviewView.tsx` renders the screens only while the flag is on.

## Remaining issue: snapping near the bottom of tall sections

In mandatory mode, positioning content near the end of a screen taller than the view (for example centring the Tradle guesses chart) could snap back or forward. The last iteration adds trailing space (`--mc-snap-trail: 30svh`) to tall screens (`data-tall`) before their "next" marker. This lets the final chart sit mid-view inside the screen's snap area, but it was not yet confirmed on a real phone. Hovering just below the top of a tall screen, with the previous screen showing above it, can still snap.

## Also on this branch

Phone chart interactions (`panels/Charts.tsx`): below 640 px, Recharts tooltips, cursors, active points and the keyboard layer are off, so scrolling across a chart no longer opens tooltips or focus outlines. This applies to the normal interface too, not only the experiment. It was made during this experiment and never adopted; cherry-pick it separately if wanted.
