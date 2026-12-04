// /memorycard: the games dashboard (Milestone 3). Loaded lazily from App.tsx, with its own scoped
// styles and fonts, so other pages are unchanged. Views: Overview (/memorycard?date=…, the recap
// links' target), Leaderboards, Players and Analysis.
import { useCallback, useEffect, useState, type JSX } from "react";
import { NavLink, Route, Routes } from "react-router-dom";
import NavBar from "../layout/NavBar";
import "../memorycard/memorycard.css";
import { loadContext, previewMode, type DashboardContext } from "../../lib/memorycard/client";
import { PREVIEW_DESCRIPTIONS, type PreviewMode } from "../../lib/memorycard/preview/mode";
import { DashboardCtx } from "../memorycard/context";
import { ErrorState, Loading } from "../memorycard/ui/StatusState";
import { MoonIcon, SunIcon } from "../memorycard/ui/icons";
import { OverviewView } from "../memorycard/views/OverviewView";
import { LeaderboardsView } from "../memorycard/views/LeaderboardsView";
import { PlayersView } from "../memorycard/views/PlayersView";
import { AnalysisView } from "../memorycard/views/AnalysisView";
import { LogoBlock } from "../memorycard/ViewHeader";
import { Panel } from "../memorycard/ui/Panel";

type Theme = "paper" | "night";
// A site-neutral key: if the paper/night themes become site-wide, the choice carries over.
const THEME_KEY = "theme";

function storedTheme(): Theme {
  try {
    return localStorage.getItem(THEME_KEY) === "night" ? "night" : "paper";
  } catch {
    return "paper";
  }
}

const TABS = [
  { to: "/memorycard", label: "Overview", end: true },
  { to: "/memorycard/leaderboards", label: "Leaderboards", end: false },
  { to: "/memorycard/players", label: "Players", end: false },
  { to: "/memorycard/analysis", label: "Analysis", end: false },
];

export default function Memorycard(): JSX.Element {
  const [mode] = useState<PreviewMode>(() => previewMode());
  const [theme, setTheme] = useState<Theme>(storedTheme);
  const [context, setContext] = useState<DashboardContext | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    document.title = "Memorycard · Jake Marten";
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

  const toggleTheme = useCallback(() => {
    setTheme((current) => {
      const next = current === "paper" ? "night" : "paper";
      try {
        localStorage.setItem(THEME_KEY, next);
      } catch {
        // Private mode or storage disabled: the choice lasts for this visit only.
      }
      return next;
    });
  }, []);

  return (
    <div className="mc-root" data-theme={theme}>
      <div className="fixed top-4 left-0 right-0 z-50 flex justify-center">
        <NavBar />
      </div>
      <div className="mx-auto w-full max-w-[1500px] px-3 pt-24 pb-16 sm:px-5 lg:pt-32">
        {mode !== "off" && <PreviewBanner mode={mode} />}
        <div className="mb-5 flex flex-wrap items-center gap-x-4 gap-y-2">
          <nav aria-label="Memorycard views" className="min-w-0 basis-full md:basis-auto md:flex-1">
            <div className="mc-tabs">
              {TABS.map((tab) => (
                <NavLink key={tab.to} to={tab.to} end={tab.end} className="mc-tab mc-slant mc-display">
                  {tab.label}
                </NavLink>
              ))}
            </div>
          </nav>
          <p className="mc-label m-0 text-ink-muted">Public players only · Days in New York time</p>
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

        {context ? (
          <DashboardCtx.Provider value={context}>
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
          <div className="grid gap-6 xl:grid-cols-[minmax(260px,360px)_1fr]">
            <LogoBlock />
            <Panel title={error ? "Scoreboard unavailable" : "Loading the scoreboard"} tone="light">
              {error ? <ErrorState error={error} onRetry={() => setAttempt((n) => n + 1)} /> : <Loading rows={6} />}
            </Panel>
          </div>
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
    <div className="grid gap-6 xl:grid-cols-[minmax(260px,360px)_1fr]">
      <LogoBlock />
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
