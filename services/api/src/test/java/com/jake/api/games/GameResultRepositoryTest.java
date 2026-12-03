package com.jake.api.games;

import java.time.LocalDate;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.JdbcUpdateAffectedIncorrectNumberOfRowsException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import com.fasterxml.jackson.databind.JsonNode;
import com.jake.api.TestcontainersConfiguration;
import com.jake.api.model.games.GameResult;
import com.jake.api.model.games.NewGameResult;
import com.jake.api.model.games.PuzzleId;
import com.jake.api.model.games.ResultMetric;
import com.jake.api.repo.games.GameMessageRepository;
import com.jake.api.repo.games.GamePlayerRepository;
import com.jake.api.repo.games.GameResultRepository;

import static com.jake.api.games.GamesTestData.SCORES_CHANNEL;
import static com.jake.api.games.GamesTestData.T0;
import static com.jake.api.games.GamesTestData.assertViolates;
import static com.jake.api.games.GamesTestData.json;
import static com.jake.api.games.GamesTestData.newGeoHistory;
import static com.jake.api.games.GamesTestData.newMapTap;
import static com.jake.api.games.GamesTestData.newMessage;
import static com.jake.api.games.GamesTestData.newTradle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ResourceLock("games-schema-data")
class GameResultRepositoryTest {

    private static final LocalDate MAR_3 = LocalDate.of(2026, 3, 3);
    private static final LocalDate MAR_4 = LocalDate.of(2026, 3, 4);
    private static final long MESSAGE = 100;

    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PostgreSQLContainer<?> postgres;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired GamePlayerRepository players;
    @Autowired GameMessageRepository messages;
    @Autowired GameResultRepository results;

    long player;

    @BeforeEach
    void freshGameTables() {
        GamesTestData.resetGameTables(jdbc, dataSource, postgres);
        new GamesTestData(jdbc).channels();
        player = players.findOrCreate(1001).id();
        messages.insertIfAbsent(newMessage(MESSAGE, SCORES_CHANNEL, player, T0));
    }

    // --- Insert and mapping -------------------------------------------------------------------

    @Test
    void insertsEachGameAndMapsItsIdentityAndMetric() {
        long mapTap = results.upsert(newMapTap(MESSAGE, player, MAR_3, 821));
        long geoHistory = results.upsert(newGeoHistory(MESSAGE, player, MAR_3, 0));
        long solved = results.upsert(newTradle(MESSAGE, player, 1727, true, 3));
        long failed = results.upsert(newTradle(MESSAGE, player, 1728, false, 6));
        assertThat(List.of(mapTap, geoHistory, solved, failed)).doesNotHaveDuplicates().allMatch(id -> id > 0);

        List<GameResult> stored = results.findByMessage(MESSAGE);
        assertThat(stored).extracting(GameResult::game, GameResult::puzzle, GameResult::metric).containsExactly(
                tuple("geohistory", PuzzleId.ofDate(MAR_3), new ResultMetric.Score(0, 1000)),
                tuple("maptap", PuzzleId.ofDate(MAR_3), new ResultMetric.Score(821, 1000)),
                tuple("tradle", PuzzleId.ofNumber(1727), new ResultMetric.Attempts(true, 3, 6)),
                tuple("tradle", PuzzleId.ofNumber(1728), new ResultMetric.Attempts(false, 6, 6)));

        GameResult first = stored.get(1);
        assertThat(first.id()).isEqualTo(mapTap);
        assertThat(first.messageId()).isEqualTo(MESSAGE);
        assertThat(first.playerId()).isEqualTo(player);
        assertThat(first.position()).isZero();
        assertThat(first.parserVersion()).isEqualTo("maptap/1");
        assertThat(first.details()).isEqualTo(json(GamesTestData.MAPTAP_DETAILS));
        assertThat(first.retainedAt()).isNull();
        assertThat(first.removedAt()).isNull();
        assertThat(first.excludedAt()).isNull();
        assertThat(first.excludedReason()).isNull();
        assertThat(first.createdAt()).isNotNull();
    }

    @Test
    void storesTheKeyAndKindGeneratedFromTheTypedIdentity() {
        results.upsert(newMapTap(MESSAGE, player, MAR_3, 821));
        results.upsert(newTradle(MESSAGE, player, 1727, true, 3));
        results.upsert(newMapTap(MESSAGE, player, LocalDate.of(1, 1, 1), 1));

        assertThat(jdbc.queryForList(
                "SELECT game || ' ' || puzzle_kind || ' ' || puzzle_key FROM game_results ORDER BY id", String.class))
                .containsExactly("maptap date 2026-03-03", "tradle number 1727", "maptap date 0001-01-01");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_results WHERE game = 'tradle' AND puzzle_date IS NULL",
                Integer.class)).as("a number game stores no date").isEqualTo(1);
    }

    @Test
    void twoPuzzlesOfOneGameInOneMessageAreTwoResults() {
        long first = results.upsert(newMapTap(MESSAGE, player, MAR_3, 821));
        long second = results.upsert(withPosition(newMapTap(MESSAGE, player, MAR_4, 700), 1));

        assertThat(second).isNotEqualTo(first);
        assertThat(results.findByMessage(MESSAGE)).extracting(GameResult::puzzle, GameResult::position)
                .containsExactly(
                        tuple(PuzzleId.ofDate(MAR_3), 0),
                        tuple(PuzzleId.ofDate(MAR_4), 1));
    }

    @Test
    void unicodeAndJsonNullsInDetailsRoundTripExactly() {
        JsonNode details = json("""
                {"rounds": [{"symbol": "🗺️", "tier": null}, {"symbol": "👨‍👩‍👧", "tier": "great"},
                            {"symbol": "🇺🇳", "tier": "off"}, {"symbol": "1️⃣", "tier": "zero"},
                            {"symbol": "📜", "tier": "perfect"}]}""");
        results.upsert(new NewGameResult(MESSAGE, player, "geohistory", PuzzleId.ofDate(MAR_3), 0,
                new ResultMetric.Score(600, 1000), details, "geohistory/1"));

        JsonNode stored = results.findByMessage(MESSAGE).get(0).details();
        assertThat(stored).isEqualTo(details);
        JsonNode rounds = stored.get("rounds");
        assertThat(rounds.get(0).get("tier").isNull()).as("JSON null kept, not dropped").isTrue();
        assertThat(rounds.get(0).get("symbol").asText().codePoints().toArray()).containsExactly(0x1F5FA, 0xFE0F);
        assertThat(rounds.get(1).get("symbol").asText().codePoints().toArray())
                .containsExactly(0x1F468, 0x200D, 0x1F469, 0x200D, 0x1F467);
        assertThat(rounds.get(3).get("symbol").asText().codePoints().toArray()).containsExactly(0x31, 0xFE0F, 0x20E3);
    }

    // --- Refresh ------------------------------------------------------------------------------

    @Test
    void aRefreshUpdatesInPlaceAndKeepsIdentityAndCreationTime() {
        long id = results.upsert(newMapTap(MESSAGE, player, MAR_3, 821));
        backdate(id);

        NewGameResult corrected = new NewGameResult(MESSAGE, player, "maptap", PuzzleId.ofDate(MAR_3), 2,
                new ResultMetric.Score(900, 1000), json("{\"rounds\": []}"), "maptap/2");
        assertThat(results.upsert(corrected)).isEqualTo(id);

        GameResult stored = only();
        assertThat(stored.id()).isEqualTo(id);
        assertThat(stored.metric()).isEqualTo(new ResultMetric.Score(900, 1000));
        assertThat(stored.position()).as("position is refreshed, never part of the identity").isEqualTo(2);
        assertThat(stored.details()).isEqualTo(json("{\"rounds\": []}"));
        assertThat(stored.parserVersion()).isEqualTo("maptap/2");
        assertThat(stored.createdAt()).isEqualTo(T0.minusDays(1).toInstant());
        assertThat(stored.updatedAt()).isAfter(T0.toInstant());
    }

    @Test
    void retentionKeepsItsFirstTimeAndARefreshClearsIt() {
        long id = results.upsert(newMapTap(MESSAGE, player, MAR_3, 821));
        backdate(id);

        results.markRetained(id);
        GameResult retained = only();
        assertThat(retained.retainedAt()).isNotNull();
        assertThat(retained.updatedAt()).isAfter(T0.toInstant());

        jdbc.update("UPDATE game_results SET retained_at = ? WHERE id = ?", T0, id);   // as if retained earlier
        results.markRetained(id);
        assertThat(only().retainedAt()).as("first retention time kept").isEqualTo(T0.toInstant());

        results.upsert(newMapTap(MESSAGE, player, MAR_3, 821));
        assertThat(only().retainedAt()).isNull();
    }

    @Test
    void removalClearsRetentionAndARefreshRestoresTheResult() {
        long id = results.upsert(newMapTap(MESSAGE, player, MAR_3, 821));
        results.markRetained(id);
        backdate(id);

        results.markRemoved(id);
        GameResult removed = only();
        assertThat(removed.removedAt()).isNotNull();
        assertThat(removed.retainedAt()).as("never both retained and removed").isNull();
        assertThat(removed.updatedAt()).isAfter(T0.toInstant());

        jdbc.update("UPDATE game_results SET removed_at = ? WHERE id = ?", T0, id);
        results.markRemoved(id);
        assertThat(only().removedAt()).as("first removal time kept").isEqualTo(T0.toInstant());

        assertThat(results.upsert(newMapTap(MESSAGE, player, MAR_3, 821))).isEqualTo(id);
        assertThat(only().removedAt()).isNull();
    }

    @Test
    void aRemovedResultCannotBeRetained() {
        long id = results.upsert(newMapTap(MESSAGE, player, MAR_3, 821));
        results.markRemoved(id);
        assertViolates("game_results_retained_not_removed", () -> results.markRetained(id));
    }

    @Test
    void anOwnerExclusionSurvivesARefresh() {
        long id = results.upsert(newMapTap(MESSAGE, player, MAR_3, 821));
        new GamesTestData(jdbc).exclude(id);

        results.upsert(newMapTap(MESSAGE, player, MAR_3, 900));

        GameResult stored = only();
        assertThat(stored.metric()).isEqualTo(new ResultMetric.Score(900, 1000));
        assertThat(stored.excludedAt()).isEqualTo(T0.plusDays(30).toInstant());
        assertThat(stored.excludedReason()).isEqualTo("synthetic_test");
    }

    @Test
    void findByMessageReturnsActiveAndInactiveResults() {
        long active = results.upsert(newMapTap(MESSAGE, player, LocalDate.of(2026, 3, 1), 500));
        long retained = results.upsert(newMapTap(MESSAGE, player, LocalDate.of(2026, 3, 2), 600));
        long removed = results.upsert(newMapTap(MESSAGE, player, LocalDate.of(2026, 3, 3), 700));
        long excluded = results.upsert(newMapTap(MESSAGE, player, LocalDate.of(2026, 3, 4), 800));
        results.markRetained(retained);
        results.markRemoved(removed);
        new GamesTestData(jdbc).exclude(excluded);
        messages.recordDeletion(MESSAGE, T0.plusDays(1).toInstant());

        assertThat(results.findByMessage(MESSAGE)).extracting(GameResult::id)
                .containsExactly(active, retained, removed, excluded);
        assertThat(results.findByMessage(999)).isEmpty();
    }

    // --- Identity is never silently changed ---------------------------------------------------

    @Test
    void aRefreshNeverReattributesAResultToAnotherPlayer() {
        long id = results.upsert(newMapTap(MESSAGE, player, MAR_3, 821));
        long other = players.findOrCreate(1002).id();

        assertThatThrownBy(() -> results.upsert(newMapTap(MESSAGE, other, MAR_3, 100)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("different player");

        GameResult stored = only();
        assertThat(stored.id()).isEqualTo(id);
        assertThat(stored.playerId()).isEqualTo(player);
        assertThat(stored.metric()).isEqualTo(new ResultMetric.Score(821, 1000));
    }

    @Test
    void aNewResultMustBelongToItsMessagesAuthor() {
        long other = players.findOrCreate(1002).id();
        assertViolates("game_results_message_player_fkey", () -> results.upsert(newMapTap(MESSAGE, other, MAR_3, 100)));
    }

    @Test
    void lifecycleUpdatesOfAnUnknownResultFail() {
        assertThatThrownBy(() -> results.markRetained(999)).isInstanceOf(JdbcUpdateAffectedIncorrectNumberOfRowsException.class);
        assertThatThrownBy(() -> results.markRemoved(999)).isInstanceOf(JdbcUpdateAffectedIncorrectNumberOfRowsException.class);
    }

    // --- Documented limitation: challenge games -----------------------------------------------

    @Test
    void aStoredChallengeResultIsReportedAsUnsupported() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.update("""
                    INSERT INTO games (slug, display_name, puzzle_kind, primary_metric, higher_is_better, sort_order)
                    VALUES ('synthetic_challenge', 'Synthetic Challenge', 'challenge', 'score', true, 99)""");
            jdbc.update("""
                    INSERT INTO game_results (discord_message_id, player_id, game, puzzle_kind, puzzle_key, position,
                                              score, max_score, details, parser_version)
                    VALUES (?, ?, 'synthetic_challenge', 'challenge', 'synthetic-1', 0, 1, 10, '{}', 'challenge/1')""",
                    MESSAGE, player);

            assertThatThrownBy(() -> results.findByMessage(MESSAGE))
                    .isInstanceOf(DataRetrievalFailureException.class)
                    .hasMessageContaining("Challenge-game results are not supported");
        });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM games", Integer.class)).isEqualTo(3);
    }

    // --- Helpers ------------------------------------------------------------------------------

    private GameResult only() {
        List<GameResult> stored = results.findByMessage(MESSAGE);
        assertThat(stored).hasSize(1);
        return stored.get(0);
    }

    /** Moves the audit times into the past, so a later now() is provably newer. */
    private void backdate(long id) {
        jdbc.update("UPDATE game_results SET created_at = ?, updated_at = ? WHERE id = ?", T0.minusDays(1), T0.minusDays(1), id);
    }

    private static NewGameResult withPosition(NewGameResult r, int position) {
        return new NewGameResult(r.messageId(), r.playerId(), r.game(), r.puzzle(), position, r.metric(), r.details(),
                r.parserVersion());
    }
}
