// /memorycard: the games dashboard (Milestone 3). Loaded lazily from App.tsx, with its own scoped
// styles and fonts, so other pages are unchanged. Views: Overview (/memorycard?date=…, the recap
// links' target), Leaderboards, Players and Analysis.
import { useCallback, useEffect, useMemo, useState, type JSX } from "react";
import { NavLink, Route, Routes } from "react-router-dom";
import NavBar from "../layout/NavBar";
import "../memorycard/memorycard.css";
import { fetchGames, loadContext, previewMode, type DashboardContext } from "../../lib/memorycard/client";
import { PREVIEW_DESCRIPTIONS, type PreviewMode } from "../../lib/memorycard/preview/mode";
import type { Catalog } from "../../lib/memorycard/types";
import { DashboardCtx } from "../memorycard/context";
import { useLiveRefresh } from "../memorycard/useLiveRefresh";
import { useReportingToday } from "../memorycard/useReportingToday";
import { ErrorState, Loading } from "../memorycard/ui/StatusState";
import { ChartIcon, DashboardIcon, MoonIcon, StarIcon, SunIcon, UserIcon } from "../memorycard/ui/icons";
import { OverviewView } from "../memorycard/views/OverviewView";
import { LeaderboardsView } from "../memorycard/views/LeaderboardsView";
import { PlayersView } from "../memorycard/views/PlayersView";
import { AnalysisView } from "../memorycard/views/AnalysisView";
import { LogoBlock } from "../memorycard/ViewHeader";
import { BootSplash } from "../memorycard/BootSplash";
import { Panel } from "../memorycard/ui/Panel";

type Theme = "paper" | "night";
// A site-neutral key: if the paper/night themes become site-wide, the choice carries over.
const THEME_KEY = "theme";

/** First-time visitors get Night, whatever the device prefers (D88); a toggle choice is kept. */
const DEFAULT_THEME: Theme = "night";
/** Set on <html> while the dashboard is shown (and before it loads, by index.html), so the page
 * behind it is the theme's colour from the first frame. Cleared on leaving Memorycard. */
const BOOT_ATTRIBUTE = "mcTheme";

/** The visitor's own choice, made with the toggle on an earlier visit, if any. */
function savedTheme(): Theme | null {
  try {
    const value = localStorage.getItem(THEME_KEY);
    return value === "night" || value === "paper" ? value : null;
  } catch {
    return null;
  }
}

const TABS = [
  { to: "/memorycard", label: "Overview", end: true, Icon: DashboardIcon },
  { to: "/memorycard/leaderboards", label: "Leaderboards", end: false, Icon: StarIcon },
  { to: "/memorycard/players", label: "Players", end: false, Icon: UserIcon },
  { to: "/memorycard/analysis", label: "Analysis", end: false, Icon: ChartIcon },
];

export default function Memorycard(): JSX.Element {
  const [mode] = useState<PreviewMode>(() => previewMode());
  // Read before the first render, so the first frame already has the right theme (no flash).
  const [saved, setSaved] = useState<Theme | null>(savedTheme);
  const theme = saved ?? DEFAULT_THEME;
  const [context, setContext] = useState<DashboardContext | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    document.title = "Memorycard · Jake Marten";
  }, []);

  useEffect(() => {
    const root = document.documentElement;
    root.dataset[BOOT_ATTRIBUTE] = theme;
    return () => {
      delete root.dataset[BOOT_ATTRIBUTE];
    };
  }, [theme]);

  useEffect(() => {
    const controller = new AbortController();
    loadContext(mode, controller.signal).then(
      (value) => {
        setContext(value);
        setError(null);
      },
      (reason: unknown) => {
        if (!controller.signal.aborted) setError(reason);
      },
    );
    return () => controller.abort();
  }, [mode, attempt]);

  // "Today" moves on at midnight New York time; every view reads it from the context.
  const today = useReportingToday(context);
  const dashboard = useMemo(() => (context && today ? { ...context, today } : context), [context, today]);

  // The catalog's latest puzzle dates move on while the page stays open (a MapTap or Tradle
  // puzzle already dated tomorrow, a game's first result), and they set how far the date stepper
  // may go. So it is refetched in the background like the live views: about once a minute while
  // the tab is visible, on returning to it, and when the day changes. A failed or unchanged
  // refresh keeps the current catalog. The preview's catalog is fixed.
  const live = context?.mode === "off";
  const loadedToday = context?.today;
  const catalogTick = useLiveRefresh(live);
  useEffect(() => {
    if (!live || (catalogTick === 0 && today === loadedToday)) return;
    const controller = new AbortController();
    fetchGames<Catalog>("/games", "off", controller.signal).then(
      (catalog) =>
        setContext((current) =>
          current && JSON.stringify(current.catalog) !== JSON.stringify(catalog) ? { ...current, catalog } : current,
        ),
      () => {
        // Keep the catalog already shown; the next refresh tries again.
      },
    );
    return () => controller.abort();
  }, [live, catalogTick, today, loadedToday]);

  // A toggle is a manual choice: saved, and kept over the device setting on later visits.
  const toggleTheme = useCallback(() => {
    const next = theme === "paper" ? "night" : "paper";
    try {
      localStorage.setItem(THEME_KEY, next);
    } catch {
      // Private mode or storage disabled: the choice lasts for this visit only.
    }
    setSaved(next);
  }, [theme]);

  return (
    <div className="mc-root" data-theme={theme}>
      {/* First, so it covers the page from the dashboard's first frame (D90). */}
      <BootSplash />
      {/* The site navigation sticks to the top on a solid band of the page colour, so it never
          floats over the dashboard's content. */}
      <div className="mc-sitebar sticky top-0 z-50 flex justify-center px-3 py-2">
        <NavBar />
      </div>
      <div className="mx-auto w-full max-w-[var(--mc-shell-max)] px-3 pt-5 pb-16 sm:px-5 lg:px-8 lg:pt-7 2xl:px-12">
        {/* The synthetic league (?preview=1) shows the dashboard exactly as in production, so it has
            no banner (leave it with ?preview=0); the forced test states keep theirs. Either way the
            preview exists only on the development server. */}
        {import.meta.env.DEV && mode !== "off" && mode !== "on" && <PreviewBanner mode={mode} />}
        {/* The view navigation leads, under the site's own (D91); then the logo, with the page
            settings flanking it on wide screens. */}
        <header className="mb-[var(--mc-masthead-mb)] flex flex-col items-center gap-[var(--mc-masthead-gap)]">
          <nav aria-label="Memorycard views" className="mc-nav">
            <div className="mc-nav__frame mc-bevel">
              <ul className="mc-nav__list mc-bevel">
                {TABS.map(({ to, label, end, Icon }) => (
                  <li key={to}>
                    <NavLink to={to} end={end} className="mc-nav__link mc-slant mc-display">
                      <Icon className="mc-nav__icon" />
                      <span>{label}</span>
                    </NavLink>
                  </li>
                ))}
              </ul>
            </div>
          </nav>
          <div className="relative flex w-full flex-col items-center gap-[var(--mc-gap-sm)]">
            {/* Page settings, apart from the navigation: on wide screens they flank the logo. */}
            <div className="flex w-full flex-wrap items-center justify-between gap-3 md:absolute md:inset-x-0 md:top-0">
              <p className="mc-label m-0 text-ink-muted md:max-w-[14rem] lg:max-w-none">Public players only · Days in New York time</p>
              <button
                type="button"
                className="mc-button mc-slant"
                onClick={toggleTheme}
                aria-pressed={theme === "night"}
                aria-label={theme === "night" ? "Switch to the paper theme" : "Switch to the night theme"}
              >
                {theme === "night" ? <SunIcon className="h-4 w-4" /> : <MoonIcon className="h-4 w-4" />}
                {theme === "night" ? "Paper" : "Night"}
              </button>
            </div>
            <LogoBlock />
          </div>
        </header>

        {dashboard ? (
          <DashboardCtx.Provider value={dashboard}>
            <Routes>
              <Route index element={<OverviewView />} />
              <Route path="leaderboards" element={<LeaderboardsView />} />
              <Route path="players" element={<PlayersView />} />
              <Route path="players/:slug" element={<PlayersView />} />
              <Route path="analysis" element={<AnalysisView />} />
              <Route path="*" element={<NotFound />} />
            </Routes>
          </DashboardCtx.Provider>
        ) : (
          <Panel title={error ? "Scoreboard unavailable" : "Loading the scoreboard"} tone="light">
            {error ? <ErrorState error={error} onRetry={() => setAttempt((n) => n + 1)} /> : <Loading rows={6} />}
          </Panel>
        )}
      </div>
    </div>
  );
}

function PreviewBanner({ mode }: { mode: PreviewMode }): JSX.Element {
  return (
    <div className="mc-preview-banner mb-4" role="note">
      <div className="flex flex-wrap items-center gap-x-4 gap-y-1 px-4 py-2">
        <strong className="mc-display text-lg">Preview · Synthetic data</strong>
        <span className="text-sm text-[#f5e9ce]">
          {PREVIEW_DESCRIPTIONS[mode]}.
          {mode === "empty" || mode === "error" ? "" : " Invented players and results, recorded from the real API."}{" "}
          Development server only.
        </span>
        <a className="mc-button mc-slant ml-auto" href="?preview=0">
          Exit preview
        </a>
      </div>
    </div>
  );
}

function NotFound(): JSX.Element {
  return (
    <div>
      <Panel title="Not found" tone="light">
        <p className="m-0">
          This page isn't part of the scoreboard.{" "}
          <NavLink className="mc-link" to="/memorycard">
            Go to today's overview
          </NavLink>
          .
        </p>
      </Panel>
    </div>
  );
}
