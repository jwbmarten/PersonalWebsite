// Players (/memorycard/players and /memorycard/players/:slug?game=): public players only.
//
// The directory is a grid of player cards (a whole card links to the profile). A profile shows
// the player's three all-time game cards, then a "Game breakdown" bar that picks the game for
// everything below it (the cards pick it too; the choice is ?game=), then that game's history,
// records, calendars and round statistics. Panels name their period in a quiet footer.
import type { JSX } from "react";
import { Link, useNavigate, useParams, useSearchParams } from "react-router-dom";
import { formatInteger, formatMediumDate, formatRange } from "../../../lib/memorycard/format";
import { GAME_SLUGS, GAMES } from "../../../lib/memorycard/games";
import { paths } from "../../../lib/memorycard/paths";
import { ALL_TIME, PLAYER_WINDOW_DAYS, windowEnding } from "../../../lib/memorycard/ranges";
import { routes } from "../../../lib/memorycard/routes";
import { collectionStart } from "../../../lib/memorycard/transform";
import type { Breakdown, GameSlug, History, Leaderboard, PlayerDirectory, PlayerGame, Records } from "../../../lib/memorycard/types";
import { parseGame, withParams } from "../../../lib/memorycard/urlState";
import { useDashboard } from "../context";
import { GeoTierBreakdown, HistoryChart, TradleDistribution } from "../panels/Charts";
import { GameCard, PlayerCalendar, RecordsList } from "../panels/PlayerPanels";
import { PlayerRoundsTable } from "../panels/RoundsTables";
import { ChartIcon, GameIcon, StarIcon } from "../ui/icons";
import { Panel } from "../ui/Panel";
import { ErrorState, Loading, Query } from "../ui/StatusState";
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
    <div className="flex flex-col gap-6">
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
  const [params, setParams] = useSearchParams();
  const game = parseGame(params);
  const span = windowEnding(today, PLAYER_WINDOW_DAYS);
  const selectGame = (g: GameSlug) => setParams(withParams(params, { game: g }));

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
  // Days before anyone's first public result are "no data" on the calendars, not missed days.
  const collectedFrom = directory ? collectionStart(directory, game) : undefined;
  const lastYear = `Last 365 days · ${formatRange(span.from, span.to)}`;

  if (history.status === "error" && directory && !known) {
    return (
      <div className="flex flex-col gap-6">
        <BackToPlayers />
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
      <div className="flex flex-col gap-3">
        <BackToPlayers />
        <div className="flex flex-wrap items-end justify-between gap-x-6 gap-y-3">
          <h2 className="mc-display mc-profile__name m-0">{name ?? "Player"}</h2>
          <label className="flex flex-col gap-1">
            <span className="mc-label">Switch player</span>
            <select className="mc-input min-w-40" value={slug}
              onChange={(e) => navigate(routes.player(e.target.value, game))}>
              {!known && <option value={slug}>{name ?? slug}</option>}
              {directory?.players.map(({ player }) => (
                <option key={player.slug} value={player.slug}>{player.name}</option>
              ))}
            </select>
          </label>
        </div>
      </div>

      <section className="flex flex-col gap-3" aria-labelledby="mc-summary-title">
        <h3 className="mc-subhead mc-display" id="mc-summary-title">All-time summary</h3>
        <div className="grid gap-6 lg:grid-cols-3">
          {GAME_SLUGS.map((g) => {
            const q = boards[g];
            const selected = g === game;
            return (
              <Panel key={g} title={GAMES[g].name} icon={<GameIcon game={g} />} headingLevel={3}
                className={`mc-gcard mc-gcard--${g}${selected ? " is-selected" : ""}`} period="All time"
                actions={<span className="mc-gcard__cue mc-display" aria-hidden="true">{selected ? "Showing below ▼" : "View breakdown"}</span>}>
                <Query query={q} rows={4}>
                  {(b) => <GameCard entry={b.players.find((p) => p.player.slug === slug)} game={g} available={b.available} />}
                </Query>
                {/* The whole card selects its game; it stretches over the card. */}
                <button type="button" className="mc-gcard__select" aria-pressed={selected} onClick={() => selectGame(g)}>
                  <span className="mc-sr-only">Show the {GAMES[g].name} breakdown</span>
                </button>
              </Panel>
            );
          })}
        </div>
      </section>

      <section className="mc-breakdown flex flex-col gap-7" aria-labelledby="mc-breakdown-title">
        <div className="flex flex-col gap-4">
          <h3 className="mc-subhead mc-subhead--major mc-display" id="mc-breakdown-title">Game breakdown</h3>
          <nav className={`mc-gamenav mc-gamenav--${game}`} aria-labelledby="mc-breakdown-title">
            <ul className="mc-gamenav__list mc-bevel">
              {GAME_SLUGS.map((g) => (
                <li key={g}>
                  <Link className={`mc-gamenav__link mc-gamenav__link--${g} mc-slant mc-display`}
                    to={{ search: `?${withParams(params, { game: g })}` }} aria-current={g === game ? "true" : undefined}>
                    <GameIcon game={g} className="mc-gamenav__icon" aria-hidden="true" />
                    <span>{GAMES[g].name}</span>
                  </Link>
                </li>
              ))}
            </ul>
          </nav>
        </div>

        <div className="grid gap-6 xl:grid-cols-[1.4fr_1fr]">
          <Panel title={`${GAMES[game].name} history`} icon={<ChartIcon />} period={lastYear}
            footer={GAMES[game].scale}>
            <Query query={history} rows={6} isEmpty={(h) => h.points.length === 0} empty={`No ${GAMES[game].name} results in the last year.`}>
              {(h) => <HistoryChart history={h} game={game} />}
            </Query>
          </Panel>
          <Panel title="Records" icon={<StarIcon />} period="All time"
            footer="Ranks and margins are against every public player on the day.">
            <Query query={records} rows={6}>
              {(r) => <RecordsList records={r} game={game} showPlayer={false} roomy />}
            </Query>
          </Panel>
        </div>

        <div className="grid gap-6 xl:grid-cols-2">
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

        <Panel title={game === "maptap" ? "MapTap rounds" : game === "geohistory" ? "GeoHistory symbols" : "Tradle guesses"}
          icon={<GameIcon game={game} />} period="All time"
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
      </section>
    </div>
  );
}

function BackToPlayers(): JSX.Element {
  return (
    <Link className="mc-back mc-display" to="/memorycard/players">
      <span aria-hidden="true">◀</span> All players
    </Link>
  );
}
