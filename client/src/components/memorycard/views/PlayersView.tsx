// Players (/memorycard/players and /memorycard/players/:slug?game=): public players only.
//
// The directory is a grid of player cards (a whole card links to the profile). A profile shows
// the player's personal bests (D103), the Medal Chest (D121), the three all-time game cards (static summaries, stacked
// full width), then a "Game breakdown" bar, the only control that picks the game for everything
// below it (the choice is ?game=), then that game's history, records, calendars and round
// statistics. Panels name their period in a footer.
import type { JSX } from "react";
import { Link, useNavigate, useParams, useSearchParams } from "react-router-dom";
import { formatInteger, formatMediumDate, formatRange } from "../../../lib/memorycard/format";
import { GAME_SLUGS, GAMES } from "../../../lib/memorycard/games";
import { paths } from "../../../lib/memorycard/paths";
import { ALL_TIME, PLAYER_WINDOW_DAYS, windowEnding } from "../../../lib/memorycard/ranges";
import { routes } from "../../../lib/memorycard/routes";
import { collectionStart } from "../../../lib/memorycard/transform";
import type { Breakdown, History, Leaderboard, MedalTable, PlayerDirectory, PlayerGame, Records } from "../../../lib/memorycard/types";
import { parseGame } from "../../../lib/memorycard/urlState";
import { useDashboard } from "../context";
import { HistoryChart, TradleDistribution } from "../panels/Charts";
import { MedalChest } from "../panels/MedalChest";
import { GameCard, PersonalBests, PlayerCalendar, RecordsList } from "../panels/PlayerPanels";
import { PlayerGeoRoundsTable, PlayerRoundsTable } from "../panels/RoundsTables";
import { ChartIcon, GameIcon, StarIcon } from "../ui/icons";
import { Panel } from "../ui/Panel";
import { GameNav } from "../ui/GameNav";
import { ErrorState, Loading, Query } from "../ui/StatusState";
import { useRanking } from "../useRanking";
import { useGamesQuery } from "../useGamesQuery";
import { ViewHeader } from "../ViewHeader";

export function PlayersView(): JSX.Element {
  const { slug } = useParams();
  const directory = useGamesQuery<PlayerDirectory>(paths.players());
  if (!slug) return <PlayerPicker directory={directory.status === "success" ? directory.data : undefined} query={directory} />;
  return <PlayerProfile slug={slug} directory={directory.status === "success" ? directory.data : undefined} />;
}

function PlayerPicker({ directory, query }: { directory?: PlayerDirectory; query: ReturnType<typeof useGamesQuery<PlayerDirectory>> }): JSX.Element {
  return (
    <div className="flex flex-col gap-[var(--mc-gap)]">
      <ViewHeader title="Players" />
      <Query query={query} rows={6} isEmpty={(d) => d.players.length === 0} empty="No public players yet.">
        {() => (
          <ul className="mc-pgrid" aria-label="Players">
            {directory!.players.map(({ player, games }) => (
              <li key={player.slug}>
                <PlayerCard slug={player.slug} name={player.name} games={games} />
              </li>
            ))}
          </ul>
        )}
      </Query>
    </div>
  );
}

/**
 * A directory card, after a game's player-select screen: the name large, total puzzles played,
 * each game's count in its colour, and the last day played. The whole card is one link; its
 * accessible name is the player's name, and the figures follow as its description.
 */
function PlayerCard({ slug, name, games }: { slug: string; name: string; games: PlayerGame[] }): JSX.Element {
  const total = games.reduce((sum, g) => sum + g.played, 0);
  const last = games.map((g) => g.lastPuzzleDate).filter(Boolean).sort().reverse()[0];
  const id = `mc-pcard-${slug}`;
  return (
    <Link className="mc-pcard" to={routes.player(slug)} aria-labelledby={`${id}-name`} aria-describedby={`${id}-stats`}>
      <span className="mc-pcard__frame mc-bevel">
        <span className="mc-pcard__body mc-bevel">
          <span className="mc-pcard__head">
            <span className="mc-pcard__name mc-display" id={`${id}-name`}>{name}</span>
            <span className="mc-pcard__cue mc-display" aria-hidden="true">Select ▶</span>
          </span>
          <span className="mc-pcard__stats" id={`${id}-stats`}>
            <span className="mc-pcard__total">
              <strong>{formatInteger(total)}</strong> <span>{total === 1 ? "puzzle" : "puzzles"} played</span>
            </span>
            <span className="mc-pcard__games">
              {GAME_SLUGS.map((g) => (
                <span key={g} className={`mc-pcard__game mc-pcard__game--${g}`}>
                  <GameIcon game={g} aria-hidden="true" />
                  <span className="mc-sr-only">{GAMES[g].name}:</span>
                  <strong>{formatInteger(games.find((x) => x.game === g)?.played ?? 0)}</strong>
                  <span className="mc-pcard__gamename" aria-hidden="true">{GAMES[g].name}</span>
                </span>
              ))}
            </span>
            <span className="mc-pcard__last">Last played {formatMediumDate(last)}</span>
          </span>
        </span>
      </span>
    </Link>
  );
}

function PlayerProfile({ slug, directory }: { slug: string; directory?: PlayerDirectory }): JSX.Element {
  const { today } = useDashboard();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const game = parseGame(params);
  const span = windowEnding(today, PLAYER_WINDOW_DAYS);
  // All-time ranks by the visitor's ranking method (D125), whatever the Leaderboards' period.
  const [ranking] = useRanking();

  const boards = {
    maptap: useGamesQuery<Leaderboard>(paths.leaderboard("maptap", ALL_TIME, ranking)),
    geohistory: useGamesQuery<Leaderboard>(paths.leaderboard("geohistory", ALL_TIME, ranking)),
    tradle: useGamesQuery<Leaderboard>(paths.leaderboard("tradle", ALL_TIME, ranking)),
  };
  const history = useGamesQuery<History>(paths.history(game, slug, span));
  // Every game's all-time records: the personal bests use all three, the Records panel the chosen game's.
  const allRecords = {
    maptap: useGamesQuery<Records>(paths.records("maptap", ALL_TIME, slug)),
    geohistory: useGamesQuery<Records>(paths.records("geohistory", ALL_TIME, slug)),
    tradle: useGamesQuery<Records>(paths.records("tradle", ALL_TIME, slug)),
  };
  const records = allRecords[game];
  const rounds = useGamesQuery<Breakdown>(game === "tradle" ? null : paths.rounds(game, ALL_TIME, slug));
  // Every public player's lifetime medals in one answer (D121), shared while switching players.
  const medals = useGamesQuery<MedalTable>(paths.medals());

  const known = directory?.players.find((p) => p.player.slug === slug);
  const name = known?.player.name ?? (history.status === "success" ? history.data.player.name : undefined);
  // Days before anyone's earliest public result are unknown on the calendars, not missed days.
  const collectedFrom = directory ? collectionStart(directory, game) : undefined;
  const lastYear = `Last 365 days · ${formatRange(span.from, span.to)}`;

  if (history.status === "error" && directory && !known) {
    return (
      <div className="flex flex-col gap-[var(--mc-gap)]">
        <BackToPlayers />
        <ViewHeader title="Players" />
        <Panel title="Player not found">
          <ErrorState error={history.error} />
          <Link className="mc-link" to="/memorycard/players">See all public players</Link>
        </Panel>
      </div>
    );
  }

  return (
    <div className="flex flex-col gap-[var(--mc-gap)]">
      <div className="flex flex-col gap-3">
        <BackToPlayers />
        <div className="flex flex-wrap items-end justify-between gap-x-6 gap-y-3">
          <h2 className="mc-display mc-profile__name m-0">{name ?? "Player"}</h2>
          <label className="flex min-w-0 max-w-full flex-col gap-1">
            <span className="mc-label">Switch player</span>
            <select className="mc-input min-w-40 max-w-full" value={slug}
              onChange={(e) => navigate(routes.player(e.target.value, game))}>
              {!known && <option value={slug}>{name ?? slug}</option>}
              {directory?.players.map(({ player }) => (
                <option key={player.slug} value={player.slug}>{player.name}</option>
              ))}
            </select>
          </label>
        </div>
      </div>

      <section className="flex flex-col gap-3" aria-labelledby="mc-bests-title">
        <h3 className="mc-subhead" id="mc-bests-title">Personal bests</h3>
        <PersonalBests slug={slug} records={allRecords} boards={boards} />
      </section>

      <MedalChest query={medals} slug={slug} />

      <section className="flex flex-col gap-3" aria-labelledby="mc-summary-title">
        <h3 className="mc-subhead" id="mc-summary-title">All-time summary</h3>
        {/* One full-width card per game, one under another (D103), as the Overview's Daily results. */}
        <div className="mc-summary">
          {GAME_SLUGS.map((g) => (
            <Panel key={g} title={GAMES[g].name} icon={<GameIcon game={g} />} game={g} headingLevel={3} className="mc-panel--summary mc-panel--tint">
              <Query query={boards[g]} rows={4}>
                {(b) => <GameCard board={b} slug={slug} game={g} />}
              </Query>
            </Panel>
          ))}
        </div>
      </section>

      <section className="mc-breakdown flex flex-col gap-[var(--mc-gap-lg)]" aria-labelledby="mc-breakdown-title">
        <div className="flex flex-col gap-4">
          <h3 className="mc-subhead mc-subhead--major mc-display" id="mc-breakdown-title">Game breakdown</h3>
          <GameNav game={game} labelledBy="mc-breakdown-title" />
        </div>

        <div className="grid gap-[var(--mc-gap)] xl:grid-cols-[1.4fr_1fr]">
          <Panel title={`${GAMES[game].name} history`} icon={<ChartIcon />} period={lastYear}
            footer={GAMES[game].scale}>
            <Query query={history} rows={6} isEmpty={(h) => h.points.length === 0} empty={`No ${GAMES[game].name} results in the last year.`}>
              {(h) => <HistoryChart history={h} game={game} />}
            </Query>
          </Panel>
          <Panel title="Records" icon={<StarIcon />} period="All time"
            footer="Ranks and margins are against every public player on the day.">
            <Query query={records} rows={6}>
              {(r) => <RecordsList records={r} game={game} showPlayer={false} />}
            </Query>
          </Panel>
        </div>

        <div className="grid gap-[var(--mc-gap)] xl:grid-cols-2">
          <Panel title="Participation" icon={<GameIcon game={game} />} period={lastYear}>
            <Query query={history} rows={4}>
              {(h) => <PlayerCalendar history={h} game={game} from={span.from!} to={span.to!} kind="participation" collectedFrom={collectedFrom} />}
            </Query>
          </Panel>
          <Panel title="Performance calendar" icon={<GameIcon game={game} />} period={lastYear}>
            <Query query={history} rows={4}>
              {(h) => <PlayerCalendar history={h} game={game} from={span.from!} to={span.to!} kind="performance" collectedFrom={collectedFrom} />}
            </Query>
          </Panel>
        </div>

        <Panel game={game} title={game === "maptap" ? "MapTap round averages" : game === "geohistory" ? "GeoHistory round breakdown" : "Tradle guesses"}
          icon={<GameIcon game={game} />} period="All time"
          flush={game !== "tradle"}
          footer={ROUNDS_NOTES[game]}>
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
                  <PlayerGeoRoundsTable rounds={b.geohistory.rounds} results={b.results} name={name ?? "This player"} />
                ) : (
                  <Loading />
                )
              }
            </Query>
          )}
        </Panel>
      </section>
    </div>
  );
}

/** The round panel's footnote, per game. */
const ROUNDS_NOTES: Record<string, string | undefined> = {
  maptap: "Average round scores out of 100, coloured on the Overview heatmap's fixed bands; perfect rounds score exactly 100. Weighted loss = (100 − score) × the round's weight.",
  geohistory: "Share of each round's results in each tier, from the symbol shared for that round. Shares don't include round scores, so there are no round averages.",
};

function BackToPlayers(): JSX.Element {
  return (
    <Link className="mc-back" to="/memorycard/players">
      <span aria-hidden="true">◀</span> All players
    </Link>
  );
}
