// Overview (/memorycard?date=YYYY-MM-DD): one puzzle day, as in the approved mockup. Recap links
// land here. Day panels follow the selected date; snapshot and streaks are labelled with their own
// periods, so daily, period and all-time figures are never confused.
import { useState, type JSX } from "react";
import { useSearchParams } from "react-router-dom";
import { formatDecimal, formatPercent, formatRange, formatShortDate } from "../../../lib/memorycard/format";
import { GAME_SLUGS, GAMES } from "../../../lib/memorycard/games";
import { paths } from "../../../lib/memorycard/paths";
import {
  ALL_TIME,
  defaultDate,
  maxSelectableDate,
  OVERVIEW_WINDOW_DAYS,
  presetRange,
  windowEnding,
  type RangeKind,
} from "../../../lib/memorycard/ranges";
import { boardsByGame, mapTapDayHeatmap } from "../../../lib/memorycard/transform";
import type { Breakdown, Daily, GameSlug, Leaderboard, PuzzleList } from "../../../lib/memorycard/types";
import { parseDate, withParams } from "../../../lib/memorycard/urlState";
import { routes } from "../../../lib/memorycard/routes";
import { useDashboard } from "../context";
import { DailyScoreboard, DateStepper, WinnersStrip } from "../panels/DailyPanels";
import { GeoTierBreakdown, PerformanceChart, TradleDistribution } from "../panels/Charts";
import { LeaderboardSnapshot, StreakList } from "../panels/LeaderboardPanels";
import { Heatmap } from "../ui/Heatmap";
import { ChartIcon, ColumnsIcon, FlameIcon, GameIcon, GridIcon, PinIcon, StarIcon } from "../ui/icons";
import { Panel } from "../ui/Panel";
import { SegmentedControl } from "../ui/SegmentedControl";
import { Empty, Query } from "../ui/StatusState";
import { LogoBlock } from "../ViewHeader";
import { useGamesQuery } from "../useGamesQuery";

const GAME_OPTIONS = GAME_SLUGS.map((g) => ({ value: g, label: <GameIcon game={g} className="h-3.5 w-3.5" />, title: GAMES[g].name }));
const GAME_NAME_OPTIONS = GAME_SLUGS.map((g) => ({ value: g, label: GAMES[g].name }));
const PERIODS: Array<{ value: Exclude<RangeKind, "custom">; label: string }> = [
  { value: "7d", label: "7D" },
  { value: "30d", label: "30D" },
  { value: "all", label: "All" },
];
// Presets end today (not on the selected date), so the snapshot label says so.
const PERIOD_LABEL = { "7d": "7 days to today", "30d": "30 days to today", all: "All time" } as const;

export function OverviewView(): JSX.Element {
  const { catalog, today } = useDashboard();
  const [params, setParams] = useSearchParams();
  const max = maxSelectableDate(catalog, today);
  const requested = parseDate(params);
  const date = requested && requested <= max ? requested : defaultDate(catalog, today);
  const span = windowEnding(date, OVERVIEW_WINDOW_DAYS);
  const windowLabel = `${OVERVIEW_WINDOW_DAYS} days to ${formatShortDate(date)}`;

  const [snapshotGame, setSnapshotGame] = useState<GameSlug>("maptap");
  const [period, setPeriod] = useState<Exclude<RangeKind, "custom">>("30d");
  const [streakGame, setStreakGame] = useState<GameSlug>("maptap");
  const [performanceGame, setPerformanceGame] = useState<GameSlug>("maptap");

  const daily = useGamesQuery<Daily>(paths.daily(date));
  const snapshot = useGamesQuery<Leaderboard>(paths.leaderboard(snapshotGame, presetRange(period, today)!));
  const streaks = useGamesQuery<Leaderboard>(paths.leaderboard(streakGame, ALL_TIME));
  const performance = useGamesQuery<PuzzleList>(paths.puzzles(performanceGame, span));
  const geo = useGamesQuery<Breakdown>(paths.rounds("geohistory", span));
  const tradle = useGamesQuery<Breakdown>(paths.rounds("tradle", span));

  const fallback = defaultDate(catalog, today);
  const selectDate = (next: string) => setParams(withParams(params, { date: next === fallback ? null : next }));
  const day = daily.status === "success" ? daily.data : undefined;
  const mapTapBoard = day ? boardsByGame(day).maptap : undefined;

  return (
    <div className="flex flex-col gap-7">
      <div className="grid items-start gap-6 xl:grid-cols-[minmax(260px,340px)_1fr]">
        <LogoBlock />
        <div className="flex min-w-0 flex-col gap-6">
          <div className="grid items-center gap-5 lg:grid-cols-[minmax(320px,0.85fr)_1.15fr]">
            <DateStepper date={date} max={max} onChange={selectDate} />
            <WinnersStrip daily={day} />
          </div>
          <div className="grid gap-6 lg:grid-cols-2 2xl:grid-cols-[1.45fr_1fr_0.95fr]">
            <Panel title="Scoreboard" tone="light" flush scope={{ scope: "day", label: formatShortDate(date) }}
              className="lg:col-span-2 2xl:col-span-1" id="mc-scoreboard"
              footer="Each game is ranked separately (#rank); there is no combined score.">
              <div className="p-0">
                <Query query={daily} rows={5} isEmpty={(d) => d.boards.length === 0}
                  empty={<span className="block px-4">No public results for this date.</span>}>
                  {(d) => <DailyScoreboard daily={d} />}
                </Query>
              </div>
            </Panel>
            <Panel title="Leaderboard" icon={<StarIcon />} scope={{ scope: "period", label: PERIOD_LABEL[period] }}
              actions={
                <>
                  <SegmentedControl label="Game" options={GAME_OPTIONS} value={snapshotGame} onChange={setSnapshotGame} />
                  <SegmentedControl label="Period" options={PERIODS} value={period} onChange={setPeriod} />
                </>
              }>
              <Query query={snapshot} rows={5} isEmpty={(b) => b.players.length === 0}
                empty="No public results in this period.">
                {(b) => <LeaderboardSnapshot board={b} game={snapshotGame} />}
              </Query>
            </Panel>
            <Panel title="Streaks" icon={<FlameIcon />} scope={{ scope: "today" }}
              actions={<SegmentedControl label="Game" options={GAME_OPTIONS} value={streakGame} onChange={setStreakGame} />}>
              <Query query={streaks} rows={5} isEmpty={(b) => b.players.length === 0} empty="No streaks yet.">
                {(b) => <StreakList board={b} game={streakGame} />}
              </Query>
            </Panel>
          </div>
        </div>
      </div>

      <Panel title="Performance" icon={<ChartIcon />} scope={{ scope: "period", label: windowLabel }}
        actions={<SegmentedControl label="Game" options={GAME_NAME_OPTIONS} value={performanceGame} onChange={setPerformanceGame} />}
        footer={`${GAMES[performanceGame].name}: group ${performanceGame === "tradle" ? "average guesses per puzzle (X counts as 7; fewer is better)" : "average score per puzzle, out of 1,000"}. Each game has its own scale.`}>
        <Query query={performance} rows={6} isEmpty={(l) => l.puzzles.length === 0} empty="No public results in these 30 days.">
          {(list) => (
            <div className="grid gap-5 lg:grid-cols-[1fr_240px]">
              <PerformanceChart list={list} game={performanceGame} />
              <PuzzleExtremes list={list} game={performanceGame} />
            </div>
          )}
        </Query>
      </Panel>

      <div className="grid gap-6 md:grid-cols-2 xl:grid-cols-3">
        <Panel title="MapTap round heatmap" icon={<PinIcon />} scope={{ scope: "day", label: formatShortDate(date) }} flush
          footer="Round scores out of 100 (rounds weighted ×1 ×1 ×2 ×3 ×3), with each share's emoji.">
          <Query query={daily} rows={5}>
            {() =>
              mapTapBoard ? (
                <Heatmap caption={`MapTap round scores on ${formatShortDate(date)}`}
                  columns={["R1", "R2", "R3", "R4", "R5"]} rows={mapTapDayHeatmap(mapTapBoard)} totalLabel="Score"
                  playerLink={(slug) => routes.player(slug, "maptap")} />
              ) : (
                <div className="px-4">
                  <Empty>No public MapTap results for this date.</Empty>
                </div>
              )
            }
          </Query>
        </Panel>
        <Panel title="GeoHistory symbols" icon={<ColumnsIcon />} scope={{ scope: "period", label: windowLabel }}>
          <Query query={geo} rows={5} isEmpty={(b) => !b.geohistory} empty="No public GeoHistory results in these 30 days.">
            {(b) => <GeoTierBreakdown tiers={b.geohistory!.tiers} symbols={b.geohistory!.symbols} />}
          </Query>
        </Panel>
        <Panel title="Tradle guesses" icon={<GridIcon />} scope={{ scope: "period", label: windowLabel }}>
          <Query query={tradle} rows={5} isEmpty={(b) => !b.attempts} empty="No public Tradle results in these 30 days.">
            {(b) => <TradleDistribution attempts={b.attempts!} />}
          </Query>
        </Panel>
      </div>
      <p className="m-0 text-sm text-ink-muted">
        Showing {formatRange(span.from, span.to)} for 30-day panels. Statistics include only players who agreed to appear
        publicly, so wins and averages can differ from the Discord recaps.
      </p>
    </div>
  );
}

function PuzzleExtremes({ list, game }: { list: PuzzleList; game: GameSlug }): JSX.Element {
  const byKey = new Map(list.puzzles.map((p) => [p.puzzleKey, p]));
  const describe = (key: string) => {
    const p = byKey.get(key);
    if (!p) return key;
    const label = p.puzzleDate ? formatShortDate(p.puzzleDate) : `#${key}`;
    const value =
      game === "tradle"
        ? `${formatPercent(p.solveRate)} solved · ${formatDecimal(p.adjustedAverage)} guesses`
        : `avg ${formatDecimal(p.average)}`;
    return `${label}: ${value}`;
  };
  return (
    <dl className="m-0 flex flex-col gap-3 border-l-0 text-sm lg:border-l-2 lg:border-[var(--rule-panel)] lg:pl-4">
      <div>
        <dt className="mc-label text-[var(--color-leaf-300)]">Easiest</dt>
        {list.easiest.slice(0, 3).map((key) => (
          <dd key={key} className="m-0">{describe(key)}</dd>
        ))}
        {list.easiest.length === 0 && <dd className="m-0 opacity-70">Needs puzzles with 3+ players</dd>}
      </div>
      <div>
        <dt className="mc-label text-[#f3a28c]">Hardest</dt>
        {list.hardest.slice(0, 3).map((key) => (
          <dd key={key} className="m-0">{describe(key)}</dd>
        ))}
        {list.hardest.length === 0 && <dd className="m-0 opacity-70">Needs puzzles with 3+ players</dd>}
      </div>
      <div>
        <dt className="mc-label opacity-75">Puzzles</dt>
        <dd className="m-0">{list.puzzles.length} with public results</dd>
      </div>
    </dl>
  );
}
