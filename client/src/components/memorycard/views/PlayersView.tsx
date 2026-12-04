// Players (/memorycard/players and /memorycard/players/:slug?game=): public players only.
import type { JSX } from "react";
import { Link, useNavigate, useParams, useSearchParams } from "react-router-dom";
import { formatInteger, formatMediumDate, formatRange } from "../../../lib/memorycard/format";
import { GAME_SLUGS, GAMES } from "../../../lib/memorycard/games";
import { paths } from "../../../lib/memorycard/paths";
import { ALL_TIME, PLAYER_WINDOW_DAYS, windowEnding } from "../../../lib/memorycard/ranges";
import { routes } from "../../../lib/memorycard/routes";
import type { Breakdown, GameSlug, History, Leaderboard, PlayerDirectory, Records } from "../../../lib/memorycard/types";
import { parseGame, withParams } from "../../../lib/memorycard/urlState";
import { useDashboard } from "../context";
import { GeoTierBreakdown, HistoryChart, TradleDistribution } from "../panels/Charts";
import { GameCard, PlayerCalendar, RecordsList } from "../panels/PlayerPanels";
import { PlayerRoundsTable } from "../panels/RoundsTables";
import { ChartIcon, GameIcon, StarIcon, UserIcon } from "../ui/icons";
import { Panel } from "../ui/Panel";
import { SegmentedControl } from "../ui/SegmentedControl";
import { ErrorState, Loading, Query } from "../ui/StatusState";
import { useGamesQuery } from "../useGamesQuery";
import { ViewHeader } from "../ViewHeader";
import { gameTabs as GAME_TABS } from "../ui/gameTabs";

export function PlayersView(): JSX.Element {
  const { slug } = useParams();
  const directory = useGamesQuery<PlayerDirectory>(paths.players());
  if (!slug) return <PlayerPicker directory={directory.status === "success" ? directory.data : undefined} query={directory} />;
  return <PlayerProfile slug={slug} directory={directory.status === "success" ? directory.data : undefined} />;
}

function PlayerPicker({ directory, query }: { directory?: PlayerDirectory; query: ReturnType<typeof useGamesQuery<PlayerDirectory>> }): JSX.Element {
  return (
    <div className="flex flex-col gap-6">
      <ViewHeader title="Players">
        <p className="m-0 text-ink-muted">Everyone who has agreed to appear publicly. Choose a player for their statistics, records and calendars.</p>
      </ViewHeader>
      <Panel title="Public players" icon={<UserIcon />} tone="light" flush scope={{ scope: "alltime" }}>
        <Query query={query} rows={6} isEmpty={(d) => d.players.length === 0}
          empty={<span className="block px-4">No public players yet.</span>}>
          {() => (
            <div className="mc-table-wrap">
              <table className="mc-table mc-table--striped">
                <caption className="mc-sr-only">Public players and their games played</caption>
                <thead>
                  <tr>
                    <th scope="col" className="mc-sticky">Player</th>
                    {GAME_SLUGS.map((g) => (
                      <th key={g} scope="col" className={`mc-num mc-game-${g}`}>{GAMES[g].name} played</th>
                    ))}
                    <th scope="col">Last played</th>
                  </tr>
                </thead>
                <tbody>
                  {directory!.players.map(({ player, games }) => {
                    const last = games.map((g) => g.lastPuzzleDate).filter(Boolean).sort().reverse()[0];
                    return (
                      <tr key={player.slug}>
                        <th scope="row" className="mc-sticky">
                          <Link className="mc-link" to={routes.player(player.slug)}>{player.name}</Link>
                        </th>
                        {GAME_SLUGS.map((g) => (
                          <td key={g} className="mc-num">{formatInteger(games.find((x) => x.game === g)?.played ?? 0)}</td>
                        ))}
                        <td>{formatMediumDate(last)}</td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
        </Query>
      </Panel>
    </div>
  );
}

function PlayerProfile({ slug, directory }: { slug: string; directory?: PlayerDirectory }): JSX.Element {
  const { today } = useDashboard();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const game = parseGame(params);
  const span = windowEnding(today, PLAYER_WINDOW_DAYS);

  const boards = {
    maptap: useGamesQuery<Leaderboard>(paths.leaderboard("maptap", ALL_TIME)),
    geohistory: useGamesQuery<Leaderboard>(paths.leaderboard("geohistory", ALL_TIME)),
    tradle: useGamesQuery<Leaderboard>(paths.leaderboard("tradle", ALL_TIME)),
  };
  const history = useGamesQuery<History>(paths.history(game, slug, span));
  const records = useGamesQuery<Records>(paths.records(game, ALL_TIME, slug));
  const rounds = useGamesQuery<Breakdown>(game === "tradle" ? null : paths.rounds(game, ALL_TIME, slug));

  const known = directory?.players.find((p) => p.player.slug === slug);
  const name = known?.player.name ?? (history.status === "success" ? history.data.player.name : undefined);

  if (history.status === "error" && directory && !known) {
    return (
      <div className="flex flex-col gap-6">
        <ViewHeader title="Players" />
        <Panel title="Player not found" tone="light">
          <ErrorState error={history.error} />
          <Link className="mc-link" to="/memorycard/players">See all public players</Link>
        </Panel>
      </div>
    );
  }

  return (
    <div className="flex flex-col gap-6">
      <ViewHeader title={name ?? "Player"}>
        <div className="flex flex-wrap items-end gap-4">
          <label className="flex flex-col gap-1">
            <span className="mc-label">Player</span>
            <select className="mc-input min-w-40" value={slug}
              onChange={(e) => navigate(routes.player(e.target.value, game))}>
              {!known && <option value={slug}>{name ?? slug}</option>}
              {directory?.players.map(({ player }) => (
                <option key={player.slug} value={player.slug}>{player.name}</option>
              ))}
            </select>
          </label>
          <SegmentedControl label="Game" options={GAME_TABS} value={game}
            onChange={(g: GameSlug) => setParams(withParams(params, { game: g }))} />
        </div>
      </ViewHeader>

      <div className="grid gap-6 lg:grid-cols-3">
        {GAME_SLUGS.map((g) => {
          const q = boards[g];
          return (
            <Panel key={g} title={GAMES[g].name} icon={<GameIcon game={g} />} scope={{ scope: "alltime" }}
              actions={g !== game ? (
                <button type="button" className="mc-label underline underline-offset-4" onClick={() => setParams(withParams(params, { game: g }))}>
                  Details
                </button>
              ) : undefined}
              className={g === game ? "" : "opacity-95"}>
              <Query query={q} rows={4}>
                {(b) => <GameCard entry={b.players.find((p) => p.player.slug === slug)} game={g} available={b.available} />}
              </Query>
            </Panel>
          );
        })}
      </div>

      <div className="grid gap-6 xl:grid-cols-[1.4fr_1fr]">
        <Panel title={`${GAMES[game].name} history`} icon={<ChartIcon />}
          scope={{ scope: "period", label: "Last 365 days" }}
          footer={`${GAMES[game].scale}. Thin line: each result; bold line: rolling average of the last 7 (restarting at the window's start).`}>
          <Query query={history} rows={6} isEmpty={(h) => h.points.length === 0} empty={`No ${GAMES[game].name} results in the last year.`}>
            {(h) => <HistoryChart history={h} game={game} />}
          </Query>
        </Panel>
        <Panel title="Records" icon={<StarIcon />} scope={{ scope: "alltime" }}
          footer="Ranks and margins are against every public player on the day.">
          <Query query={records} rows={6}>
            {(r) => <RecordsList records={r} game={game} showPlayer={false} />}
          </Query>
        </Panel>
      </div>

      <div className="grid gap-6 xl:grid-cols-2">
        <Panel title="Participation" icon={<GameIcon game={game} />} scope={{ scope: "period", label: formatRange(span.from, span.to) }}>
          <Query query={history} rows={4}>
            {(h) => <PlayerCalendar history={h} game={game} from={span.from!} to={span.to!} kind="participation" />}
          </Query>
        </Panel>
        <Panel title="Performance calendar" icon={<GameIcon game={game} />} scope={{ scope: "period", label: formatRange(span.from, span.to) }}>
          <Query query={history} rows={4}>
            {(h) => <PlayerCalendar history={h} game={game} from={span.from!} to={span.to!} kind="performance" />}
          </Query>
        </Panel>
      </div>

      <Panel title={game === "maptap" ? "MapTap rounds" : game === "geohistory" ? "GeoHistory symbols" : "Tradle guesses"}
        icon={<GameIcon game={game} />} scope={{ scope: "alltime" }}
        flush={game === "maptap"}
        footer={game === "maptap" ? "Average round scores out of 100; perfect rounds score exactly 100. Weighted loss = (100 − score) × the round's weight." : undefined}>
        {game === "tradle" ? (
          <Query query={boards.tradle} rows={5}>
            {(b) => {
              const entry = b.players.find((p) => p.player.slug === slug);
              return entry?.attempts ? <TradleDistribution attempts={entry.attempts} /> : <p className="m-0 text-sm">No Tradle results yet.</p>;
            }}
          </Query>
        ) : (
          <Query query={rounds} rows={5} isEmpty={(b) => b.results === 0}
            empty={<span className="block px-4">No {GAMES[game].name} results yet.</span>}>
            {(b) =>
              b.maptap && b.maptap.players[0] ? (
                <PlayerRoundsTable rounds={b.maptap.players[0]} />
              ) : b.geohistory ? (
                <div className="max-w-3xl"><GeoTierBreakdown tiers={b.geohistory.tiers} symbols={b.geohistory.symbols} /></div>
              ) : (
                <Loading />
              )
            }
          </Query>
        )}
      </Panel>
    </div>
  );
}
