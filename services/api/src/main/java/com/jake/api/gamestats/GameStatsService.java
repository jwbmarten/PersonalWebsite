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

    public <P> Stats.Leaderboard<P> leaderboard(Game game, DateRange range, LocalDate today, PlayerView<P> view) {
        List<StatsRow<P>> all = rangeRows(game, DateRange.ALL_TIME, view);
        List<StatsRow<P>> inRange = range.isAllTime() ? all : rangeRows(game, range, view);
        return calculator(game, view).leaderboard(inRange, all, today, range.from(), range.to());
    }

    public <P> Stats.Breakdown<P> breakdown(Game game, DateRange range, PlayerView<P> view) {
        return calculator(game, view).breakdown(rangeRows(game, range, view), range.from(), range.to());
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
            PlayerView.PublicPlayer player = stats.findPublicPlayer(playerSlug).map(view.map())
                    .orElseThrow(() -> StatsException.notFound("player_not_found"));
            return new Stats.History<>(game.slug(), player, range.from(), range.to(), StatsCalculator.ROLLING_WINDOW,
                    List.of());
        }
        GameStatsRepository.Row row = mine.get();
        return calculator(game, view).history(rows(rows, view), row.player().playerId(),
                view.map().apply(row.player()), range.from(), range.to());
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
