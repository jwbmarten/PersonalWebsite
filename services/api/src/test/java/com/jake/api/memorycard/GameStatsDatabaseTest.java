package com.jake.api.memorycard;

import static com.jake.api.memorycard.IngestFixtures.SCORES_CHANNEL;
import static com.jake.api.memorycard.IngestFixtures.error;
import static com.jake.api.memorycard.IngestFixtures.geoHistory;
import static com.jake.api.memorycard.IngestFixtures.mapTap;
import static com.jake.api.memorycard.IngestFixtures.message;
import static com.jake.api.memorycard.IngestFixtures.tradle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jake.api.gamestats.DateRange;
import com.jake.api.gamestats.GameStatsService;
import com.jake.api.gamestats.PlayerView;
import com.jake.api.gamestats.Ranking;
import com.jake.api.gamestats.Stats;
import com.jake.api.gamestats.StatsException;
import com.jake.api.model.games.Game;

/**
 * The statistics service and the public API against PostgreSQL: only counted results take part,
 * the public population excludes hidden players from every row and aggregate, consent changes
 * apply at once, Tradle dates come from the epoch, and public JSON carries no identifiers.
 * Players and messages have realistic, synthetic snowflake-sized IDs so the ID scan means something.
 */
class GameStatsDatabaseTest extends MemorycardDatabaseTest {

    static final long ALICE = 412_345_678_901_234_501L;
    static final long BOB = 412_345_678_901_234_502L;
    static final long CAROL = 412_345_678_901_234_503L;
    static final LocalDate D1 = LocalDate.of(2026, 3, 1);
    static final LocalDate EPOCH = LocalDate.of(2022, 3, 7);
    /** 17 or more digits: what a Discord snowflake looks like in JSON text. */
    static final Pattern SNOWFLAKE = Pattern.compile("\\d{17,}");
    /** Keys that would reveal identifiers or source metadata. */
    static final Pattern IDENTIFYING_KEY = Pattern.compile(
            "^id$|Id$|Ids$|(?i:discord|message|channel|parser|issue|posted|edited|token|snowflake)");

    @Autowired GameStatsService stats;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    long nextMessage = 912_345_678_901_234_000L;

    @BeforeEach
    void players() {
        // Alice and Carol approved public display; Bob did not (hidden is the default).
        post(ALICE, D1, mapTap(0, D1, 700));
        post(BOB, D1, mapTap(0, D1, 900));
        post(CAROL, D1, mapTap(0, D1, 600));
        admin.updatePlayer(ALICE, new AdminApi.PlayerUpdate(true, "Alice", "alice"));
        admin.updatePlayer(CAROL, new AdminApi.PlayerUpdate(true, "Carol", "carol"));
    }

    long post(long author, LocalDate day, IngestApi.Result... results) {
        long id = ++nextMessage;
        IngestApi.Outcome outcome = put(message(id, author, posted(day), results));
        assertThat(outcome.status()).isIn("created", "updated");
        return id;
    }

    static Instant posted(LocalDate day) {
        return day.atTime(15, 0).toInstant(ZoneOffset.UTC);
    }

    static long tradleNumber(LocalDate date) {
        return ChronoUnit.DAYS.between(EPOCH, date) + 1;
    }

    Game game(String slug) {
        return stats.game(slug);
    }

    Stats.Board<PlayerView.PublicPlayer> publicBoard(String game, String key) {
        return stats.board(game(game), key, PlayerView.PUBLIC);
    }

    // --- Counted results only ------------------------------------------------------------------

    @Test
    void onlyCountedResultsTakePart() {
        LocalDate day = D1.plusDays(1);
        // Superseded: Alice's later submission for the same puzzle wins (D2).
        post(ALICE, day, mapTap(0, day, 500));
        long newer = post(ALICE, day, mapTap(0, day, 950));
        // Deleted: Carol's newer submission is deleted, so her earlier one counts again (R5).
        post(CAROL, day, mapTap(0, day, 610));
        long deleted = post(CAROL, day, mapTap(0, day, 990));
        ingest.recordDeletions(SCORES_CHANNEL, List.of(deleted), posted(day).plusSeconds(60), false);
        // Removed: Bob's result is edited out of its message.
        long bobs = post(BOB, day, mapTap(0, day, 999));
        put(message(bobs, BOB, posted(day), posted(day).plusSeconds(30), List.of(), List.of()));

        assertThat(stats.board(game("maptap"), day.toString(), PlayerView.ALL).entries())
                .extracting(e -> e.player().discordUserId(), Stats.BoardEntry::score)
                .containsExactly(tuple(Long.toString(ALICE), 950), tuple(Long.toString(CAROL), 610));

        // Excluded by the owner (R7): Alice's counted result goes, and her older one counts.
        long resultId = jdbc.queryForObject("SELECT id FROM game_results WHERE discord_message_id = ?", Long.class, newer);
        admin.exclude(resultId, "synthetic exclusion");
        assertThat(publicBoard("maptap", day.toString()).entries()).extracting(Stats.BoardEntry::score)
                .containsExactly(610, 500);
    }

    @Test
    void aRetainedResultStillCounts() {
        LocalDate day = D1.plusDays(1);
        long id = post(ALICE, day, tradle(0, tradleNumber(day), true, 3));
        // A corrupt edit keeps the earlier result (R4) and flags it for review.
        put(message(id, ALICE, posted(day), posted(day).plusSeconds(60), List.of(),
                List.of(error("tradle", 0, "grid_row_count"))));
        assertThat(publicBoard("tradle", Long.toString(tradleNumber(day))).entries())
                .extracting(Stats.BoardEntry::attempts).containsExactly(3);
    }

    // --- Populations ---------------------------------------------------------------------------

    @Test
    void aHiddenPlayerChangesNothingPublic() {
        Stats.Board<PlayerView.PublicPlayer> board = publicBoard("maptap", D1.toString());
        assertThat(board.participants()).isEqualTo(2);
        assertThat(board.entries()).extracting(e -> e.player().name(), Stats.BoardEntry::rank, Stats.BoardEntry::winner)
                .containsExactly(tuple("Alice", 1, true), tuple("Carol", 2, false));
        assertThat(board.winningMargin()).isEqualTo(100);
        assertThat(board.group().average()).isEqualByComparingTo("650.0");

        Stats.Board<PlayerView.InternalPlayer> all = stats.board(game("maptap"), D1.toString(), PlayerView.ALL);
        assertThat(all.participants()).isEqualTo(3);
        assertThat(all.entries().get(0).player().discordUserId()).isEqualTo(Long.toString(BOB));
        assertThat(all.entries().get(0).player().publicName()).isNull();
        assertThat(all.group().average()).isEqualByComparingTo("733.3");
    }

    @Test
    void aPuzzleOnlyHiddenPlayersPlayedDoesNotExistPublicly() {
        LocalDate bobOnly = D1.plusDays(1);
        post(BOB, bobOnly, mapTap(0, bobOnly, 800));

        assertThat(stats.catalog(com.jake.api.gamestats.Population.PUBLIC).games().get(0).latestPuzzle().puzzleKey())
                .isEqualTo(D1.toString());
        assertThat(stats.catalog(com.jake.api.gamestats.Population.ALL).games().get(0).latestPuzzle().puzzleKey())
                .isEqualTo(bobOnly.toString());
        assertThatThrownBy(() -> publicBoard("maptap", bobOnly.toString())).isInstanceOf(StatsException.class);
        assertThat(publicBoard("maptap", "latest").puzzleKey()).isEqualTo(D1.toString());

        Stats.Leaderboard<PlayerView.PublicPlayer> leaderboard = stats.leaderboard(game("maptap"), DateRange.ALL_TIME,
                bobOnly, PlayerView.PUBLIC, Ranking.API_DEFAULT);
        assertThat(leaderboard.available()).isEqualTo(1);
        assertThat(leaderboard.players()).extracting(e -> e.player().slug()).containsExactly("alice", "carol");
        assertThat(stats.leaderboard(game("maptap"), DateRange.ALL_TIME, bobOnly, PlayerView.ALL, Ranking.API_DEFAULT).available())
                .isEqualTo(2);

        // Three participants with Bob, two without: rated for difficulty only internally.
        assertThat(stats.puzzles(game("maptap"), DateRange.ALL_TIME, PlayerView.PUBLIC).puzzles())
                .extracting(Stats.PuzzleSummary::puzzleKey, Stats.PuzzleSummary::difficultyRated)
                .containsExactly(tuple(D1.toString(), false));
        assertThat(stats.puzzles(game("maptap"), DateRange.ALL_TIME, PlayerView.ALL).puzzles())
                .extracting(Stats.PuzzleSummary::difficultyRated).containsExactly(true, false);
    }

    @Test
    void withdrawingConsentHidesAPlayerEverywhereAtOnce() {
        admin.updatePlayer(ALICE, new AdminApi.PlayerUpdate(false, null, null));
        assertThat(publicBoard("maptap", D1.toString()).entries()).extracting(e -> e.player().name())
                .containsExactly("Carol");
        assertThat(stats.leaderboard(game("maptap"), DateRange.ALL_TIME, D1, PlayerView.PUBLIC, Ranking.API_DEFAULT).players())
                .extracting(e -> e.player().name()).containsExactly("Carol");
        assertThatThrownBy(() -> stats.publicHistory(game("maptap"), "alice", DateRange.ALL_TIME))
                .isInstanceOf(StatsException.class).hasMessage("Not found.");
    }

    // --- Tradle dates ----------------------------------------------------------------------------

    @Test
    void tradleDatesAreDerivedFromTheEpoch() {
        long number = tradleNumber(D1);
        post(ALICE, D1, tradle(0, number, true, 4));
        post(CAROL, D1, tradle(0, number, false, 6));

        GameStatsService.Daily<PlayerView.PublicPlayer> daily = stats.daily(D1, PlayerView.PUBLIC);
        assertThat(daily.boards()).extracting(Stats.Board::game, Stats.Board::puzzleKey).containsExactly(
                tuple("maptap", D1.toString()), tuple("tradle", Long.toString(number)));
        assertThat(daily.boards().get(1).puzzleDate()).isEqualTo(D1);
        assertThat(stats.leaderboard(game("tradle"), new DateRange(D1, D1), D1, PlayerView.PUBLIC, Ranking.API_DEFAULT).available())
                .isEqualTo(1);
    }

    @Test
    void withoutAnEpochTradleLeavesDateViewsButKeepsAllTimeStatistics() {
        long number = tradleNumber(D1);
        post(ALICE, D1, tradle(0, number, true, 4));
        jdbc.update("UPDATE games SET puzzle_epoch = NULL, epoch_status = NULL WHERE slug = 'tradle'");
        try {
            assertThat(stats.daily(D1, PlayerView.PUBLIC).boards()).extracting(Stats.Board::game)
                    .containsExactly("maptap");
            assertThat(stats.leaderboard(game("tradle"), new DateRange(D1, D1), D1, PlayerView.PUBLIC, Ranking.API_DEFAULT).available())
                    .isZero();
            Stats.Leaderboard<PlayerView.PublicPlayer> allTime = stats.leaderboard(game("tradle"), DateRange.ALL_TIME,
                    D1, PlayerView.PUBLIC, Ranking.API_DEFAULT);
            assertThat(allTime.available()).isEqualTo(1);
            assertThat(allTime.players().get(0).streak().current()).isNull();
            assertThat(publicBoard("tradle", Long.toString(number)).puzzleDate()).isNull();
        } finally {
            jdbc.update("UPDATE games SET puzzle_epoch = DATE '2022-03-07', epoch_status = 'observed' WHERE slug = 'tradle'");
        }
    }

    // --- Public API ------------------------------------------------------------------------------

    @Test
    void publicResponsesCarryNoIdentifiersAndAreNeverStored() throws Exception {
        LocalDate day = D1.plusDays(1);
        long number = tradleNumber(day);
        post(ALICE, day, mapTap(0, day, 800), geoHistory(1, day, 700), tradle(2, number, true, 2));
        post(CAROL, day, geoHistory(0, day, 650), tradle(1, number, false, 6));
        post(BOB, day, tradle(0, number, true, 1));

        List<String> paths = List.of("/games", "/games/daily?date=" + day, "/games/maptap/puzzles",
                "/games/maptap/puzzles/latest", "/games/tradle/puzzles/" + number, "/games/maptap/leaderboard",
                "/games/tradle/leaderboard?from=" + D1 + "&to=" + day, "/games/maptap/players/alice/history",
                "/games/maptap/rounds", "/games/geohistory/rounds", "/games/tradle/rounds", "/games/players",
                "/games/maptap/records", "/games/tradle/records?from=" + D1 + "&to=" + day,
                "/games/maptap/records?player=alice", "/games/geohistory/rounds?player=alice",
                "/games/maptap/rounds?player=carol", "/games/tradle/rounds?player=carol");
        for (String path : paths) {
            String body = mvc.perform(get(path)).andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(SNOWFLAKE.matcher(body).find()).as(path + " has no snowflake-sized number").isFalse();
            assertThat(body).as(path).doesNotContain("Bob");
            List<String> keys = new ArrayList<>();
            collectKeys(mapper.readTree(body), keys);
            assertThat(keys).as(path + " keys").noneMatch(key -> IDENTIFYING_KEY.matcher(key).find());
        }
        // Bob (hidden) solved Tradle in 1, but publicly Alice wins it.
        mvc.perform(get("/games/tradle/puzzles/" + number))
                .andExpect(jsonPath("$.participants").value(2))
                .andExpect(jsonPath("$.entries[0].player.slug").value("alice"))
                .andExpect(jsonPath("$.entries[0].winner").value(true))
                .andExpect(jsonPath("$.group.solveRate").value(50.0));
    }

    private static void collectKeys(JsonNode node, List<String> keys) {
        if (node.isObject()) {
            for (Iterator<Map.Entry<String, JsonNode>> it = node.fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> field = it.next();
                keys.add(field.getKey());
                collectKeys(field.getValue(), keys);
            }
        } else if (node.isArray()) {
            node.forEach(child -> collectKeys(child, keys));
        }
    }

    @Test
    void aHiddenPlayersSlugIsTheSameNotFoundAsAnUnknownOne() throws Exception {
        admin.updatePlayer(BOB, new AdminApi.PlayerUpdate(true, "Bob", "bob"));
        admin.updatePlayer(BOB, new AdminApi.PlayerUpdate(false, "Bob", "bob")); // hidden, slug kept
        String hidden = mvc.perform(get("/games/maptap/players/bob/history")).andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        String unknown = mvc.perform(get("/games/maptap/players/nobody/history")).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        assertThat(hidden).isEqualTo(unknown).isEqualTo("{\"error\":\"player_not_found\",\"message\":\"Not found.\"}");
        // A public player with no results in the range has an empty history, not a 404.
        mvc.perform(get("/games/tradle/players/carol/history")).andExpect(status().isOk())
                .andExpect(jsonPath("$.player.name").value("Carol"))
                .andExpect(jsonPath("$.points").isEmpty());
    }

    @Test
    void thePlayerDirectoryListsPublicPlayersWithResultsOnly() throws Exception {
        LocalDate day = D1.plusDays(1);
        post(ALICE, day, tradle(0, tradleNumber(day), true, 3));
        post(BOB, day, geoHistory(0, day, 900)); // hidden: never listed, even with a game nobody else played
        jdbc.update("INSERT INTO game_players (discord_user_id, is_public, public_name, public_slug, consent_updated_at) "
                + "VALUES (412345678901234599, true, 'Dee', 'dee', now())"); // public, but no results
        mvc.perform(get("/games/players")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.players.length()").value(2))
                .andExpect(jsonPath("$.players[0].player.slug").value("alice"))
                .andExpect(jsonPath("$.players[0].games.length()").value(2))
                .andExpect(jsonPath("$.players[0].games[0].game").value("maptap"))
                .andExpect(jsonPath("$.players[0].games[0].played").value(1))
                .andExpect(jsonPath("$.players[0].games[0].firstPuzzleDate").value(D1.toString()))
                .andExpect(jsonPath("$.players[0].games[1].game").value("tradle"))
                .andExpect(jsonPath("$.players[0].games[1].lastPuzzleDate").value(day.toString()))
                .andExpect(jsonPath("$.players[1].player.slug").value("carol"))
                .andExpect(jsonPath("$.players[1].games.length()").value(1));
    }

    @Test
    void aPlayersRecordsAndRoundsAreTheirOwnRankedAmongThePublic() throws Exception {
        // D1: Bob (hidden) scored 900, but publicly Alice's 700 wins by 100 over Carol's 600.
        mvc.perform(get("/games/maptap/records?player=alice")).andExpect(status().isOk())
                .andExpect(jsonPath("$.player.slug").value("alice"))
                .andExpect(jsonPath("$.topResults.length()").value(1))
                .andExpect(jsonPath("$.topResults[0].score").value(700))
                .andExpect(jsonPath("$.topResults[0].rank").value(1))
                .andExpect(jsonPath("$.topResults[0].participants").value(2))
                .andExpect(jsonPath("$.topResults[0].winner").value(true))
                .andExpect(jsonPath("$.biggestMargins[0].margin").value(100));
        mvc.perform(get("/games/maptap/records?player=carol"))
                .andExpect(jsonPath("$.topResults[0].rank").value(2))
                .andExpect(jsonPath("$.biggestMargins").isEmpty());
        mvc.perform(get("/games/maptap/records"))
                .andExpect(jsonPath("$.player").doesNotExist())
                .andExpect(jsonPath("$.topResults.length()").value(2));
        mvc.perform(get("/games/maptap/rounds?player=alice")).andExpect(status().isOk())
                .andExpect(jsonPath("$.results").value(1))
                .andExpect(jsonPath("$.maptap.players.length()").value(1))
                .andExpect(jsonPath("$.maptap.players[0].player.slug").value("alice"))
                .andExpect(jsonPath("$.maptap.players[0].perfect.length()").value(5))
                .andExpect(jsonPath("$.maptap.players[0].averageWeightedLoss.length()").value(5));
        // GeoHistory per-player round tiers: the public players only, Bob's (hidden) round never counted.
        LocalDate geoDay = D1.plusDays(3);
        post(ALICE, geoDay, geoHistory(0, geoDay, 700));
        post(BOB, geoDay, geoHistory(0, geoDay, 950));
        mvc.perform(get("/games/geohistory/rounds")).andExpect(status().isOk())
                .andExpect(jsonPath("$.results").value(1))
                .andExpect(jsonPath("$.geohistory.players.length()").value(1))
                .andExpect(jsonPath("$.geohistory.players[0].player.slug").value("alice"))
                .andExpect(jsonPath("$.geohistory.players[0].results").value(1))
                .andExpect(jsonPath("$.geohistory.players[0].rounds.length()").value(5))
                .andExpect(jsonPath("$.geohistory.players[0].rounds[0].tiers.length()").value(6));
        // A public player with no results for the game: an empty breakdown and no records, not a 404.
        mvc.perform(get("/games/geohistory/rounds?player=carol")).andExpect(status().isOk())
                .andExpect(jsonPath("$.results").value(0));
        mvc.perform(get("/games/tradle/records?player=carol")).andExpect(status().isOk())
                .andExpect(jsonPath("$.topResults").isEmpty());
    }

    @Test
    void playerScopedEndpointsHideHiddenPlayersLikeUnknownOnes() throws Exception {
        admin.updatePlayer(BOB, new AdminApi.PlayerUpdate(true, "Bob", "bob"));
        admin.updatePlayer(BOB, new AdminApi.PlayerUpdate(false, "Bob", "bob")); // hidden, slug kept
        String notFound = "{\"error\":\"player_not_found\",\"message\":\"Not found.\"}";
        for (String path : List.of("/games/maptap/rounds?player=", "/games/maptap/records?player=")) {
            assertThat(mvc.perform(get(path + "bob")).andExpect(status().isNotFound())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andReturn().getResponse().getContentAsString()).isEqualTo(notFound);
            assertThat(mvc.perform(get(path + "nobody")).andExpect(status().isNotFound())
                    .andReturn().getResponse().getContentAsString()).isEqualTo(notFound);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/games/maptap/records?player=", "/games/maptap/rounds?player=",
            "/games/maptap/records?from=2026-03-01", "/games/maptap/records?from=2025-02-28&to=2026-03-01",
            "/games/daily", "/games/daily?date=2026-3-01", "/games/daily?date=2026-02-30", "/games/daily?date=tomorrow",
            "/games/maptap/leaderboard?from=2026-03-01", "/games/maptap/leaderboard?to=2026-03-01",
            "/games/maptap/leaderboard?from=2026-03-02&to=2026-03-01",
            "/games/maptap/leaderboard?from=2025-02-28&to=2026-03-01",
            "/games/maptap/leaderboard?ranking=", "/games/maptap/leaderboard?ranking=WIN_RATE",
            "/games/maptap/leaderboard?ranking=winrate", "/games/maptap/leaderboard?from=2026-03-01&to=2026-03-01&ranking=best",
            "/games/maptap/puzzles/1700", "/games/tradle/puzzles/2026-03-01", "/games/tradle/puzzles/0",
            "/games/tradle/puzzles/01700", "/games/maptap/rounds?from=x&to=y"})
    void badParametersAre400WithoutEchoingTheInput(String path) throws Exception {
        String body = mvc.perform(get(path)).andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("2026-3-01", "tomorrow", "1700", "01700", "x&");
        assertThat(mapper.readTree(body).get("message").asText()).isEqualTo("The request is not valid.");
    }

    // --- Ranking methods (D125) ----------------------------------------------------------------

    @Test
    void theLeaderboardRanksByTheRequestedMethodAndDefaultsToAverage() throws Exception {
        // Public: Alice wins D1 (Bob is hidden) and D2 narrowly; Carol wins D3 by a lot.
        // Alice 2 of 3 wins, average 433.3; Carol 1 of 3, average 663.3.
        post(ALICE, D1.plusDays(1), mapTap(0, D1.plusDays(1), 500));
        post(CAROL, D1.plusDays(1), mapTap(0, D1.plusDays(1), 490));
        post(ALICE, D1.plusDays(2), mapTap(0, D1.plusDays(2), 100));
        post(CAROL, D1.plusDays(2), mapTap(0, D1.plusDays(2), 900));

        String byDefault = mvc.perform(get("/games/maptap/leaderboard")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.ranking").value("average"))
                .andExpect(jsonPath("$.players[0].player.slug").value("carol"))
                .andExpect(jsonPath("$.players[0].rank").value(1))
                .andExpect(jsonPath("$.players[1].player.slug").value("alice"))
                .andExpect(jsonPath("$.players[1].rank").value(2))
                .andReturn().getResponse().getContentAsString();
        // Backwards compatible: no parameter is exactly the average ranking.
        assertThat(mvc.perform(get("/games/maptap/leaderboard?ranking=average")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).isEqualTo(byDefault);

        mvc.perform(get("/games/maptap/leaderboard?from=" + D1 + "&to=" + D1.plusDays(2) + "&ranking=win-rate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ranking").value("win-rate"))
                .andExpect(jsonPath("$.minPlayed").value(2))
                .andExpect(jsonPath("$.players[0].player.slug").value("alice"))
                .andExpect(jsonPath("$.players[0].rank").value(1))
                .andExpect(jsonPath("$.players[0].winPercent").value(66.7))
                .andExpect(jsonPath("$.players[1].player.slug").value("carol"))
                .andExpect(jsonPath("$.players[1].rank").value(2));

        // The same figures either way; only ranks and order change.
        Stats.Leaderboard<PlayerView.PublicPlayer> winRate = stats.leaderboard(game("maptap"), DateRange.ALL_TIME, D1,
                PlayerView.PUBLIC, Ranking.WIN_RATE);
        Stats.Leaderboard<PlayerView.PublicPlayer> average = stats.leaderboard(game("maptap"), DateRange.ALL_TIME, D1,
                PlayerView.PUBLIC, Ranking.AVERAGE);
        assertThat(winRate.players()).extracting(e -> e.player().slug(), Stats.LeaderboardEntry::average)
                .containsExactlyInAnyOrderElementsOf(average.players().stream()
                        .map(e -> tuple(e.player().slug(), e.average())).toList());

        // The owner's internal leaderboard takes the same parameter (population ALL: Bob won D1).
        mvc.perform(get("/internal/memorycard/stats/maptap/leaderboard?ranking=win-rate")
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ranking").value("win-rate"));
        mvc.perform(get("/internal/memorycard/stats/maptap/leaderboard?ranking=fastest")
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theMaximumRangeIs366DaysInclusive() throws Exception {
        mvc.perform(get("/games/maptap/leaderboard?from=2025-02-28&to=2026-03-01")).andExpect(status().isBadRequest());
        mvc.perform(get("/games/maptap/leaderboard?from=2025-03-01&to=2026-03-01")).andExpect(status().isOk());
    }

    @Test
    void unknownGamesAndPuzzlesAre404() throws Exception {
        mvc.perform(get("/games/worldle/leaderboard")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("game_not_found"));
        mvc.perform(get("/games/maptap/puzzles/2020-01-01")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("puzzle_not_found"));
    }

    @Test
    void theInternalLeaderboardIncludesEveryoneAndNeedsTheToken() throws Exception {
        mvc.perform(get("/internal/memorycard/stats/maptap/leaderboard")).andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/memorycard/stats/maptap/leaderboard").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.players.length()").value(3))
                .andExpect(jsonPath("$.players[0].player.discordUserId").value(Long.toString(BOB)));
        // Proxied (through Caddy), the new internal paths are 404 even with the token.
        for (String path : List.of("/internal/memorycard/stats/maptap/leaderboard",
                "/internal/memorycard/recaps/2026-03-01", "/internal/memorycard/channels/12/summary")) {
            mvc.perform(get(path).header("Authorization", "Bearer " + TOKEN).header("X-Forwarded-For", "203.0.113.9"))
                    .andExpect(status().isNotFound());
        }
    }
}
