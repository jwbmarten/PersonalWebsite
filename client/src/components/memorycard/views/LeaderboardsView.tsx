// Leaderboards (/memorycard/leaderboards?range=&from=&to=&{game}Sort=): all three games, stacked
// MapTap, GeoHistory, Tradle, under one shared timeframe and one ranking method (D125: Win Rate or
// Average, the visitor's saved choice), with the backend's ranks and eligibility. Each table sorts
// on its own; sorting only reorders the rows on screen and never changes a rank. ?game= (from the
// Overview's "Full leaderboard" link) scrolls to that game's table.
import { useEffect, useRef, type JSX } from "react";
import { useSearchParams } from "react-router-dom";
import { describeEligibility } from "../../../lib/memorycard/format";
import { appliedRanking, describeRanking, type RankingMethod } from "../../../lib/memorycard/ranking";
import { GAME_SLUGS, GAMES } from "../../../lib/memorycard/games";
import { paths } from "../../../lib/memorycard/paths";
import type { GameSlug, Leaderboard } from "../../../lib/memorycard/types";
import { gameSortParam, parseGameSort, parseRange, periodLabel, withParams, type RangeState } from "../../../lib/memorycard/urlState";
import { useDashboard } from "../context";
import { LeaderboardTable } from "../panels/LeaderboardPanels";
import { GameIcon } from "../ui/icons";
import { Panel } from "../ui/Panel";
import { RangePicker } from "../ui/RangePicker";
import { RankingPicker } from "../ui/RankingPicker";
import { Query } from "../ui/StatusState";
import { useGamesQuery } from "../useGamesQuery";
import { useRanking } from "../useRanking";
import { ViewHeader } from "../ViewHeader";

export function LeaderboardsView(): JSX.Element {
  const { today } = useDashboard();
  const [params, setParams] = useSearchParams();
  const range = parseRange(params, today);
  const period = periodLabel(range);
  const [ranking, setRanking] = useRanking();

  return (
    <div className="flex flex-col gap-[var(--mc-gap)]">
      <ViewHeader title="Leaderboards">
        <div className="mc-lb-controls">
          <div className="mc-timeframe">
            <RangePicker key={range.kind} state={range} today={today} large
              onPreset={(kind) => setParams(withParams(params, { range: kind, from: null, to: null }))}
              onCustom={(from, to) => setParams(withParams(params, { range: "custom", from, to }))} />
          </div>
          <RankingPicker value={ranking} onChange={setRanking} />
        </div>
      </ViewHeader>
      {GAME_SLUGS.map((game) => (
        <GameLeaderboard key={game} game={game} range={range} period={period} ranking={ranking} />
      ))}
    </div>
  );
}

function GameLeaderboard({ game, range, period, ranking }: {
  game: GameSlug;
  range: RangeState;
  period: string;
  ranking: RankingMethod;
}): JSX.Element {
  const [params, setParams] = useSearchParams();
  const sort = parseGameSort(params, game);
  const board = useGamesQuery<Leaderboard>(range.range ? paths.leaderboard(game, range.range, ranking) : null);
  const name = GAMES[game].name;

  // ?game= scrolls here once, after this table has loaded (so the page above has its height).
  const target = params.get("game") === game;
  const ref = useRef<HTMLDivElement>(null);
  const scrolled = useRef(false);
  const settled = board.status === "success" || board.status === "error";
  useEffect(() => {
    if (!target || !settled || scrolled.current) return;
    scrolled.current = true;
    ref.current?.scrollIntoView({ block: "start" });
  }, [target, settled]);

  return (
    <div ref={ref} className="mc-lb-section">
      <Panel title={`${name} leaderboard`} icon={<GameIcon game={game} />} game={game} flush id={`mc-lb-${game}`} className="mc-panel--tint"
        period={period}
        footer={board.status === "success" && board.data.players.length > 0
          ? `${describeRanking(appliedRanking(board.data), game)} ${describeEligibility(board.data.rule)}`
          : undefined}>
        {range.range === null ? (
          <p className="m-0 p-4">{range.problem ?? "Choose a range."}</p>
        ) : (
          <Query query={board} rows={6} isEmpty={(b) => b.players.length === 0}
            empty={<span className="block px-4">No public {name} results in this period.</span>}>
            {(b) => (
              <LeaderboardTable board={b} game={game} sort={sort}
                caption={`${name} leaderboard, ${period}`}
                onSort={(key, dir) => setParams(withParams(params, { [`${game}Sort`]: gameSortParam({ key, dir }) }), { replace: true })} />
            )}
          </Query>
        )}
      </Panel>
    </div>
  );
}
