// The Overview's day-specific pieces: the date stepper, the section headings, the Daily winners
// (featured achievement cards, D103) and one results card per game (D92): the winner showcase (on
// the full arcade cabinet since D104), the group's figures and the standings of everyone who played.
// Games are never totalled or ranked against each other.
import { useId, useRef, useState, type JSX, type ReactNode } from "react";
import { Link } from "react-router-dom";
import { addDays } from "../../../lib/memorycard/ranges";
import { formatDecimal, formatInteger, formatLongDate, formatPercent, formatResult } from "../../../lib/memorycard/format";
import { GAME_SLUGS, GAMES } from "../../../lib/memorycard/games";
import { routes } from "../../../lib/memorycard/routes";
import { headlineSize, longestWord, resultUnit, winnerContext } from "../../../lib/memorycard/achievements";
import { screenNames } from "../../../lib/memorycard/arcade";
import { boardsByGame, winnerSummary, type WinnerSummary } from "../../../lib/memorycard/transform";
import type { Board, BoardEntry, Daily, GameSlug } from "../../../lib/memorycard/types";
import { ArcadeCabinet, ArcadeLabel, ArcadeNames, ArcadeNote, ArcadePodium, ArcadeResult } from "../ui/ArcadeCabinet";
import { CrtContext, CrtNames, CrtNote, CrtResult } from "../ui/CrtScreen";
import { FeatureCard } from "../ui/FeatureCard";
import { CalendarIcon, ChevronDown, ChevronLeft, ChevronRight, TrophyIcon } from "../ui/icons";
import { useFadeOnScroll, useFirstScreenTop, useWinnersLayout } from "../useFirstScreen";
import { Inset } from "../ui/Inset";

// --- Date stepper ---------------------------------------------------------------------------

interface DateStepperProps {
  date: string;
  max: string;
  onChange: (date: string) => void;
}

export function DateStepper({ date, max, onChange }: DateStepperProps): JSX.Element {
  const inputId = useId();
  const previous = addDays(date, -1);
  const next = addDays(date, 1);
  return (
    <div className="mc-stepper" role="group" aria-label="Puzzle date">
      <button type="button" className="mc-stepper__button" onClick={() => onChange(previous)}
        aria-label={`Previous day, ${formatLongDate(previous)}`}>
        <ChevronLeft />
      </button>
      <div className="mc-stepper__date">
        <label htmlFor={inputId} className="mc-sr-only">
          Choose a puzzle date
        </label>
        <span className="whitespace-nowrap text-[length:var(--mc-date-size-phone)] sm:text-[length:var(--mc-date-size)]" aria-live="polite">
          {formatLongDate(date)}
        </span>
        {/* Phones only (D128): says the date opens a picker, now that the bar has no fill. */}
        <CalendarIcon className="mc-stepper__cal" />
        <input
          id={inputId}
          type="date"
          value={date}
          max={max}
          onChange={(e) => {
            const value = e.target.value;
            if (value && value <= max) onChange(value);
          }}
        />
      </div>
      <button type="button" className="mc-stepper__button" onClick={() => onChange(next)}
        disabled={next > max} aria-label={`Next day, ${formatLongDate(next)}`}>
        <ChevronRight />
      </button>
    </div>
  );
}

// --- Section headings ------------------------------------------------------------------------

/**
 * A section's heading (D92: Daily winners, Daily results, Historical stats): an icon, the title in
 * the display face, a hairline, and optional controls on the same row (below it under 1,024 px).
 */
export function SectionHead({ id, icon, title, controls }: {
  id: string;
  icon?: ReactNode;
  title: string;
  controls?: ReactNode;
}): JSX.Element {
  return (
    <div className="mc-section__head">
      {/* Focusable from script only: the phones' "Daily results" affordance moves focus here. */}
      <h2 className="mc-section__title mc-display" id={id} tabIndex={-1}>
        {icon}
        {title}
      </h2>
      <span className="mc-section__rule" aria-hidden="true" />
      {controls && <div className="mc-section__controls">{controls}</div>}
    </div>
  );
}

// --- Daily winners ----------------------------------------------------------------------------

/**
 * One game's featured winner card (D103): the winning result on an arcade display's screen
 * (D104; the neutral screen from 640 px), with the winner(s), linked to their profiles, on the
 * screen; then the margin or tie with the player count. Since D109 the names lead, larger than
 * the result (in cream); since D117 in phosphor green. On phones (D117) the wide CRT screen holds
 * the game's chip, the winners and the result beside the trophy (the compact cards); where the
 * phone is tall enough (D132, D133) it holds it all, stacked and centred: the game's name, the
 * winners, the result beside a small trophy, and the context line (memorycard.css, .mc-winners;
 * useWinnersLayout chooses). Solo puzzles, days without a winner and games nobody played say so.
 */
function WinnerCard({ game, board, summary }: { game: GameSlug; board: Board | undefined; summary: WinnerSummary | undefined }): JSX.Element {
  if (!summary) {
    return <FeatureCard game={game} wide="screen" trophy muted screen={() => <ArcadeNote>Loading…</ArcadeNote>} crt={<CrtNote>Loading…</CrtNote>} />;
  }
  if (summary.kind === "winners" || summary.kind === "solo") {
    const players = summary.kind === "winners" ? summary.players : [summary.player];
    const names = players.map((p) => p.name).join(" & ");
    const result = summary.result;
    return (
      <FeatureCard game={game} wide="screen" trophy context={winnerContext(board, summary)}
        crt={
          <>
            <CrtNames game={game} players={players} />
            <CrtResult value={formatResult(result)} unit={resultUnit(result, true)} unitLong={resultUnit(result)} trophy={summary.kind === "winners"} />
            <CrtContext parts={winnerContext(board, summary)} />
          </>
        }
        screen={(variant) => {
          const size = screenNames(names, variant);
          const figure = <ArcadeResult value={formatResult(result)} unit={resultUnit(result, variant === "compact")} />;
          // From 640 px a win puts the trophy beside the result, inside the screen (D106).
          return (
            <>
              {size && <ArcadeNames game={game} players={players} size={size} />}
              {variant === "screen" && summary.kind === "winners" ? <ArcadePodium>{figure}</ArcadePodium> : figure}
            </>
          );
        }}
        headlineSize={headlineSize(names)}
        headlineWord={longestWord(names)}
        headline={(variant) => screenNames(names, variant) ? undefined : players.map((player, i) => (
          <span key={player.slug} className="mc-feat__who">
            {i > 0 && <span className="mc-feat__amp"> &amp; </span>}
            <Link className="mc-feat__name" to={routes.player(player.slug, game)}>{player.name}</Link>
          </span>
        ))} />
    );
  }
  return (
    <FeatureCard game={game} wide="screen" trophy muted context={winnerContext(board, summary)}
      screen={() => <ArcadeNote>{summary.kind === "no-winner" ? summary.reason : "No results"}</ArcadeNote>}
      crt={
        <>
          <CrtNote>{summary.kind === "no-winner" ? summary.reason : "No results"}</CrtNote>
          <CrtContext parts={winnerContext(board, summary)} />
        </>
      } />
  );
}

/**
 * The Daily winners (D88; featured achievement cards since D103): the Overview's lead, a heading
 * with the date controls, then one card per game with the winner and the winning result, so all
 * three winners show before the game-by-game results. On phones (D134) the heading shows centred
 * at the top of the winners (inside the shared panel when stacked), under the date controls: a
 * visual copy, hidden from assistive technology, while the section's real heading (still first,
 * still labelling the section) is visually hidden there.
 */
export function WinnersStrip({ daily, controls, next }: {
  daily: Daily | undefined;
  controls: ReactNode;
  /** The section after this one (its heading's id and title), for the phones' scroll affordance. */
  next: { headingId: string; title: string };
}): JSX.Element {
  const boards = daily ? boardsByGame(daily) : {};
  const ref = useRef<HTMLElement>(null);
  const more = useRef<HTMLButtonElement>(null);
  useFirstScreenTop(ref);
  useWinnersLayout(ref, daily);
  useFadeOnScroll(more);
  // Phones (D129): to the next section, below the sticky navigation (the page's scroll padding);
  // at once with reduced motion. Focus follows, so the keyboard carries on from its heading.
  const goNext = () => {
    const heading = document.getElementById(next.headingId);
    const section = heading?.closest("section");
    if (!heading || !section) return;
    const reduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    heading.focus({ preventScroll: true });
    section.scrollIntoView({ behavior: reduced ? "auto" : "smooth", block: "start" });
  };
  return (
    <section ref={ref} className="mc-section mc-winners" aria-labelledby="mc-winners-title">
      <SectionHead id="mc-winners-title" icon={<TrophyIcon className="mc-section__icon" />} title="Daily winners" controls={controls} />
      {/* On phones (D131) one shared panel, the Medal Chest's frame and gold-tinted ground, holds
          the three winners as rows; from 640 px these wrappers have no box (display: contents). */}
      <div className="mc-winners__panel">
        <div className="mc-winners__frame">
          <div className="mc-winners__body">
            <p className="mc-winners__title" aria-hidden="true">Daily winners</p>
            <ul className="mc-feats">
              {GAME_SLUGS.map((game) => (
                <WinnerCard key={game} game={game} board={boards[game]} summary={daily ? winnerSummary(boards[game]) : undefined} />
              ))}
            </ul>
          </div>
        </div>
      </div>
      {/* Phones only (D129, D131): the first screen is the day's scoreboard, closed by a quiet
          pointer to what follows, faded out as the page scrolls. Hidden from 640 px. */}
      <button ref={more} type="button" className="mc-winners__more" onClick={goNext}>
        <span>
          <span className="mc-sr-only">Go to </span>
          {next.title}
        </span>
        <ChevronDown className="mc-winners__more-icon" />
      </button>
    </section>
  );
}

// --- Game results ---------------------------------------------------------------------------

/** A Tradle guess grid as shared (emoji rows), with its length for screen readers. */
function TradleGrid({ entry }: { entry: BoardEntry }): JSX.Element {
  const grid = entry.details.grid;
  if (!grid || grid.length === 0) return <p className="m-0 text-sm opacity-75">No grid recorded.</p>;
  return (
    <pre className="mc-grid" aria-label={`${entry.player.name}: ${grid.length} ${grid.length === 1 ? "guess" : "guesses"}`}>
      {grid.join("\n")}
    </pre>
  );
}

/** A disclosure of Tradle guess grids (Tradle only: the heatmaps under MapTap and GeoHistory
 * already show every player's rounds). */
function GridToggle({ entries, label }: { entries: BoardEntry[]; label: string }): JSX.Element {
  const [open, setOpen] = useState(false);
  const id = useId();
  return (
    <>
      <button type="button" className="mc-showcase__toggle" aria-expanded={open} aria-controls={id} onClick={() => setOpen(!open)}>
        {open ? "Hide" : "Show"} {label}
      </button>
      <div id={id} hidden={!open} className="mc-showcase__grids">
        {open &&
          entries.map((entry) => (
            <div key={entry.player.slug}>
              {entries.length > 1 && <p className="mc-showcase__grid-name">{entry.player.name}</p>}
              <TradleGrid entry={entry} />
            </div>
          ))}
      </div>
    </>
  );
}

/**
 * The day's winner(s) of one game on the full arcade cabinet (D104): a small label, the names
 * (linked to their profiles) and the result over its unit on the screen, or why nobody won.
 * Names too long for the screen (long names, three or more joint winners) go under the cabinet.
 */
function Showcase({ game, summary, featured }: { game: GameSlug; summary: WinnerSummary; featured: BoardEntry[] }): JSX.Element {
  if (featured.length === 0) {
    return (
      <div className="mc-showcase mc-showcase--none">
        <ArcadeCabinet game={game} className="mc-showcase__cabinet">
          <ArcadeNote>{summary.kind === "no-winner" ? summary.reason : "No results"}</ArcadeNote>
        </ArcadeCabinet>
      </div>
    );
  }
  const tied = featured.length > 1;
  const players = featured.map((e) => e.player);
  // "High score" only for a won day: a solo puzzle isn't a win (and may be an unsolved Tradle).
  const label = summary.kind === "solo" ? "Only player" : tied ? (featured.length > 2 ? `${featured.length}-way tie` : "Tied high score") : "High score";
  const size = screenNames(players.map((p) => p.name).join(" & "), "full");
  return (
    <div className="mc-showcase">
      <ArcadeCabinet game={game} className="mc-showcase__cabinet">
        <ArcadeLabel>{label}</ArcadeLabel>
        {size && <ArcadeNames game={game} players={players} size={size} />}
        <ArcadeResult value={formatResult(featured[0])} unit={resultUnit(featured[0])} />
      </ArcadeCabinet>
      {!size && (
        <p className="mc-showcase__names">
          {players.map((player, i) => (
            <span key={player.slug}>
              {i > 0 && <span className="mc-showcase__amp"> &amp; </span>}
              <Link className="mc-showcase__name" to={routes.player(player.slug, game)}>
                {player.name}
              </Link>
            </span>
          ))}
        </p>
      )}
      {game === "tradle" && <GridToggle entries={featured} label={tied ? "their guesses" : "guesses"} />}
    </div>
  );
}

/**
 * Everyone who played, winners included (D126), in the game's daily rank order (tied ranks shared,
 * as the API ranks them); each winner of a competitive puzzle has a small gold trophy, as in the
 * round heatmaps. Solo and unsolved results have no winner, so no trophy.
 */
function Standings({ game, entries }: { game: GameSlug; entries: BoardEntry[] }): JSX.Element | null {
  const [open, setOpen] = useState<string | null>(null);
  if (entries.length === 0) return null;
  const tradle = game === "tradle";
  return (
    <div className="mc-standings">
      <h4 className="mc-standings__head">Standings</h4>
      <table className="mc-standings__table">
        <caption className="mc-sr-only">{GAMES[game].name}: every player by daily rank</caption>
        <thead className="mc-sr-only">
          <tr>
            <th scope="col">Rank</th>
            <th scope="col">Player</th>
            <th scope="col">{tradle ? "Guesses" : "Score"}</th>
          </tr>
        </thead>
        <tbody>
          {entries.map((entry) => {
            const expanded = open === entry.player.slug;
            return (
              <StandingRow key={entry.player.slug} game={game} entry={entry} expanded={expanded}
                onToggle={tradle ? () => setOpen(expanded ? null : entry.player.slug) : undefined} />
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

function StandingRow({ game, entry, expanded, onToggle }: {
  game: GameSlug;
  entry: BoardEntry;
  expanded: boolean;
  onToggle?: () => void;
}): JSX.Element {
  return (
    <>
      <tr>
        <td className="mc-standings__rank">#{entry.rank}</td>
        <th scope="row" className="mc-standings__player">
          <span className="mc-standings__who">
            {onToggle && (
              <button type="button" className="mc-standings__toggle" aria-expanded={expanded}
                aria-label={`${expanded ? "Hide" : "Show"} ${entry.player.name}'s guesses`} onClick={onToggle}>
                {expanded ? "−" : "+"}
              </button>
            )}
            {entry.winner && (
              <>
                <TrophyIcon className="mc-standings__trophy" />
                <span className="mc-sr-only">Winner: </span>
              </>
            )}
            <Link className="mc-link" to={routes.player(entry.player.slug, game)}>
              {entry.player.name}
            </Link>
          </span>
        </th>
        <td className="mc-standings__result">{formatResult(entry)}</td>
      </tr>
      {expanded && (
        <tr className="mc-standings__details">
          <td colSpan={3}>
            <TradleGrid entry={entry} />
          </td>
        </tr>
      )}
    </>
  );
}

/**
 * The group's figures for one game, under the showcase: the existing per-game metrics as one
 * raised module (D107; D114: each figure over a small muted label, no icons). The label comes
 * first in the markup, so it is read first.
 */
function GroupFigures({ game, board }: { game: GameSlug; board: Board }): JSX.Element {
  const tradle = game === "tradle";
  const figures: Array<{ label: string; value: string; title?: string }> = tradle
    ? [
        { label: "Solved", value: formatPercent(board.group.solveRate) },
        { label: "Players", value: formatInteger(board.participants) },
        ...(board.group.solvedAverage !== undefined
          ? [{ label: "Average guesses", value: formatDecimal(board.group.solvedAverage),
              title: "Average guesses of those who solved it" }]
          : []),
      ]
    : [
        { label: "Average score", value: formatDecimal(board.group.average) },
        { label: "Players", value: formatInteger(board.participants) },
        ...(board.winningMargin === undefined
          ? []
          : board.winningMargin > 0
            ? [{ label: "Won by", value: formatInteger(board.winningMargin),
                title: `Won by ${formatInteger(board.winningMargin)} points` }]
            : [{ label: "Margin", value: "Tied", title: "Tied for first" }]),
      ];
  return (
    <div className="mc-groupfig">
      <h4 className="mc-sr-only">{GAMES[game].name} group statistics</h4>
      <Inset className="mc-groupfig__panel">
        <dl className="mc-groupfig__list">
          {figures.map((f) => (
            <div key={f.label} className="mc-groupfig__item" title={f.title}>
              <dt className="mc-groupfig__label">{f.label}</dt>
              <dd className="mc-groupfig__value">{f.value}</dd>
            </div>
          ))}
        </dl>
      </Inset>
    </div>
  );
}

/**
 * One game's results for the day (D92, D93): the winner showcase (the card's lead), the group's
 * figures, then, where asked, every player's standings in daily rank order: since D126 the winners
 * are listed there too (with a trophy) as well as in the showcase, as the round heatmaps list them.
 * The Overview's MapTap and GeoHistory cards leave the standings out, because their round heatmap
 * lists every player and score in the same order directly beneath.
 */
export function GameResults({ game, board, standings = true }: { game: GameSlug; board: Board; standings?: boolean }): JSX.Element {
  const summary = winnerSummary(board);
  const featured =
    summary.kind === "winners" ? board.entries.filter((e) => e.winner) : summary.kind === "solo" ? [summary.result] : [];
  return (
    <div className="mc-results">
      <Showcase game={game} summary={summary} featured={featured} />
      <GroupFigures game={game} board={board} />
      {standings && <Standings game={game} entries={board.entries} />}
    </div>
  );
}
