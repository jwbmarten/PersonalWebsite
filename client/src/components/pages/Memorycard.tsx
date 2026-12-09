// /memorycard: the games dashboard (Milestone 3). Loaded lazily from App.tsx, with its own scoped
// styles and fonts, so other pages are unchanged. Views: Overview (/memorycard?date=…, the recap
// links' target), Leaderboards, Players and Analysis.
import { useEffect, useMemo, useState, type JSX } from "react";
import { NavLink, Route, Routes } from "react-router-dom";
import "../memorycard/memorycard.css";
import { fetchGames, loadContext, previewMode, type DashboardContext } from "../../lib/memorycard/client";
import { PREVIEW_DESCRIPTIONS, type PreviewMode } from "../../lib/memorycard/preview/mode";
import type { Catalog } from "../../lib/memorycard/types";
import { DashboardCtx } from "../memorycard/context";
import { useLiveRefresh } from "../memorycard/useLiveRefresh";
import { useReportingToday } from "../memorycard/useReportingToday";
import { ErrorState, Loading } from "../memorycard/ui/StatusState";
import { ChartIcon, DashboardIcon, StarIcon, UserIcon } from "../memorycard/ui/icons";
import { OverviewView } from "../memorycard/views/OverviewView";
import { LeaderboardsView } from "../memorycard/views/LeaderboardsView";
import { PlayersView } from "../memorycard/views/PlayersView";
import { AnalysisView } from "../memorycard/views/AnalysisView";
import { LogoBlock } from "../memorycard/ViewHeader";
import { BootSplash } from "../memorycard/BootSplash";
import { Panel } from "../memorycard/ui/Panel";

/** Set on <html> while the dashboard is shown (and before it loads, by index.html), so the page
 * behind it is the dashboard's colour from the first frame. Cleared on leaving Memorycard. */
const BOOT_ATTRIBUTE = "mc";
/** The retired Paper/Night choice (D112), left in storage by earlier visits; nothing reads it. */
const RETIRED_THEME_KEY = "theme";

const TABS = [
  { to: "/memorycard", label: "Overview", end: true, Icon: DashboardIcon },
  { to: "/memorycard/leaderboards", label: "Leaderboards", end: false, Icon: StarIcon },
  { to: "/memorycard/players", label: "Players", end: false, Icon: UserIcon },
  { to: "/memorycard/analysis", label: "Analysis", end: false, Icon: ChartIcon },
];

export default function Memorycard(): JSX.Element {
  const [mode] = useState<PreviewMode>(() => previewMode());
  const [context, setContext] = useState<DashboardContext | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    document.title = "Memorycard · Jake Marten";
  }, []);

  useEffect(() => {
    const root = document.documentElement;
    root.dataset[BOOT_ATTRIBUTE] = "";
    try {
      localStorage.removeItem(RETIRED_THEME_KEY);
    } catch {
      // Storage disabled: there is nothing to clear.
    }
    return () => {
      delete root.dataset[BOOT_ATTRIBUTE];
    };
  }, []);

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

  return (
    <div className="mc-root">
      {/* First, so it covers the page from the dashboard's first frame (D90). */}
      <BootSplash />
      {/* Memorycard is a standalone app within the site (D127): no site navigation, only a quiet
          way back to the site, which scrolls away with the page. */}
      <div className="mx-auto w-full max-w-[var(--mc-shell-max)] px-3 pt-2 sm:px-5 lg:px-8 2xl:px-12">
        <a className="mc-backlink" href="/">
          <span aria-hidden="true">←</span> jakemarten.dev
        </a>
      </div>
      {/* The view navigation sticks to the top on a solid band of the page colour, so it never
          floats over the dashboard's content (D127; above the logo again, as in D91). Below 640 px
          it is a quieter single row of tabs, icon over label (D128). */}
      <div className="mc-sitebar sticky top-0 z-50 px-3 sm:px-5 sm:py-1.5 md:py-2 lg:px-8 2xl:px-12">
        <nav aria-label="Memorycard views" className="mc-nav mx-auto">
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
      </div>
      <div className="mx-auto w-full max-w-[var(--mc-shell-max)] px-3 pt-4 pb-8 sm:px-5 sm:pt-5 lg:px-8 lg:pt-7 2xl:px-12">
        {/* The synthetic league (?preview=1) shows the dashboard exactly as in production, so it has
            no banner (leave it with ?preview=0); the forced test states keep theirs. Either way the
            preview exists only on the development server. */}
        {import.meta.env.DEV && mode !== "off" && mode !== "on" && <PreviewBanner mode={mode} />}
        {/* The masthead: the logo, its tagline and the games (the navigation is above it, D127). */}
        <header className="mb-[var(--mc-masthead-mb)] flex flex-col items-center">
          <LogoBlock />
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
          <Panel title={error ? "Scoreboard unavailable" : "Loading the scoreboard"}>
            {error ? <ErrorState error={error} onRetry={() => setAttempt((n) => n + 1)} /> : <Loading rows={6} />}
          </Panel>
        )}
        <footer className="mc-footer">
          <a className="mc-backlink" href="/">
            <span aria-hidden="true">←</span> jakemarten.dev
          </a>
        </footer>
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
        <a className="mc-button ml-auto" href="?preview=0">
          Exit preview
        </a>
      </div>
    </div>
  );
}

function NotFound(): JSX.Element {
  return (
    <div>
      <Panel title="Not found">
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
