// Leaderboards (/memorycard/leaderboards?game=&range=&from=&to=&sort=&dir=): one game at a time,
// with the backend's ranks and eligibility. Sorting only reorders the displayed rows.
import type { JSX } from "react";
import { useSearchParams } from "react-router-dom";
import { formatRange } from "../../../lib/memorycard/format";
import { GAMES } from "../../../lib/memorycard/games";
import { paths } from "../../../lib/memorycard/paths";
import type { GameSlug, Leaderboard } from "../../../lib/memorycard/types";
import { parseGame, parseRange, parseSort, withParams } from "../../../lib/memorycard/urlState";
import { useDashboard } from "../context";
import { LeaderboardTable } from "../panels/LeaderboardPanels";
import { gameTabs as GAME_TABS } from "../ui/gameTabs";
import { StarIcon } from "../ui/icons";
import { Panel } from "../ui/Panel";
import { RangePicker } from "../ui/RangePicker";
import { SegmentedControl } from "../ui/SegmentedControl";
import { Query } from "../ui/StatusState";
import { useGamesQuery } from "../useGamesQuery";
import { ViewHeader } from "../ViewHeader";

export function LeaderboardsView(): JSX.Element {
  const { today } = useDashboard();
  const [params, setParams] = useSearchParams();
  const game = parseGame(params);
  const range = parseRange(params, today);
  const sort = parseSort(params);
  const board = useGamesQuery<Leaderboard>(range.range ? paths.leaderboard(game, range.range) : null);
  const label = range.range ? formatRange(range.range.from, range.range.to) : "Custom range";

  return (
    <div className="flex flex-col gap-6">
      <ViewHeader title="Leaderboards">
        <div className="flex flex-wrap items-start gap-4">
          <SegmentedControl label="Game" options={GAME_TABS} value={game}
            onChange={(g: GameSlug) => setParams(withParams(params, { game: g, sort: null, dir: null }))} />
          <RangePicker key={range.kind} state={range} today={today}
            onPreset={(kind) => setParams(withParams(params, { range: kind, from: null, to: null }))}
            onCustom={(from, to) => setParams(withParams(params, { range: "custom", from, to }))} />
        </div>
        <p className="m-0 text-sm text-ink-muted">
          {GAMES[game].scale}. Ranked by average over the period; a missed puzzle never counts against anyone.
        </p>
      </ViewHeader>

      <Panel title={`${GAMES[game].name} leaderboard`} icon={<StarIcon />} tone="light" flush
        scope={{ scope: range.kind === "all" ? "alltime" : "period", label }}
        footer="Streak = current run of consecutive puzzles, as of today. Form = average of the last 10 results in the period (▲ better, ▼ worse than the period average).">
        {range.range === null ? (
          <p className="m-0 p-4">{range.problem ?? "Choose a range."}</p>
        ) : (
          <Query query={board} rows={7} isEmpty={(b) => b.players.length === 0}
            empty={<span className="block px-4">No public {GAMES[game].name} results in this period.</span>}>
            {(b) => (
              <LeaderboardTable board={b} game={game} sort={sort}
                caption={`${GAMES[game].name} leaderboard, ${label}`}
                onSort={(key, dir) => setParams(withParams(params, { sort: key === "rank" && dir === "asc" ? null : key, dir: key === "rank" && dir === "asc" ? null : dir }))} />
            )}
          </Query>
        )}
      </Panel>
    </div>
  );
}
