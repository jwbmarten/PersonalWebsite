// Overview (/memorycard?date=YYYY-MM-DD): one puzzle day. Recap links land here. Two sections:
// Daily results (D92, D93), one card per game (the winner showcase, the group's figures, Tradle's
// standings, then the day's breakdown: MapTap and GeoHistory round heatmaps, the Tradle guesses),
// with a compact winners strip first where the cards aren't side by side; then Historical stats
// (recent performance, leaderboard, streaks). The GeoHistory round heatmap comes from the same
// daily boards; the Tradle breakdown is a single-day range of the /rounds endpoint the Analysis
// view uses for its periods. Daily panels state their date in the footer; the Historical stats
// panels say their window in their own selectors (10D/30D, 7D/30D/All; D115), so daily, period and
// all-time figures are never confused.
//
// Without ?date= the page follows the latest results (D143, restoring the default D56 replaced):
// today (New York) once it has a public result, otherwise the most recent earlier day with one; the
// catalog's background refresh moves it on to today when today's first result arrives. The stepper
// still reaches today and its empty state. A ?date= (a recap link or a stepped-to day) is kept as
// chosen, even when it is today. While the day shown is today (or a later-dated puzzle day), the
// page refetches about once a minute in the background while its tab is visible.
import { useState, type JSX, type ReactNode } from "react";
import { useSearchParams } from "react-router-dom";
import { formatDecimal, formatLongDate, formatPercent, formatShortDate, plural } from "../../../lib/memorycard/format";
import { GAME_SLUGS, GAMES, GEO_TIERS } from "../../../lib/memorycard/games";
import { paths } from "../../../lib/memorycard/paths";
import { RANKING_LABELS, RANKING_METHODS } from "../../../lib/memorycard/ranking";
import {
  ALL_TIME,
  gamesAheadOf,
  latestListedDate,
  latestResultsDate,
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
import { PerformanceChart, PerformanceStack, TradleDistribution } from "../panels/Charts";
import { LeaderboardSnapshot, StreakList } from "../panels/LeaderboardPanels";
import { GeoSymbol } from "../ui/GeoSymbol";
import { Heatmap } from "../ui/Heatmap";
import { ChartIcon, FlameIcon, GameIcon, StarIcon } from "../ui/icons";
import { Inset } from "../ui/Inset";
import { Panel } from "../ui/Panel";
import { SegmentedControl } from "../ui/SegmentedControl";
import { Empty, ErrorState, Loading, Query } from "../ui/StatusState";
import { useRanking } from "../useRanking";
import { useGamesQuery, type QueryState } from "../useGamesQuery";
import { useLiveRefresh } from "../useLiveRefresh";
import { useMediaQuery } from "../useMediaQuery";
import { SnapScreen } from "../SectionScroll";
import { useSectionScroll } from "../useSectionScroll";

/** The panels' game selectors: the chosen game shows its icon and name, the others their icon
 * only (named by aria-label and a tooltip). The chosen button has a fixed minimum width, so the
 * control keeps its size whichever game is chosen. */
// The Leaderboard and Streaks game selectors (D110): every game named, with its icon.
const BOARD_GAMES = GAME_SLUGS.map((g) => ({
  value: g,
  label: (
    <span className="mc-seg__game">
      <GameIcon game={g} className="mc-seg__icon" />
      <span>{GAMES[g].name}</span>
    </span>
  ),
}));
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

// The Leaderboard's ranking methods (D126), in the timeframes' text style.
const RANKINGS = RANKING_METHODS.map((value) => ({ value, label: RANKING_LABELS[value] }));

/** How far back a game already on a later-dated puzzle is searched for its latest result on or
 *  before today (D144); one request, and only in that case. */
const AHEAD_LOOKBACK_DAYS = 90;

/**
 * The Overview's day: a chosen ?date=, or the latest results (latestResultsDate). That comes from
 * the catalog, except for a game already on a later-dated puzzle, whose latest result on or before
 * today is read from its puzzle list (D144); until that arrives the page shows its loading state,
 * so it never opens on a day it then leaves. The lists refresh with the catalog's minute while
 * the page is following, so a first result today from such a game is seen too.
 */
export function OverviewView(): JSX.Element {
  const { catalog, today } = useDashboard();
  const [params] = useSearchParams();
  const max = maxSelectableDate(catalog, today);
  const requested = parseDate(params);
  const auto = requested === undefined || requested > max;
  const ahead = auto ? gamesAheadOf(catalog, today) : [];
  const tick = useLiveRefresh(ahead.length > 0);
  const lookback = windowEnding(today, AHEAD_LOOKBACK_DAYS);
  const lists: Record<GameSlug, QueryState<PuzzleList>> = {
    maptap: useGamesQuery<PuzzleList>(ahead.includes("maptap") ? paths.puzzles("maptap", lookback) : null, { refresh: tick }),
    geohistory: useGamesQuery<PuzzleList>(ahead.includes("geohistory") ? paths.puzzles("geohistory", lookback) : null, { refresh: tick }),
    tradle: useGamesQuery<PuzzleList>(ahead.includes("tradle") ? paths.puzzles("tradle", lookback) : null, { refresh: tick }),
  };
  const earlier: Record<string, string | null> = {};
  for (const slug of ahead) {
    const list = lists[slug as GameSlug];
    if (list?.status === "loading" || list?.status === "idle") return <Loading rows={6} label="Loading the latest results" />;
    // A failed list counts as no earlier result: the other games still decide the day.
    earlier[slug] = list?.status === "success" ? latestListedDate(list.data, today) : null;
  }
  const { date, following } = overviewDate(requested, latestResultsDate(catalog, today, earlier), max);
  return <OverviewDay date={date} following={following} max={max} />;
}

function OverviewDay({ date, following, max }: { date: string; following: boolean; max: string }): JSX.Element {
  const { today } = useDashboard();
  const [params, setParams] = useSearchParams();
  const isToday = date === today;
  // Today's results (and a later-dated puzzle day's) are still arriving: refresh them quietly.
  const refresh = useLiveRefresh(date >= today);
  const live = { refresh };
  // The performance period: 10 days on phones and 30 on wider screens until the reader picks one,
  // which then holds through resizes.
  const wide = useMediaQuery("(min-width: 768px)");
  const [chosenWindow, setChosenWindow] = useState<PerformanceWindow | null>(null);
  const windowDays: PerformanceWindow = chosenWindow ?? (wide ? 30 : 10);
  const span = windowEnding(date, windowDays);
  // "Past N days" only when the window really ends today; otherwise it names its last day.
  const dayPeriod = formatLongDate(date);

  const [snapshotGame, setSnapshotGame] = useState<GameSlug>("maptap");
  const [period, setPeriod] = useState<Exclude<RangeKind, "custom">>("30d");
  const [streakGame, setStreakGame] = useState<GameSlug>("maptap");
  // The Leaderboard's ranking method: the visitor's one preference (D125), also chosen here (D126).
  const [ranking, setRanking] = useRanking();
  const [performanceGame, setPerformanceGame] = useState<PerformanceChoice>("all");
  const snap = useSectionScroll();

  const daily = useGamesQuery<Daily>(paths.daily(date), live);
  const snapshot = useGamesQuery<Leaderboard>(paths.leaderboard(snapshotGame, presetRange(period, today)!, ranking), live);
  const streaks = useGamesQuery<Leaderboard>(paths.leaderboard(streakGame, ALL_TIME, ranking), live);
  const puzzles: Record<GameSlug, QueryState<PuzzleList>> = {
    maptap: useGamesQuery<PuzzleList>(paths.puzzles("maptap", span), live),
    geohistory: useGamesQuery<PuzzleList>(paths.puzzles("geohistory", span), live),
    tradle: useGamesQuery<PuzzleList>(paths.puzzles("tradle", span), live),
  };
  // The day's Tradle breakdown: a single-day range (from == to) of the period endpoint.
  const tradle = useGamesQuery<Breakdown>(paths.rounds("tradle", { from: date, to: date }), live);

  // Stepping or picking a date always pins it (?date=), even today; "Latest results" unpins.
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

  /**
   * One game's card (D93): the winner showcase, the group's figures (and, for Tradle, the other
   * players' standings), then the day's breakdown under a small label, with the date once, in the
   * footer.
   */
  const gameCard = (game: GameSlug, detail: { label?: string; body: () => ReactNode; footer?: ReactNode }) => (
    <Panel title={GAMES[game].name} icon={<GameIcon game={game} />} game={game} flush headingLevel={3}
      period={dayPeriod} footer={detail.footer} className="mc-panel--daily mc-panel--tint mc-gamecard">
      <Query query={daily} rows={6} isEmpty={(d) => !boardsByGame(d)[game]}
        empty={<span className="block px-4 py-3">{waiting(GAMES[game].name)}</span>}>
        {() => (
          <div className="mc-gamecard__body">
            <GameResults game={game} board={boards[game]!} standings={game === "tradle"} />
            <div className="mc-gamecard__detail">
              {detail.label && <h4 className="mc-gamecard__label">{detail.label}</h4>}
              {detail.body()}
            </div>
          </div>
        )}
      </Query>
    </Panel>
  );

  const guessesTitle = <h4 className="mc-chartpanel__title">Guesses</h4>;

  // Leaderboard and streaks: beside or under Recent performance from 768 px, before it on phones.
  // Compact, data-first panels (D110): a full-width game selector and text timeframes in the
  // header; no period footer (the timeframe says it) and no link to the full leaderboard (the
  // navigation has it).
  const side = (
    <div key="side" className="mc-hstats__side">
      <Panel title="Leaderboard" icon={<StarIcon />} headingLevel={3}
        className="mc-panel--history mc-panel--board"
        actions={
          <>
            <SegmentedControl label="Game" options={BOARD_GAMES} className="mc-seg--board" value={snapshotGame} onChange={setSnapshotGame} />
            <div className="mc-board__controls">
              <SegmentedControl label="Rank by" options={RANKINGS} value={ranking} onChange={setRanking} className="mc-seg--text" />
              <SegmentedControl label="Period" options={PERIODS} value={period} onChange={setPeriod} className="mc-seg--text" />
            </div>
          </>
        }>
        <Query query={snapshot} rows={5} isEmpty={(b) => b.players.length === 0}
          empty="No public results in this period.">
          {(b) => <LeaderboardSnapshot board={b} game={snapshotGame} />}
        </Query>
      </Panel>
      <Panel title="Streaks" icon={<FlameIcon />} headingLevel={3}
        className="mc-panel--history mc-panel--board"
        actions={<SegmentedControl label="Game" options={BOARD_GAMES} className="mc-seg--board" value={streakGame} onChange={setStreakGame} />}>
        <Query query={streaks} rows={5} isEmpty={(b) => b.players.length === 0} empty="No streaks yet.">
          {(b) => <StreakList board={b} game={streakGame} />}
        </Query>
      </Panel>
    </div>
  );

  const mapTapCard = gameCard("maptap", {
    label: "Rounds",
    body: () => (
      <div className="mc-heat-host">
        <Heatmap caption={`MapTap round scores on ${formatShortDate(date)}`}
          columns={["R1", "R2", "R3", "R4", "R5"]} rows={mapTapDayHeatmap(mapTapBoard!)} totalLabel="Score" day
          playerLink={(slug) => routes.player(slug, "maptap")} />
      </div>
    ),
  });
  const geoCard = gameCard("geohistory", {
    label: "Rounds",
    footer: geoRows.length > 0 ? <GeoSymbolKey rows={geoRows} /> : undefined,
    body: () => (
      <div className="mc-heat-host">
        <Heatmap caption={`GeoHistory round results on ${formatShortDate(date)}: each round's symbol and tier`}
          columns={["R1", "R2", "R3", "R4", "R5"]} rows={geoRows} totalLabel="Score" day
          playerLink={(slug) => routes.player(slug, "geohistory")} />
      </div>
    ),
  });
  // Tradle's guesses chart is an inset panel with its heading inside (D107); the data-table
  // toggle stays under it.
  const tradleCard = gameCard("tradle", {
    footer: tradle.status === "success" && tradle.data.results > 0 ? plural(tradle.data.results, "player") : undefined,
    body: () => (
      <div className="mc-gamecard__chart">
        <Query query={tradle} rows={4} isEmpty={(b) => !b.attempts || b.results === 0}
          empty={<Inset className="mc-chartpanel">{guessesTitle}<p className="mc-chartpanel__empty">No guesses recorded for this day.</p></Inset>}>
          {(b) => <TradleDistribution attempts={b.attempts!} height={null} counts strip={false} inset={guessesTitle} />}
        </Query>
      </div>
    ),
  });
  const performance = (
    <Panel key="performance" title="Recent performance" icon={<ChartIcon />} headingLevel={3}
      className="mc-panel--history mc-hstats__performance"
      actions={
        <>
          <SegmentedControl label="Game" options={PERFORMANCE_OPTIONS} className="mc-seg--board mc-seg--inline" value={performanceGame} onChange={setPerformanceGame} />
          <SegmentedControl label="Period" options={WINDOW_OPTIONS} value={`${windowDays}`} className="mc-seg--text"
            onChange={(v) => setChosenWindow(Number(v) as PerformanceWindow)} />
        </>
      }>
      <PerformanceBody choice={performanceGame} puzzles={puzzles} from={span.from!} to={span.to!} days={windowDays} />
    </Panel>
  );
  const dailyHead = <SectionHead id="mc-daily-title" title="Daily results" />;
  const historyHead = <SectionHead id="mc-history-title" icon={<ChartIcon className="mc-section__icon" />} title="Historical stats" />;
  const footnote = (
    <p className="m-0 mt-[var(--mc-gap-lg)] text-sm text-ink-muted">
      Statistics reflect publicly visible players.
    </p>
  );

  // EXPERIMENT (?section-scroll=1, development server, phones only): one screen per section.
  if (snap) {
    return (
      <div className="flex flex-col">
        <WinnersStrip daily={day} controls={dateControls} next={{ headingId: "mc-daily-title", title: GAMES.maptap.name }} />
        <section className="mc-section mc-section--daily" aria-labelledby="mc-daily-title">
          <SnapScreen id="mc-snap-maptap" label={GAMES.maptap.name}
            prev={{ title: "Daily winners", target: "top" }} next={{ title: GAMES.geohistory.name, target: "mc-snap-geohistory" }}>
            {dailyHead}
            {mapTapCard}
          </SnapScreen>
          <SnapScreen id="mc-snap-geohistory" label={GAMES.geohistory.name}
            prev={{ title: GAMES.maptap.name, target: "mc-snap-maptap" }} next={{ title: GAMES.tradle.name, target: "mc-snap-tradle" }}>
            {geoCard}
          </SnapScreen>
          <SnapScreen id="mc-snap-tradle" label={GAMES.tradle.name}
            prev={{ title: GAMES.geohistory.name, target: "mc-snap-geohistory" }} next={{ title: "Historical stats", target: "mc-snap-history" }}>
            {tradleCard}
          </SnapScreen>
        </section>
        <section className="mc-section mc-section--history" aria-labelledby="mc-history-title">
          <SnapScreen id="mc-snap-history" label="Historical stats" prev={{ title: GAMES.tradle.name, target: "mc-snap-tradle" }}>
            {historyHead}
            <div className="mc-hstats">
              {side}
              {performance}
            </div>
          </SnapScreen>
        </section>
        {footnote}
      </div>
    );
  }

  return (
    <div className="flex flex-col">
      {/* The compact winners strip leads at every width and carries the date controls (D96). */}
      <WinnersStrip daily={day} controls={dateControls} next={{ headingId: "mc-daily-title", title: "Daily results" }} />

      <section className="mc-section mc-section--daily" aria-labelledby="mc-daily-title">
        {dailyHead}
        {/* One full-width card per game, one under another (D96); a wide card puts its breakdown
            beside its results. */}
        <div className="mc-daily">
          {mapTapCard}
          {geoCard}
          {tradleCard}
        </div>
      </section>

      <section className="mc-section mc-section--history" aria-labelledby="mc-history-title">
        {historyHead}
        {/* Recent performance leads from 768 px, full width, with the leaderboard and streaks side
            by side under it (D111; D93 had it on the left two-thirds from 1,280 px); on phones it
            comes last, after them (D105). The panels are reordered, not just restyled, so reading
            and focus order follow what is shown. */}
        <div className="mc-hstats">
          {!wide && side}
          {performance}
          {wide && side}
        </div>
      </section>

      {footnote}
    </div>
  );
}

/**
 * Beside the date (D143): "Live · Today" while following the latest results and they are today's;
 * a quiet "Latest results" (no live dot) while following them on an earlier day, before today's
 * first result; on a pinned date, a "Latest results" button back to following them.
 */
function TodayStatus({ following, isToday, onFollow }: { following: boolean; isToday: boolean; onFollow: () => void }): JSX.Element {
  if (following && isToday) {
    return (
      <p className="mc-live" title="Shows today in New York and updates as results arrive">
        <span className="mc-live__dot" aria-hidden="true" />
        {/* "Live · today"; on phones just "Today" beside the heading (D128). */}
        <span>
          <span className="mc-live__prefix">Live · </span>Today
        </span>
      </p>
    );
  }
  if (following) {
    return (
      <p className="mc-live" title="No results yet today in New York; today shows here when the first result arrives">
        <span>Latest results</span>
      </p>
    );
  }
  return (
    <button type="button" className="mc-button mc-button--quiet" onClick={onFollow}
      title="Show the latest day with results, moving to today when its first result arrives">
      Latest results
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
          <span className="mc-geo-key__swatch mc-geo-key__swatch--plain" aria-hidden="true">
            {[...seen.get(t)!].map((symbol) => <GeoSymbol key={symbol} symbol={symbol} size="key" />)}
          </span>
          {TIER_SHORT[t]}
        </li>
      ))}
    </ul>
  );
}

/** The performance chart and the easiest and hardest puzzles under it, for one game; for all
 *  three, one compact chart per game, each with its easiest and hardest beside it (D111). */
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
          <PerformanceChart list={list} game={choice} from={from} to={to} below={<PuzzleExtremes list={list} game={choice} />} />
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
          <button type="button" className="mc-button" onClick={retryFailed}>Retry</button>
        </div>
      )}
      <PerformanceStack lists={lists} from={from} to={to} aside={(g, list) => <StackExtremes list={list} game={g} />} />
    </div>
  );
}

/** A rated puzzle's figure: the group's average score, or Tradle's average guesses. */
function puzzleValue(p: PuzzleList["puzzles"][number], game: GameSlug): string {
  return formatDecimal(game === "tradle" ? p.adjustedAverage : p.average);
}

function findPuzzle(list: PuzzleList, key: string | undefined) {
  return key === undefined ? undefined : list.puzzles.find((x) => x.puzzleKey === key);
}

/** One flat tile under a single game's chart (D111): the label, the figure, then the date (and
 *  Tradle's solve rate). The API's difficulty rating; puzzles with 3+ players only. */
function ExtremeTile({ list, game, puzzleKey, label, tone }: {
  list: PuzzleList;
  game: GameSlug;
  puzzleKey: string | undefined;
  label: string;
  tone: "easy" | "hard";
}): JSX.Element {
  const p = findPuzzle(list, puzzleKey);
  return (
    <div className={`mc-extreme mc-extreme--${tone}`}>
      <p className="mc-extreme__label">{label}</p>
      {puzzleKey === undefined ? (
        <p className="mc-extreme__meta">Needs puzzles with 3+ players</p>
      ) : p ? (
        <>
          <p className="mc-extreme__value">
            {puzzleValue(p, game)}
            {game === "tradle" && <span className="mc-extreme__unit"> guesses</span>}
          </p>
          <p className="mc-extreme__meta">
            {p.puzzleDate ? formatShortDate(p.puzzleDate) : `#${puzzleKey}`}
            {game === "tradle" && <> · {formatPercent(p.solveRate)} solved</>}
          </p>
        </>
      ) : (
        <p className="mc-extreme__meta">#{puzzleKey}</p>
      )}
    </div>
  );
}

function PuzzleExtremes({ list, game }: { list: PuzzleList; game: GameSlug }): JSX.Element {
  return (
    <div className="mc-extremes">
      <ExtremeTile list={list} game={game} puzzleKey={list.easiest[0]} label="Easiest puzzle" tone="easy" />
      <ExtremeTile list={list} game={game} puzzleKey={list.hardest[0]} label="Hardest puzzle" tone="hard" />
    </div>
  );
}

/** Beside a game's compact chart (All games): its easiest and hardest puzzle, date and figure. */
function StackExtremes({ list, game }: { list: PuzzleList; game: GameSlug }): JSX.Element {
  const line = (key: string | undefined) => {
    const p = findPuzzle(list, key);
    if (key === undefined) return <span className="mc-extreme__none">Not rated yet</span>;
    if (!p) return <>#{key}</>;
    return (
      <>
        <span>{p.puzzleDate ? formatShortDate(p.puzzleDate) : `#${key}`}</span>{" "}
        <strong className="mc-num">{puzzleValue(p, game)}</strong>
      </>
    );
  };
  return (
    <dl className="mc-stackx">
      <div>
        <dt className="mc-extreme__label mc-extreme--easy">Easiest</dt>
        <dd>{line(list.easiest[0])}</dd>
      </div>
      <div>
        <dt className="mc-extreme__label mc-extreme--hard">Hardest</dt>
        <dd>{line(list.hardest[0])}</dd>
      </div>
    </dl>
  );
}
