package com.jake.api.gamestats;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.jake.api.model.games.Game;
import com.jake.api.model.games.PuzzleId;
import com.jake.api.model.games.PuzzleKind;
import com.jake.api.repo.games.GameCatalogRepository;
import com.jake.api.repo.games.GameStatsRepository;

/**
 * The single source of games statistics (design §2): the public website ({@link PlayerView#PUBLIC})
 * and the Discord recaps and owner views ({@link PlayerView#ALL}). It reads counted results for
 * the view's population and hands them to {@link StatsCalculator}; everything is computed on read,
 * so edits, deletions, exclusions and consent changes show up at once. "Today" is a parameter.
 */
@Service
@Transactional(readOnly = true)
public class GameStatsService {

    private static final Pattern NUMBER = Pattern.compile("[1-9]\\d{0,5}");

    /** A catalog entry: what the dashboard needs to label a game. {@code latestPuzzle} is null with no results. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CatalogGame(String slug, String name, String puzzleKind, String metric, boolean higherIsBetter,
                              Integer maxScore, Integer maxAttempts, GameStatsRepository.LatestPuzzle latestPuzzle) {
    }

    public record Catalog(List<CatalogGame> games, String reportingZone) {
    }

    /** Every game's board for one puzzle date, in catalog order; games without results are left out. */
    public record Daily<P>(LocalDate date, List<Stats.Board<P>> boards) {
    }

    private final GameCatalogRepository catalog;
    private final GameStatsRepository stats;
    private final Stats.EligibilityRule eligibility;

    public GameStatsService(GameCatalogRepository catalog, GameStatsRepository stats,
                            Stats.EligibilityRule eligibility) {
        this.catalog = catalog;
        this.stats = stats;
        this.eligibility = eligibility;
    }

    // --- Catalog -----------------------------------------------------------------------------

    public Catalog catalog(Population population) {
        List<CatalogGame> games = listed().stream().map(game -> new CatalogGame(game.slug(), game.displayName(),
                code(game.puzzleKind()), code(game.primaryMetric()), game.higherIsBetter(), game.maxScore(),
                game.maxAttempts(), stats.findLatestPuzzle(game.slug(), population).orElse(null))).toList();
        return new Catalog(games, GamesTime.REPORTING_ZONE.getId());
    }

    /** An active game the statistics support, or 404 {@code game_not_found}. */
    public Game game(String slug) {
        return catalog.findBySlug(slug).filter(GameStatsService::supported)
                .orElseThrow(() -> StatsException.notFound("game_not_found"));
    }

    private List<Game> listed() {
        return catalog.findAll().stream().filter(GameStatsService::supported).toList();
    }

    private static boolean supported(Game game) {
        return game.active() && game.puzzleKind() != PuzzleKind.CHALLENGE;
    }

    // --- Boards ------------------------------------------------------------------------------

    public <P> Daily<P> daily(LocalDate date, PlayerView<P> view) {
        Map<String, List<StatsRow<P>>> byGame = new LinkedHashMap<>();
        for (GameStatsRepository.Row row : stats.findByDate(date, view.population())) {
            byGame.computeIfAbsent(row.result().game(), g -> new ArrayList<>()).add(statsRow(row, view));
        }
        List<Stats.Board<P>> boards = new ArrayList<>();
        for (Game game : listed()) {
            List<StatsRow<P>> rows = byGame.get(game.slug());
            if (rows != null) {
                boards.addAll(calculator(game, view).boards(rows));
            }
        }
        return new Daily<>(date, boards);
    }

    /** One puzzle's board; {@code key} is the puzzle key or {@code latest}. 404 when it has no results. */
    public <P> Stats.Board<P> board(Game game, String key, PlayerView<P> view) {
        String puzzleKey = "latest".equals(key)
                ? stats.findLatestPuzzle(game.slug(), view.population())
                        .orElseThrow(() -> StatsException.notFound("puzzle_not_found")).puzzleKey()
                : puzzleKey(game, key);
        List<StatsRow<P>> rows = rows(stats.findByPuzzle(game.slug(), puzzleKey, view.population()), view);
        if (rows.isEmpty()) {
            throw StatsException.notFound("puzzle_not_found");
        }
        return calculator(game, view).board(rows);
    }

    /** The canonical key of a puzzle written as a date or a number, according to the game's kind. */
    static String puzzleKey(Game game, String key) {
        if (game.puzzleKind() == PuzzleKind.NUMBER) {
            if (key == null || !NUMBER.matcher(key).matches()) {
                throw StatsException.badRequest("invalid_puzzle");
            }
            return PuzzleId.ofNumber(Integer.parseInt(key)).key();
        }
        try {
            return PuzzleId.ofDate(DateRange.date(key)).key();
        } catch (StatsException | IllegalArgumentException e) {
            throw StatsException.badRequest("invalid_puzzle");
        }
    }

    // --- Ranges ------------------------------------------------------------------------------

    public <P> Stats.PuzzleList<P> puzzles(Game game, DateRange range, PlayerView<P> view) {
        return calculator(game, view).puzzles(rangeRows(game, range, view), range.from(), range.to());
    }

    /** A game's leaderboard for the range, its eligible players ranked by {@code ranking} (D125). */
    public <P> Stats.Leaderboard<P> leaderboard(Game game, DateRange range, LocalDate today, PlayerView<P> view,
                                                Ranking ranking) {
        List<StatsRow<P>> all = rangeRows(game, DateRange.ALL_TIME, view);
        List<StatsRow<P>> inRange = range.isAllTime() ? all : rangeRows(game, range, view);
        return calculator(game, view).leaderboard(inRange, all, today, range.from(), range.to(), ranking);
    }

    public <P> Stats.Breakdown<P> breakdown(Game game, DateRange range, PlayerView<P> view) {
        return calculator(game, view).breakdown(rangeRows(game, range, view), range.from(), range.to());
    }

    /**
     * The public breakdown, or with {@code playerSlug} one public player's own rounds, symbols or
     * guesses. An unknown and a hidden slug are the same 404.
     */
    public Stats.Breakdown<PlayerView.PublicPlayer> publicBreakdown(Game game, DateRange range, String playerSlug) {
        PlayerView<PlayerView.PublicPlayer> view = PlayerView.PUBLIC;
        if (playerSlug == null) {
            return breakdown(game, range, view);
        }
        PlayerRef player = publicPlayer(playerSlug);
        List<StatsRow<PlayerView.PublicPlayer>> mine = rangeRows(game, range, view).stream()
                .filter(row -> row.playerId() == player.playerId()).toList();
        return calculator(game, view).breakdown(mine, range.from(), range.to());
    }

    /**
     * Records: the best results and biggest margins of the public population, or with
     * {@code playerSlug} that player's own, ranked among everyone first.
     */
    public Stats.Records<PlayerView.PublicPlayer> publicRecords(Game game, DateRange range, String playerSlug) {
        PlayerView<PlayerView.PublicPlayer> view = PlayerView.PUBLIC;
        PlayerRef player = playerSlug == null ? null : publicPlayer(playerSlug);
        return calculator(game, view).records(rangeRows(game, range, view),
                player == null ? null : player.playerId(), player == null ? null : view.map().apply(player),
                range.from(), range.to());
    }

    /**
     * One public player's history. An unknown slug and a hidden player's slug are the same 404:
     * the public API never reveals that a hidden player exists.
     */
    public Stats.History<PlayerView.PublicPlayer> publicHistory(Game game, String playerSlug, DateRange range) {
        PlayerView<PlayerView.PublicPlayer> view = PlayerView.PUBLIC;
        List<GameStatsRepository.Row> rows = stats.findByGame(game.slug(), view.population(), range.from(), range.to());
        Optional<GameStatsRepository.Row> mine = rows.stream()
                .filter(row -> playerSlug.equals(row.player().publicSlug())).findFirst();
        if (mine.isEmpty()) {
            PlayerView.PublicPlayer player = view.map().apply(publicPlayer(playerSlug));
            return new Stats.History<>(game.slug(), player, range.from(), range.to(), StatsCalculator.ROLLING_WINDOW,
                    List.of());
        }
        GameStatsRepository.Row row = mine.get();
        return calculator(game, view).history(rows(rows, view), row.player().playerId(),
                view.map().apply(row.player()), range.from(), range.to());
    }

    /** A public player by slug, or 404 {@code player_not_found} (also for a hidden player). */
    private PlayerRef publicPlayer(String slug) {
        return stats.findPublicPlayer(slug).filter(PlayerRef::isPublic)
                .orElseThrow(() -> StatsException.notFound("player_not_found"));
    }

    // --- Players -----------------------------------------------------------------------------

    /**
     * Every player of the view with at least one counted result in a listed game, in the view's
     * player order, with their games in catalog order.
     */
    public <P> Stats.PlayerDirectory<P> players(PlayerView<P> view) {
        Map<Long, P> players = new LinkedHashMap<>();
        Map<Long, List<Stats.PlayerGame>> games = new LinkedHashMap<>();
        for (Game game : listed()) {
            for (StatsCalculator.Participation<P> p : calculator(game, view).participation(
                    rangeRows(game, DateRange.ALL_TIME, view))) {
                players.putIfAbsent(p.playerId(), p.player());
                games.computeIfAbsent(p.playerId(), id -> new ArrayList<>()).add(p.game());
            }
        }
        List<Long> order = new ArrayList<>(players.keySet());
        order.sort(java.util.Comparator.<Long, P>comparing(players::get, view.order())
                .thenComparing(java.util.Comparator.naturalOrder()));
        return new Stats.PlayerDirectory<>(order.stream()
                .map(id -> new Stats.DirectoryPlayer<>(players.get(id), List.copyOf(games.get(id)))).toList());
    }

    // --- Medals (D121) ----------------------------------------------------------------------

    /**
     * The medals' input for a view: every win of every listed game, all time, from the same
     * ranking as the boards, and every player with at least one counted result (in the view's
     * player order, then by internal ID). {@code games}: how many games are listed.
     */
    public record MedalInput<P>(Map<Long, P> players, List<Medals.Win<P>> wins, int games) {
    }

    public <P> MedalInput<P> medalInput(PlayerView<P> view) {
        Map<Long, P> players = new java.util.HashMap<>();
        List<Medals.Win<P>> wins = new ArrayList<>();
        List<Game> games = listed();
        for (Game game : games) {
            List<StatsRow<P>> rows = rangeRows(game, DateRange.ALL_TIME, view);
            rows.forEach(row -> players.putIfAbsent(row.playerId(), row.player()));
            wins.addAll(calculator(game, view).wins(rows));
        }
        List<Long> order = new ArrayList<>(players.keySet());
        order.sort(java.util.Comparator.<Long, P>comparing(players::get, view.order())
                .thenComparing(java.util.Comparator.naturalOrder()));
        Map<Long, P> ordered = new LinkedHashMap<>();
        order.forEach(id -> ordered.put(id, players.get(id)));
        return new MedalInput<>(ordered, wins, games.size());
    }

    /**
     * Every public player's lifetime medal counts (the profiles' Medal Chest), from
     * {@link Medals#ELIGIBLE_FROM} like the recap's (D122).
     */
    public Stats.MedalTable<PlayerView.PublicPlayer> publicMedals() {
        return publicMedals(Medals.ELIGIBLE_FROM);
    }

    /**
     * {@link #publicMedals()} as if medals counted from {@code eligibleFrom}. Only the synthetic
     * dev preview's recorder passes another date (its league predates the cutoff); no endpoint
     * does.
     */
    public Stats.MedalTable<PlayerView.PublicPlayer> publicMedals(LocalDate eligibleFrom) {
        MedalInput<PlayerView.PublicPlayer> input = medalInput(PlayerView.PUBLIC);
        List<Stats.MedalInfo> medals = Medals.ALL.stream().map(m -> new Stats.MedalInfo(m.key(), m.name(),
                m.kind().code(), m.threshold(), m.achievable(input.games()))).toList();
        return new Stats.MedalTable<>(medals,
                Medals.counts(input.players(), Medals.awards(input.wins(), eligibleFrom)));
    }

    // --- Helpers -----------------------------------------------------------------------------

    private <P> List<StatsRow<P>> rangeRows(Game game, DateRange range, PlayerView<P> view) {
        return rows(stats.findByGame(game.slug(), view.population(), range.from(), range.to()), view);
    }

    private static <P> List<StatsRow<P>> rows(List<GameStatsRepository.Row> rows, PlayerView<P> view) {
        return rows.stream().map(row -> statsRow(row, view)).toList();
    }

    private static <P> StatsRow<P> statsRow(GameStatsRepository.Row row, PlayerView<P> view) {
        if (view.population() == Population.PUBLIC && !row.player().isPublic()) {
            // The SQL already filters; this keeps a hidden player out even if a query regresses.
            throw new IllegalStateException("A hidden player's result reached a public view");
        }
        return new StatsRow<>(row.player().playerId(), view.map().apply(row.player()), row.result().puzzle(),
                row.result().puzzleDate(), row.result().metric(), row.result().details());
    }

    private <P> StatsCalculator<P> calculator(Game game, PlayerView<P> view) {
        return new StatsCalculator<>(game, view.order(), eligibility);
    }

    private static String code(Enum<?> value) {
        return value.name().toLowerCase(java.util.Locale.ROOT);
    }
}
