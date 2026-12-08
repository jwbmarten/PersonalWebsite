package com.jake.api.gamestats;

import java.time.Clock;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.jake.api.model.games.Game;

/**
 * The public games statistics API (design §9), served at {@code /api/games/**} through Caddy.
 *
 * <ul>
 *   <li><b>Public players only</b> (D7): every response uses {@link PlayerView#PUBLIC}, so hidden
 *       players are removed before any calculation and affect no row or aggregate.</li>
 *   <li><b>No identifiers:</b> players are {@code {slug, name}}; Discord IDs, message IDs,
 *       timestamps, parser data and issues never appear.</li>
 *   <li><b>{@code Cache-Control: no-store}</b> on every response, errors included, so a player's
 *       withdrawal of consent leaves no reusable cached copy.</li>
 *   <li>Dates are puzzle dates; explicit ranges are at most 366 days; omitting both bounds
 *       means all time.</li>
 * </ul>
 */
@RestController
@RequestMapping(path = "/games", produces = MediaType.APPLICATION_JSON_VALUE)
public class PublicGamesController {

    private final GameStatsService stats;
    private final Clock clock;

    public PublicGamesController(GameStatsService stats, Clock clock) {
        this.stats = stats;
        this.clock = clock;
    }

    @GetMapping
    public ResponseEntity<GameStatsService.Catalog> catalog() {
        return ok(stats.catalog(Population.PUBLIC));
    }

    @GetMapping("/daily")
    public ResponseEntity<GameStatsService.Daily<PlayerView.PublicPlayer>> daily(@RequestParam String date) {
        return ok(stats.daily(DateRange.date(date), PlayerView.PUBLIC));
    }

    @GetMapping("/{game}/puzzles")
    public ResponseEntity<Stats.PuzzleList<PlayerView.PublicPlayer>> puzzles(
            @PathVariable String game, @RequestParam(required = false) String from,
            @RequestParam(required = false) String to) {
        return ok(stats.puzzles(stats.game(game), DateRange.parse(from, to), PlayerView.PUBLIC));
    }

    @GetMapping("/{game}/puzzles/{key}")
    public ResponseEntity<Stats.Board<PlayerView.PublicPlayer>> puzzle(@PathVariable String game,
                                                                      @PathVariable String key) {
        return ok(stats.board(stats.game(game), key, PlayerView.PUBLIC));
    }

    /**
     * {@code ranking}: {@code win-rate} or {@code average} (D125); without it, {@link Ranking#API_DEFAULT}
     * (average), as before D125. The response names the ranking it applied.
     */
    @GetMapping("/{game}/leaderboard")
    public ResponseEntity<Stats.Leaderboard<PlayerView.PublicPlayer>> leaderboard(
            @PathVariable String game, @RequestParam(required = false) String from,
            @RequestParam(required = false) String to, @RequestParam(required = false) String ranking) {
        Game known = stats.game(game);
        return ok(stats.leaderboard(known, DateRange.parse(from, to), GamesTime.reportingDate(clock.instant()),
                PlayerView.PUBLIC, Ranking.parse(ranking)));
    }

    @GetMapping("/{game}/players/{player}/history")
    public ResponseEntity<Stats.History<PlayerView.PublicPlayer>> history(
            @PathVariable String game, @PathVariable String player, @RequestParam(required = false) String from,
            @RequestParam(required = false) String to) {
        return ok(stats.publicHistory(stats.game(game), player, DateRange.parse(from, to)));
    }

    /** With {@code player}, that public player's own breakdown (404 {@code player_not_found} otherwise). */
    @GetMapping("/{game}/rounds")
    public ResponseEntity<Stats.Breakdown<PlayerView.PublicPlayer>> rounds(
            @PathVariable String game, @RequestParam(required = false) String from,
            @RequestParam(required = false) String to, @RequestParam(required = false) String player) {
        Game known = stats.game(game);
        return ok(stats.publicBreakdown(known, DateRange.parse(from, to), playerSlug(player)));
    }

    /** Best results and biggest margins; with {@code player}, that player's, ranked among everyone. */
    @GetMapping("/{game}/records")
    public ResponseEntity<Stats.Records<PlayerView.PublicPlayer>> records(
            @PathVariable String game, @RequestParam(required = false) String from,
            @RequestParam(required = false) String to, @RequestParam(required = false) String player) {
        Game known = stats.game(game);
        return ok(stats.publicRecords(known, DateRange.parse(from, to), playerSlug(player)));
    }

    /** Public players with at least one counted result, and the games they have played. */
    @GetMapping("/players")
    public ResponseEntity<Stats.PlayerDirectory<PlayerView.PublicPlayer>> players() {
        return ok(stats.players(PlayerView.PUBLIC));
    }

    /**
     * Every public player's lifetime medal counts and the medal definitions (D121), computed on
     * read from the public boards' winners: hidden players take no part, as everywhere else.
     */
    @GetMapping("/medals")
    public ResponseEntity<Stats.MedalTable<PlayerView.PublicPlayer>> medals() {
        return ok(stats.publicMedals());
    }

    /** An optional player slug; present but blank is a 400 (it can never match a public slug). */
    private static String playerSlug(String player) {
        if (player != null && player.isBlank()) {
            throw StatsException.badRequest("invalid_parameter");
        }
        return player;
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
