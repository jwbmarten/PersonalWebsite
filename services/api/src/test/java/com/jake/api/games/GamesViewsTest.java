package com.jake.api.games;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import com.jake.api.TestcontainersConfiguration;
import com.jake.api.games.GamesTestData.ResultRow;

import static com.jake.api.games.GamesTestData.LEGACY_CHANNEL;
import static com.jake.api.games.GamesTestData.SCORES_CHANNEL;
import static com.jake.api.games.GamesTestData.T0;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * The latest-wins view {@code counted_game_results} and the round views, with synthetic data.
 * Message IDs stand in for Discord snowflakes: a larger ID is a later original post.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ResourceLock("games-schema-data")
class GamesViewsTest {

    private static final LocalDate MAR_3 = LocalDate.of(2026, 3, 3);
    private static final LocalDate MAR_4 = LocalDate.of(2026, 3, 4);

    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PostgreSQLContainer<?> postgres;
    @Autowired PlatformTransactionManager transactionManager;

    GamesTestData data;
    long player;

    @BeforeEach
    void freshGameTables() {
        GamesTestData.resetGameTables(jdbc, dataSource, postgres);
        data = new GamesTestData(jdbc);
        data.channels();
        player = data.player(1001);
    }

    // --- Latest wins ------------------------------------------------------------------------

    @Test
    void theNewestMessageWinsWhicheverChannelItIsIn() {
        data.message(100, LEGACY_CHANNEL, player, T0);
        data.message(200, SCORES_CHANNEL, player, T0.plusHours(1));
        data.result(ResultRow.mapTap(100, player, MAR_3, 800));
        data.result(ResultRow.mapTap(200, player, MAR_3, 900));

        long other = data.player(1002);
        data.message(300, SCORES_CHANNEL, other, T0);
        data.message(400, LEGACY_CHANNEL, other, T0.plusHours(1));
        data.result(ResultRow.mapTap(300, other, MAR_3, 500));
        data.result(ResultRow.mapTap(400, other, MAR_3, 600));

        assertThat(counted("maptap"))
                .extracting(r -> r.get("player_id"), r -> r.get("discord_message_id"), r -> r.get("score"))
                .containsExactly(tuple(player, 200L, 900), tuple(other, 400L, 600));
    }

    @Test
    void anEditCorrectsItsSubmissionWithoutMakingItNewer() {
        data.message(100, SCORES_CHANNEL, player, T0, T0.plusHours(2));   // edited after 200 was posted
        data.message(200, SCORES_CHANNEL, player, T0.plusHours(1));
        data.result(ResultRow.mapTap(100, player, MAR_3, 990));
        data.result(ResultRow.mapTap(200, player, MAR_3, 700));

        assertThat(jdbc.queryForObject(
                "SELECT (SELECT revision_at FROM game_messages WHERE discord_message_id = 100) "
                        + "> (SELECT revision_at FROM game_messages WHERE discord_message_id = 200)", Boolean.class))
                .as("the older message has the newer revision").isTrue();
        assertThat(counted("maptap")).extracting(r -> r.get("discord_message_id")).containsExactly(200L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"removed", "excluded", "tombstoned"})
    void inactiveSubmissionsNeverCountAndTheLatestActiveOneDoes(String inactivity) {
        long first = submit(100, 700);
        long second = submit(200, 800);
        long third = submit(300, 900);
        assertThat(countedScore()).containsExactly(900);

        deactivate(inactivity, third, 300);
        assertThat(countedScore()).as("falls back to the previous submission").containsExactly(800);

        deactivate(inactivity, second, 200);
        assertThat(countedScore()).containsExactly(700);

        deactivate(inactivity, first, 100);
        assertThat(countedScore()).isEmpty();
    }

    @Test
    void aTombstoneRecordedBeforeItsMessageStillSuppressesIt() {
        submit(100, 700);
        data.tombstone(200);           // the deletion is seen first
        submit(200, 900);              // the message arrives afterwards (e.g. a late backlog)
        assertThat(countedScore()).containsExactly(700);
    }

    @Test
    void severalPuzzlesOfOneGameInAMessageAllCountAndRetainedOnesStillCount() {
        data.message(100, SCORES_CHANNEL, player, T0);
        long refreshed = data.result(ResultRow.mapTap(100, player, MAR_3, 821).withPosition(0));
        long kept = data.result(ResultRow.mapTap(100, player, MAR_4, 700).withPosition(1));
        data.retain(kept);   // as if an edit corrupted the Mar 4 block and reconciliation kept it

        assertThat(counted("maptap")).extracting(r -> r.get("puzzle_key"))
                .containsExactly("2026-03-03", "2026-03-04");
        // The schema tells the refreshed result apart from the one kept from an earlier revision.
        assertThat(jdbc.queryForList("SELECT id FROM game_results WHERE discord_message_id = 100 AND retained_at IS NOT NULL",
                Long.class)).containsExactly(kept).doesNotContain(refreshed);
    }

    // --- Puzzle dates -----------------------------------------------------------------------

    @Test
    void tradleDatesComeFromTheCatalogEpochAndDateGamesKeepTheirOwn() {
        data.message(100, SCORES_CHANNEL, player, T0);
        data.result(ResultRow.tradle(100, player, 1, true, 2));
        data.result(ResultRow.tradle(100, player, 366, false, 6));
        data.result(ResultRow.mapTap(100, player, MAR_3, 821));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_results WHERE puzzle_date IS NOT NULL AND game = 'tradle'",
                Integer.class)).as("Tradle stores no date").isZero();
        assertThat(puzzleDates()).containsExactly(
                tuple("maptap", "2026-03-03", LocalDate.of(2026, 3, 3)),
                tuple("tradle", "1", LocalDate.of(2022, 3, 7)),
                tuple("tradle", "366", LocalDate.of(2023, 3, 7)));
    }

    @Test
    void correctingTheEpochMovesTradleDatesWithoutRewritingResults() {
        data.message(100, SCORES_CHANNEL, player, T0);
        data.result(ResultRow.tradle(100, player, 1, true, 2));
        List<Map<String, Object>> resultsBefore = jdbc.queryForList("SELECT * FROM game_results ORDER BY id");

        inRolledBackTransaction(() -> {
            jdbc.update("UPDATE games SET puzzle_epoch = DATE '2022-03-08' WHERE slug = 'tradle'");
            assertThat(puzzleDates()).containsExactly(tuple("tradle", "1", LocalDate.of(2022, 3, 8)));
            assertThat(jdbc.queryForList("SELECT * FROM game_results ORDER BY id")).isEqualTo(resultsBefore);

            jdbc.update("UPDATE games SET puzzle_epoch = NULL, epoch_status = NULL WHERE slug = 'tradle'");
            assertThat(puzzleDates()).as("no epoch: still counted, but undated")
                    .containsExactly(tuple("tradle", "1", null));
        });

        assertThat(jdbc.queryForObject("SELECT puzzle_epoch FROM games WHERE slug = 'tradle'", LocalDate.class))
                .as("the catalog change was rolled back").isEqualTo(LocalDate.of(2022, 3, 7));
    }

    @Test
    void puzzleDatesAndInstantsDoNotDependOnTheSessionTimeZone() {
        List<Object> seen = new ArrayList<>();
        for (String zone : List.of("UTC", "Pacific/Kiritimati", "Pacific/Pago_Pago")) {   // UTC, UTC+14, UTC-11
            inRolledBackTransaction(() -> {
                jdbc.execute("SET LOCAL TIME ZONE '" + zone + "'");
                assertThat(jdbc.queryForObject("SHOW TimeZone", String.class)).isEqualTo(zone);

                // Late in the UTC day, so a zone shift would change the calendar date if one leaked in.
                data.message(100, SCORES_CHANNEL, player, OffsetDateTime.parse("2026-03-03T23:30:00Z"));
                data.result(ResultRow.mapTap(100, player, MAR_3, 821));      // identity CHECK under this zone
                data.result(ResultRow.tradle(100, player, 1727, true, 3));

                Instant posted = jdbc.queryForObject("SELECT posted_at FROM game_messages", OffsetDateTime.class).toInstant();
                seen.add(List.of(posted, puzzleDates()));
            });
        }
        assertThat(seen).hasSize(3).containsOnly(seen.get(0));
        assertThat(seen.get(0)).isEqualTo(List.of(Instant.parse("2026-03-03T23:30:00Z"), List.of(
                tuple("maptap", "2026-03-03", LocalDate.of(2026, 3, 3)),
                tuple("tradle", "1727", LocalDate.of(2026, 11, 27)))));
    }

    // --- Round views ------------------------------------------------------------------------

    @Test
    void mapTapRoundsAreNumberedInShareOrder() {
        data.message(100, SCORES_CHANNEL, player, T0);
        long id = data.result(ResultRow.mapTap(100, player, MAR_3, 821));

        assertThat(jdbc.queryForList(
                "SELECT * FROM maptap_rounds ORDER BY result_id, round_number"))
                .extracting(r -> r.get("result_id"), r -> r.get("round_number"), r -> r.get("score"), r -> r.get("emoji"),
                        r -> r.get("puzzle_date"))
                .containsExactly(
                        tuple(id, 1, 90, "🔥", java.sql.Date.valueOf(MAR_3)),
                        tuple(id, 2, 75, "👏", java.sql.Date.valueOf(MAR_3)),
                        tuple(id, 3, 100, "🎯", java.sql.Date.valueOf(MAR_3)),
                        tuple(id, 4, 88, "🎓", java.sql.Date.valueOf(MAR_3)),
                        tuple(id, 5, 64, "🤨", java.sql.Date.valueOf(MAR_3)));
    }

    @Test
    void geoHistoryRoundsKeepUnknownSymbolsWithoutATier() {
        data.message(100, SCORES_CHANNEL, player, T0);
        long id = data.result(ResultRow.geoHistory(100, player, MAR_3, 600).withDetails("""
                {"rounds": [{"symbol": "🟢", "tier": "great"}, {"symbol": "🦖", "tier": null},
                            {"symbol": "📜", "tier": "perfect"}, {"symbol": "🟡", "tier": "ballpark"},
                            {"symbol": "⚫", "tier": "zero"}]}"""));

        assertThat(jdbc.queryForList("SELECT * FROM geohistory_rounds ORDER BY result_id, round_number"))
                .extracting(r -> r.get("result_id"), r -> r.get("round_number"), r -> r.get("symbol"), r -> r.get("tier"))
                .containsExactly(
                        tuple(id, 1, "🟢", "great"),
                        tuple(id, 2, "🦖", null),
                        tuple(id, 3, "📜", "perfect"),
                        tuple(id, 4, "🟡", "ballpark"),
                        tuple(id, 5, "⚫", "zero"));
    }

    @Test
    void roundViewsShowOnlyCountedResultsOfTheirOwnGame() {
        data.message(100, SCORES_CHANNEL, player, T0);
        data.message(200, SCORES_CHANNEL, player, T0.plusHours(1));
        long older = data.result(ResultRow.mapTap(100, player, MAR_3, 821));
        long newer = data.result(ResultRow.mapTap(200, player, MAR_3, 821));
        long removed = data.result(ResultRow.mapTap(200, player, MAR_4, 821));
        data.remove(removed);
        data.result(ResultRow.tradle(200, player, 1727, true, 3));

        assertThat(jdbc.queryForList("SELECT DISTINCT result_id FROM maptap_rounds", Long.class))
                .containsExactly(newer).doesNotContain(older, removed);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM geohistory_rounds", Integer.class)).isZero();
    }

    // --- Helpers ----------------------------------------------------------------------------

    /** One MapTap submission for Mar 3 in its own scores-channel message; returns the result id. */
    private long submit(long messageId, int score) {
        data.message(messageId, SCORES_CHANNEL, player, T0.plusMinutes(messageId));
        return data.result(ResultRow.mapTap(messageId, player, MAR_3, score));
    }

    private void deactivate(String inactivity, long resultId, long messageId) {
        switch (inactivity) {
            case "removed" -> data.remove(resultId);
            case "excluded" -> data.exclude(resultId);
            case "tombstoned" -> data.tombstone(messageId);
            default -> throw new IllegalArgumentException(inactivity);
        }
    }

    private List<Map<String, Object>> counted(String game) {
        return jdbc.queryForList(
                "SELECT * FROM counted_game_results WHERE game = ? ORDER BY player_id, puzzle_key", game);
    }

    private List<Integer> countedScore() {
        return jdbc.queryForList("SELECT score FROM counted_game_results", Integer.class);
    }

    private List<Object> puzzleDates() {
        return jdbc.query("SELECT game, puzzle_key, puzzle_date FROM counted_game_results ORDER BY game, puzzle_number",
                (rs, n) -> tuple(rs.getString(1), rs.getString(2), rs.getObject(3, LocalDate.class)));
    }

    private void inRolledBackTransaction(Runnable work) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            work.run();
        });
    }
}
