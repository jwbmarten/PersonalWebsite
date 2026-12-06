// Overview (/memorycard?date=YYYY-MM-DD): one puzzle day. Recap links land here. Two sections
// (D92): Daily results, one results card per game (winner showcase, standings, group figures)
// over that game's breakdown (MapTap and GeoHistory round heatmaps, Tradle guesses), with a compact
// winners strip first where the cards aren't side by side; then Historical stats (leaderboard,
// streaks, recent performance). The GeoHistory round heatmap comes
// from the same daily boards; the Tradle breakdown is a single-day range of the /rounds endpoint
// the Analysis view uses for its periods. Each panel states its period in its footer (the date,
// the 10 or 30 days ending on it, the snapshot's preset ending today, or "as of today"), so
// daily, period and all-time figures are never confused.
//
// Without ?date= the page follows today (New York): it shows today even before anyone has played,
// and moves to the new day at midnight. A ?date= (a recap link or a stepped-to day) is kept as
// chosen, even when it is today. While the day shown is today (or a later-dated puzzle day), the
// page refetches about once a minute in the background while its tab is visible.
import { useState, type JSX, type ReactNode } from "react";
import { useSearchParams } from "react-router-dom";
import { formatDecimal, formatLongDate, formatPercent, formatRange, formatShortDate, plural } from "../../../lib/memorycard/format";
import { GAME_SLUGS, GAMES, GEO_TIERS } from "../../../lib/memorycard/games";
import { paths } from "../../../lib/memorycard/paths";
import {
  ALL_TIME,
  maxSelectableDate,
  overviewDate,
  PERFORMANCE_WINDOWS,
  presetRange,
  windowEnding,
  type PerformanceWindow,
  type RangeKind,
} from "../../../lib/memorycard/ranges";
import { boardsByGame, geoHistoryDayHeatmap, mapTapDayHeatmap, type HeatmapRow } from "../../../lib/memorycard/transform";
import type { Breakdown, Daily, GameSlug, Leaderboard, PuzzleList } from "../../../lib/memorycard/types";
import { parseDate, withParams } from "../../../lib/memorycard/urlState";
import { routes } from "../../../lib/memorycard/routes";
import { useDashboard } from "../context";
import { DateStepper, GameResults, SectionHead, WinnersStrip } from "../panels/DailyPanels";
import { CombinedPerformanceChart, PerformanceChart, TradleDistribution } from "../panels/Charts";
import { LeaderboardSnapshot, StreakList } from "../panels/LeaderboardPanels";
import { GeoSymbol } from "../ui/GeoSymbol";
import { Heatmap } from "../ui/Heatmap";
import { ChartIcon, FlameIcon, GameIcon, GridIcon, PinIcon, StarIcon, TrophyIcon } from "../ui/icons";
import { Panel } from "../ui/Panel";
import { SegmentedControl } from "../ui/SegmentedControl";
import { Empty, ErrorState, Loading, Query } from "../ui/StatusState";
import { useGamesQuery, type QueryState } from "../useGamesQuery";
import { useLiveRefresh } from "../useLiveRefresh";
import { useMediaQuery } from "../useMediaQuery";

/** The panels' game selectors: the chosen game shows its icon and name, the others their icon
 * only (named by aria-label and a tooltip). The chosen button has a fixed minimum width, so the
 * control keeps its size whichever game is chosen. */
function gameOptions(selected: GameSlug) {
  return GAME_SLUGS.map((g) => ({
    value: g,
    title: GAMES[g].name,
    label: (
      <span className="mc-seg__game">
        <GameIcon game={g} className="h-3.5 w-3.5" />
        {g === selected && <span>{GAMES[g].name}</span>}
      </span>
    ),
  }));
}
type PerformanceChoice = GameSlug | "all";
// "All games" shortens to "All" on narrow screens, so the four options fit at 320px.
const PERFORMANCE_OPTIONS: Array<{ value: PerformanceChoice; label: ReactNode; title?: string }> = [
  { value: "all", label: <>All<span className="hidden sm:inline"> games</span></>, title: "All games" },
  ...GAME_SLUGS.map((g) => ({ value: g, label: GAMES[g].name })),
];
const WINDOW_OPTIONS = PERFORMANCE_WINDOWS.map((days) => ({ value: String(days) as `${PerformanceWindow}`, label: `${days}D`, title: `${days} days` }));
const PERIODS: Array<{ value: Exclude<RangeKind, "custom">; label: string }> = [
  { value: "7d", label: "7D" },
  { value: "30d", label: "30D" },
  { value: "all", label: "All" },
];

/** The snapshot's period: presets end today, whatever date the Overview shows. */
function presetLabel(period: Exclude<RangeKind, "custom">, today: string): string {
  if (period === "all") return "All time";
  const range = presetRange(period, today)!;
  return `Past ${period === "7d" ? 7 : 30} days · ${formatRange(range.from, range.to)}`;
}

export function OverviewView(): JSX.Element {
  const { catalog, today } = useDashboard();
  const [params, setParams] = useSearchParams();
  const max = maxSelectableDate(catalog, today);
  const { date, following } = overviewDate(parseDate(params), today, max);
  const isToday = date === today;
  // Today's results (and a later-dated puzzle day's) are still arriving: refresh them quietly.
  const refresh = useLiveRefresh(date >= today);
  const live = { refresh };
  // The performance period: 10 days on phones and 30 on wider screens until the reader picks one,
  // which then holds through resizes.
  const wide = useMediaQuery("(min-width: 768px)");
  // From 1,280 px the three games' results sit side by side, so the compact winners strip isn't
  // needed and the date controls move to the Daily results heading (D92).
  const threeUp = useMediaQuery("(min-width: 1280px)");
  const [chosenWindow, setChosenWindow] = useState<PerformanceWindow | null>(null);
  const windowDays: PerformanceWindow = chosenWindow ?? (wide ? 30 : 10);
  const span = windowEnding(date, windowDays);
  // "Past N days" only when the window really ends today; otherwise it names its last day.
  const windowPeriod = `${date === today ? `Past ${windowDays} days` : `${windowDays} days to ${formatShortDate(date)}`} · ${formatRange(span.from, span.to)}`;
  const dayPeriod = formatLongDate(date);

  const [snapshotGame, setSnapshotGame] = useState<GameSlug>("maptap");
  const [period, setPeriod] = useState<Exclude<RangeKind, "custom">>("30d");
  const [streakGame, setStreakGame] = useState<GameSlug>("maptap");
  const [performanceGame, setPerformanceGame] = useState<PerformanceChoice>("all");

  const daily = useGamesQuery<Daily>(paths.daily(date), live);
  const snapshot = useGamesQuery<Leaderboard>(paths.leaderboard(snapshotGame, presetRange(period, today)!), live);
  const streaks = useGamesQuery<Leaderboard>(paths.leaderboard(streakGame, ALL_TIME), live);
  const puzzles: Record<GameSlug, QueryState<PuzzleList>> = {
    maptap: useGamesQuery<PuzzleList>(paths.puzzles("maptap", span), live),
    geohistory: useGamesQuery<PuzzleList>(paths.puzzles("geohistory", span), live),
    tradle: useGamesQuery<PuzzleList>(paths.puzzles("tradle", span), live),
  };
  // The day's Tradle breakdown: a single-day range (from == to) of the period endpoint.
  const tradle = useGamesQuery<Breakdown>(paths.rounds("tradle", { from: date, to: date }), live);

  // Stepping or picking a date always pins it (?date=), even today; "Back to today" unpins.
  const selectDate = (next: string) => setParams(withParams(params, { date: next }));
  const followToday = () => setParams(withParams(params, { date: null }));
  const waiting = (game?: string) =>
    isToday ? `No ${game ? `${game} ` : ""}results yet today. They appear here as players post them.` : `No public ${game ? `${game} ` : ""}results for this date.`;
  const day = daily.status === "success" ? daily.data : undefined;
  const mapTapBoard = day ? boardsByGame(day).maptap : undefined;
  const geoBoard = day ? boardsByGame(day).geohistory : undefined;
  const geoRows = geoHistoryDayHeatmap(geoBoard);

  const dateControls = (
    <>
      <DateStepper date={date} max={max} onChange={selectDate} />
      <TodayStatus following={following} isToday={isToday} onFollow={followToday} />
    </>
  );
  const boards = day ? boardsByGame(day) : {};

  /** One game's results card (its title banner in the game's colour). */
  const results = (game: GameSlug) => (
    <Panel title={GAMES[game].name} icon={<GameIcon game={game} />} tone="light" game={game} flush headingLevel={3}
      period={dayPeriod} className="mc-panel--daily mc-daily__results">
      <Query query={daily} rows={4} isEmpty={(d) => !boardsByGame(d)[game]}
        empty={<span className="block px-4 py-3">{waiting(GAMES[game].name)}</span>}>
        {() => <GameResults game={game} board={boards[game]!} />}
      </Query>
    </Panel>
  );

  return (
    <div className="flex flex-col">
      {/* Where the three results cards aren't side by side, a compact strip shows all three
          winners first and carries the date controls (D92). */}
      {!threeUp && <WinnersStrip daily={day} controls={dateControls} />}

      <section className="mc-section mc-section--daily" aria-labelledby="mc-daily-title">
        <SectionHead id="mc-daily-title" title="Daily results"
          icon={threeUp ? <TrophyIcon className="mc-section__icon" /> : undefined}
          controls={threeUp ? dateControls : undefined} />
        {/* Game by game in reading order (phones: results, then its breakdown); side by side in
            pairs on tablets; from 1,280 px a 3 × 2 grid, the breakdowns under their results. */}
        <div className="mc-daily">
          <div className="mc-daily__game">
            {results("maptap")}
            <Panel title="MapTap round heatmap" icon={<PinIcon />} tone="light" game="maptap" period={dayPeriod} flush headingLevel={3}
              className="mc-panel--daily">
              <Query query={daily} rows={5}>
                {() =>
                  mapTapBoard ? (
                    <div className="mc-heat-host">
                      <Heatmap caption={`MapTap round scores on ${formatShortDate(date)}`}
                        columns={["R1", "R2", "R3", "R4", "R5"]} rows={mapTapDayHeatmap(mapTapBoard)} totalLabel="Score" day
                        playerLink={(slug) => routes.player(slug, "maptap")} />
                    </div>
                  ) : (
                    <div className="px-4">
                      <Empty>{waiting("MapTap")}</Empty>
                    </div>
                  )
                }
              </Query>
            </Panel>
          </div>
          <div className="mc-daily__game">
            {results("geohistory")}
            <Panel title="GeoHistory round heatmap" icon={<GameIcon game="geohistory" />} tone="light" game="geohistory" period={dayPeriod} flush
              headingLevel={3} className="mc-panel--daily"
              footer={geoRows.length > 0 ? <GeoSymbolKey rows={geoRows} /> : undefined}>
              <Query query={daily} rows={5}>
                {() =>
                  geoRows.length > 0 ? (
                    <div className="mc-heat-host">
                      <Heatmap caption={`GeoHistory round results on ${formatShortDate(date)}: each round's symbol and tier`}
                        columns={["R1", "R2", "R3", "R4", "R5"]} rows={geoRows} totalLabel="Score" day
                        playerLink={(slug) => routes.player(slug, "geohistory")} />
                    </div>
                  ) : (
                    <div className="px-4">
                      <Empty>{waiting("GeoHistory")}</Empty>
                    </div>
                  )
                }
              </Query>
            </Panel>
          </div>
          <div className="mc-daily__game">
            {results("tradle")}
            <Panel title="Tradle guesses" icon={<GridIcon />} tone="light" game="tradle" period={dayPeriod} headingLevel={3}
              className="mc-panel--daily mc-daily__guesses"
              footer={tradle.status === "success" && tradle.data.results > 0 ? plural(tradle.data.results, "player") : undefined}>
              <Query query={tradle} rows={5} isEmpty={(b) => !b.attempts || b.results === 0}
                empty={waiting("Tradle")}>
                {(b) => <TradleDistribution attempts={b.attempts!} height={210} counts />}
              </Query>
            </Panel>
          </div>
        </div>
      </section>

      <section className="mc-section mc-section--history" aria-labelledby="mc-history-title">
        <SectionHead id="mc-history-title" icon={<ChartIcon className="mc-section__icon" />} title="Historical stats" />
        <div className="mc-history">
          <Panel title="Leaderboard" icon={<StarIcon />} period={presetLabel(period, today)} headingLevel={3}
            className="mc-panel--history"
            actions={
              <>
                <SegmentedControl label="Game" options={gameOptions(snapshotGame)} className="mc-seg--games" value={snapshotGame} onChange={setSnapshotGame} />
                <SegmentedControl label="Period" options={PERIODS} value={period} onChange={setPeriod} className="mc-seg--period" />
              </>
            }>
            <Query query={snapshot} rows={5} isEmpty={(b) => b.players.length === 0}
              empty="No public results in this period.">
              {(b) => <LeaderboardSnapshot board={b} game={snapshotGame} />}
            </Query>
          </Panel>
          <Panel title="Streaks" icon={<FlameIcon />} period={`As of today · ${formatShortDate(today)}`} headingLevel={3}
            className="mc-panel--history"
            footer="Best is the longest ever."
            actions={<SegmentedControl label="Game" options={gameOptions(streakGame)} className="mc-seg--games" value={streakGame} onChange={setStreakGame} />}>
            <Query query={streaks} rows={5} isEmpty={(b) => b.players.length === 0} empty="No streaks yet.">
              {(b) => <StreakList board={b} game={streakGame} />}
            </Query>
          </Panel>
          <Panel title="Recent Performance" icon={<ChartIcon />} period={windowPeriod} headingLevel={3}
            className="mc-panel--history mc-history__performance"
            actions={
              <>
                <SegmentedControl label="Game" options={PERFORMANCE_OPTIONS} className="mc-seg--perf" value={performanceGame} onChange={setPerformanceGame} />
                <SegmentedControl label="Period" options={WINDOW_OPTIONS} value={`${windowDays}`} className="mc-seg--period"
                  onChange={(v) => setChosenWindow(Number(v) as PerformanceWindow)} />
              </>
            }
            footer="Group average per day">
            <PerformanceBody choice={performanceGame} puzzles={puzzles} from={span.from!} to={span.to!} days={windowDays} />
          </Panel>
        </div>
      </section>

      <p className="m-0 mt-[var(--mc-gap-lg)] text-sm text-ink-muted">
        Statistics reflect publicly visible players.
      </p>
    </div>
  );
}

/**
 * Under the date: "Live" while following today (it rolls over at midnight), otherwise a button
 * back to following today. A pinned date that happens to be today says so and can be unpinned.
 */
function TodayStatus({ following, isToday, onFollow }: { following: boolean; isToday: boolean; onFollow: () => void }): JSX.Element {
  if (following) {
    return (
      <p className="mc-live m-0" title="Shows today in New York and updates as results arrive">
        <span className="mc-live__dot" aria-hidden="true" />
        Live · today
      </p>
    );
  }
  return (
    <button type="button" className="mc-button mc-slant" onClick={onFollow}
      title="Show today in New York, updating automatically">
      {isToday ? "Follow today" : "Back to today"}
    </button>
  );
}

/** Short tier names for the GeoHistory key (the audience knows the game). */
const TIER_SHORT: Record<string, string> = {
  perfect: "Perfect",
  great: "90–100",
  ballpark: "50–89",
  off: "1–49",
  zero: "0",
  unknown: "Unknown",
};

/** A compact key: each tier seen that day, with the symbols recorded for it and its colour. */
function GeoSymbolKey({ rows }: { rows: HeatmapRow[] }): JSX.Element {
  const seen = new Map<string, Set<string>>();
  for (const row of rows) {
    for (const cell of row.symbols ?? []) {
      if (!seen.has(cell.tier)) seen.set(cell.tier, new Set());
      seen.get(cell.tier)!.add(cell.symbol);
    }
  }
  const tiers = GEO_TIERS.filter((t) => seen.has(t));
  return (
    <ul className="mc-geo-key" aria-label="Key">
      {tiers.map((t) => (
        <li key={t}>
          <span className="mc-geo-key__swatch" style={{ background: `var(--mc-geo-cell-${t})` }} aria-hidden="true">
            {[...seen.get(t)!].map((symbol) => <GeoSymbol key={symbol} symbol={symbol} size="key" />)}
          </span>
          {TIER_SHORT[t]}
        </li>
      ))}
    </ul>
  );
}

/** The performance chart and the difficulty list, for one game or all three. */
function PerformanceBody({ choice, puzzles, from, to, days }: {
  choice: PerformanceChoice;
  puzzles: Record<GameSlug, QueryState<PuzzleList>>;
  from: string;
  to: string;
  days: number;
}): JSX.Element {
  const none = `No public results in these ${days} days.`;
  if (choice !== "all") {
    return (
      <Query query={puzzles[choice]} rows={6} isEmpty={(l) => l.puzzles.length === 0} empty={none}>
        {(list) => (
          <div className="mc-perf grid gap-[var(--mc-gap-sm)]">
            <PerformanceChart list={list} game={choice} from={from} to={to} />
            <PuzzleExtremes list={list} game={choice} />
          </div>
        )}
      </Query>
    );
  }
  // All games: drawn once every game has answered; a game that failed is left out and named.
  const states = GAME_SLUGS.map((g) => [g, puzzles[g]] as const);
  if (states.some(([, q]) => q.status === "loading" || q.status === "idle")) return <Loading rows={6} />;
  const failed = states.filter(([, q]) => q.status === "error");
  const retryFailed = () => failed.forEach(([, q]) => q.retry());
  if (failed.length === states.length) return <ErrorState error={failed[0][1].error} onRetry={retryFailed} />;
  const lists: Partial<Record<GameSlug, PuzzleList>> = {};
  for (const [g, q] of states) if (q.status === "success") lists[g] = q.data;
  if (Object.values(lists).every((l) => l!.puzzles.length === 0)) {
    return <Empty>{none}</Empty>;
  }
  return (
    <div className="flex flex-col gap-3">
      {failed.length > 0 && (
        <div className="flex flex-wrap items-center gap-3 text-sm" role="status">
          <span>{failed.map(([g]) => GAMES[g].name).join(" and ")} could not be loaded and {failed.length > 1 ? "are" : "is"} not shown.</span>
          <button type="button" className="mc-button mc-slant" onClick={retryFailed}>Retry</button>
        </div>
      )}
      <div className="mc-perf grid gap-[var(--mc-gap-sm)]">
        <CombinedPerformanceChart lists={lists} from={from} to={to} />
        <AllExtremes lists={lists} />
      </div>
    </div>
  );
}

/** One rated puzzle: its date, then its figure (average score, or Tradle's solve rate and guesses). */
function PuzzleFigure({ list, game, puzzleKey }: { list: PuzzleList; game: GameSlug; puzzleKey: string }): JSX.Element {
  const p = list.puzzles.find((x) => x.puzzleKey === puzzleKey);
  if (!p) return <>{puzzleKey}</>;
  return (
    <span className="flex flex-wrap items-baseline gap-x-2">
      <span className="font-semibold">{p.puzzleDate ? formatShortDate(p.puzzleDate) : `#${puzzleKey}`}</span>
      {game === "tradle" ? (
        <span>
          <strong className="mc-num">{formatPercent(p.solveRate)}</strong> <span className="text-xs opacity-75">solved</span>{" "}
          <strong className="mc-num">{formatDecimal(p.adjustedAverage)}</strong> <span className="text-xs opacity-75">guesses</span>
        </span>
      ) : (
        <span>
          <strong className="mc-num">{formatDecimal(p.average)}</strong> <span className="text-xs opacity-75">avg</span>
        </span>
      )}
    </span>
  );
}

const EASY = "text-[var(--color-leaf-300)]";
const HARD = "text-[#f3a28c]";

/** A label column (Easiest / Hardest) beside the puzzles it names. */
function ExtremeRows({ list, game, keys, label, tone, empty }: {
  list: PuzzleList;
  game: GameSlug;
  keys: string[];
  label: string;
  tone: string;
  empty: string;
}): JSX.Element {
  return (
    <div className="grid grid-cols-[4.6rem_minmax(0,1fr)] items-baseline gap-x-2 gap-y-1">
      <dt className={`mc-label ${tone}`}>{label}</dt>
      {keys.length === 0 ? (
        <dd className="m-0 text-sm opacity-70">{empty}</dd>
      ) : (
        keys.map((key, i) => (
          <dd key={key} className={`m-0 ${i > 0 ? "col-start-2" : ""}`}>
            <PuzzleFigure list={list} game={game} puzzleKey={key} />
          </dd>
        ))
      )}
    </div>
  );
}

/** Beside the chart where the panel is wide enough, under it otherwise (.mc-perf, a container query). */
const SIDEBAR = "mc-perf__side m-0 flex flex-col gap-4 text-[0.95rem] leading-snug";

/** Each game's easiest and hardest puzzle of the window (the API's difficulty ratings). */
function AllExtremes({ lists }: { lists: Partial<Record<GameSlug, PuzzleList>> }): JSX.Element {
  return (
    <div className={SIDEBAR}>
      {GAME_SLUGS.filter((g) => lists[g]).map((g) => {
        const list = lists[g]!;
        return (
          <section key={g} className="mc-perf__game">
            <h4 className="mc-perf__game-name mc-display" style={{ color: `var(--mc-${g}-line)` }}>
              <GameIcon game={g} className="h-4 w-4" /> {GAMES[g].name}
            </h4>
            <dl className="m-0 flex flex-col gap-1">
              <ExtremeRows list={list} game={g} keys={list.easiest.slice(0, 1)} label="Easiest" tone={EASY} empty="Not rated yet" />
              <ExtremeRows list={list} game={g} keys={list.hardest.slice(0, 1)} label="Hardest" tone={HARD} empty="Not rated yet" />
            </dl>
          </section>
        );
      })}
      <p className="m-0 border-t-2 border-[rgb(245_233_206_/_0.16)] pt-3 text-xs opacity-75">Difficulty is rated on puzzles with 3+ players. Choose a game for its top three.</p>
    </div>
  );
}

function PuzzleExtremes({ list, game }: { list: PuzzleList; game: GameSlug }): JSX.Element {
  return (
    <div className={SIDEBAR}>
      <dl className="m-0 flex flex-col gap-3">
        <ExtremeRows list={list} game={game} keys={list.easiest.slice(0, 3)} label="Easiest" tone={EASY} empty="Needs puzzles with 3+ players" />
        <ExtremeRows list={list} game={game} keys={list.hardest.slice(0, 3)} label="Hardest" tone={HARD} empty="Needs puzzles with 3+ players" />
      </dl>
      <p className="m-0 text-sm"><strong className="mc-num">{list.puzzles.length}</strong> puzzles with public results</p>
    </div>
  );
}
