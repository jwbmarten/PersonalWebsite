package com.jake.api.games;

import java.time.LocalDate;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import com.jake.api.TestcontainersConfiguration;
import com.jake.api.model.games.CountedResult;
import com.jake.api.model.games.GeoHistoryRound;
import com.jake.api.model.games.MapTapRound;
import com.jake.api.model.games.NewGameResult;
import com.jake.api.model.games.PuzzleId;
import com.jake.api.model.games.ResultMetric;
import com.jake.api.repo.games.CountedResultRepository;
import com.jake.api.repo.games.GameMessageRepository;
import com.jake.api.repo.games.GamePlayerRepository;
import com.jake.api.repo.games.GameResultRepository;

import static com.jake.api.games.GamesTestData.SCORES_CHANNEL;
import static com.jake.api.games.GamesTestData.T0;
import static com.jake.api.games.GamesTestData.json;
import static com.jake.api.games.GamesTestData.newGeoHistory;
import static com.jake.api.games.GamesTestData.newMapTap;
import static com.jake.api.games.GamesTestData.newMessage;
import static com.jake.api.games.GamesTestData.newTradle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** Mapping of the internal latest-wins view and the round views. The view logic itself is Checkpoint B's. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ResourceLock("games-schema-data")
class CountedResultRepositoryTest {

    private static final LocalDate MAR_3 = LocalDate.of(2026, 3, 3);
    private static final LocalDate MAR_4 = LocalDate.of(2026, 3, 4);

    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PostgreSQLContainer<?> postgres;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired GamePlayerRepository players;
    @Autowired GameMessageRepository messages;
    @Autowired GameResultRepository results;
    @Autowired CountedResultRepository counted;

    long alice;
    long bob;

    @BeforeEach
    void freshGameTables() {
        GamesTestData.resetGameTables(jdbc, dataSource, postgres);
        new GamesTestData(jdbc).channels();
        alice = players.findOrCreate(1001).id();
        bob = players.findOrCreate(1002).id();
    }

    @Test
    void mapsCountedScoreResultsInPuzzleThenPlayerOrder() {
        message(100, bob);
        message(200, alice);
        message(300, alice);
        long bobMar4 = results.upsert(newMapTap(100, bob, MAR_4, 700));
        long aliceMar4Old = results.upsert(newMapTap(200, alice, MAR_4, 500));
        long aliceMar3 = results.upsert(newMapTap(200, alice, MAR_3, 821));
        long aliceMar4New = results.upsert(newMapTap(300, alice, MAR_4, 650));
        long removed = results.upsert(newMapTap(300, alice, MAR_3, 999));
        results.markRemoved(removed);

        assertThat(counted.findByGame("maptap"))
                .extracting(CountedResult::resultId, CountedResult::playerId, CountedResult::puzzle,
                        CountedResult::puzzleDate, CountedResult::metric)
                .containsExactly(
                        tuple(aliceMar3, alice, PuzzleId.ofDate(MAR_3), MAR_3, new ResultMetric.Score(821, 1000)),
                        tuple(aliceMar4New, alice, PuzzleId.ofDate(MAR_4), MAR_4, new ResultMetric.Score(650, 1000)),
                        tuple(bobMar4, bob, PuzzleId.ofDate(MAR_4), MAR_4, new ResultMetric.Score(700, 1000)))
                .doesNotContain(tuple(aliceMar4Old, alice, PuzzleId.ofDate(MAR_4), MAR_4, new ResultMetric.Score(500, 1000)));

        CountedResult first = counted.findByGame("maptap").get(0);
        assertThat(first.messageId()).isEqualTo(200);
        assertThat(first.game()).isEqualTo("maptap");
        assertThat(first.details()).isEqualTo(json(GamesTestData.MAPTAP_DETAILS));
        assertThat(counted.findByGame("geohistory")).isEmpty();
    }

    /** Tradle's view row has a number and a derived date; the identity is the number alone. */
    @Test
    void tradleIsANumberPuzzleWithASeparateDerivedDate() {
        message(100, alice);
        results.upsert(newTradle(100, alice, 1727, false, 6));
        results.upsert(newTradle(100, alice, 1, true, 2));
        results.upsert(newTradle(100, alice, 366, true, 4));

        assertThat(counted.findByGame("tradle"))
                .extracting(CountedResult::puzzle, CountedResult::puzzleDate, CountedResult::metric)
                .containsExactly(
                        tuple(PuzzleId.ofNumber(1), LocalDate.of(2022, 3, 7), new ResultMetric.Attempts(true, 2, 6)),
                        tuple(PuzzleId.ofNumber(366), LocalDate.of(2023, 3, 7), new ResultMetric.Attempts(true, 4, 6)),
                        tuple(PuzzleId.ofNumber(1727), LocalDate.of(2026, 11, 27), new ResultMetric.Attempts(false, 6, 6)));
        assertThat(counted.findByGame("tradle")).allSatisfy(r -> assertThat(r.puzzle()).isInstanceOf(PuzzleId.NumberPuzzle.class));
    }

    @Test
    void withoutAnEpochTradleStaysANumberPuzzleWithNoDate() {
        message(100, alice);
        results.upsert(newTradle(100, alice, 1727, true, 3));

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.update("UPDATE games SET puzzle_epoch = NULL, epoch_status = NULL WHERE slug = 'tradle'");

            assertThat(counted.findByGame("tradle")).singleElement().satisfies(r -> {
                assertThat(r.puzzle()).isEqualTo(PuzzleId.ofNumber(1727));
                assertThat(r.puzzleDate()).isNull();
            });
        });
        assertThat(counted.findByGame("tradle")).singleElement()
                .extracting(CountedResult::puzzleDate).as("epoch change rolled back").isEqualTo(LocalDate.of(2026, 11, 27));
    }

    @Test
    void mapsMapTapRoundsInShareOrder() {
        message(100, alice);
        long id = results.upsert(newMapTap(100, alice, MAR_3, 821));

        assertThat(counted.findMapTapRounds(id)).containsExactly(
                new MapTapRound(id, 1, 90, "🔥"),
                new MapTapRound(id, 2, 75, "👏"),
                new MapTapRound(id, 3, 100, "🎯"),
                new MapTapRound(id, 4, 88, "🎓"),
                new MapTapRound(id, 5, 64, "🤨"));
    }

    @Test
    void mapsGeoHistoryRoundsIncludingUnknownSymbolsWithoutATier() {
        message(100, alice);
        long id = results.upsert(new NewGameResult(100, alice, "geohistory",
                PuzzleId.ofDate(MAR_3), 0, new ResultMetric.Score(600, 1000), json("""
                        {"rounds": [{"symbol": "🟢", "tier": "great"}, {"symbol": "🦖", "tier": null},
                                    {"symbol": "📜", "tier": "perfect"}, {"symbol": "🟡", "tier": "ballpark"},
                                    {"symbol": "⚫", "tier": "zero"}]}"""), "geohistory/1"));

        assertThat(counted.findGeoHistoryRounds(id)).containsExactly(
                new GeoHistoryRound(id, 1, "🟢", "great"),
                new GeoHistoryRound(id, 2, "🦖", null),
                new GeoHistoryRound(id, 3, "📜", "perfect"),
                new GeoHistoryRound(id, 4, "🟡", "ballpark"),
                new GeoHistoryRound(id, 5, "⚫", "zero"));
    }

    @Test
    void roundsOfAResultThatDoesNotCountAreEmpty() {
        message(100, alice);
        message(200, alice);
        long superseded = results.upsert(newGeoHistory(100, alice, MAR_3, 500));
        long newer = results.upsert(newGeoHistory(200, alice, MAR_3, 600));
        long removed = results.upsert(newMapTap(200, alice, MAR_3, 821));
        results.markRemoved(removed);

        assertThat(counted.findGeoHistoryRounds(superseded)).isEmpty();
        assertThat(counted.findGeoHistoryRounds(newer)).hasSize(5);
        assertThat(counted.findMapTapRounds(removed)).isEmpty();
        assertThat(counted.findMapTapRounds(newer)).as("rounds of the other game").isEmpty();
    }

    private void message(long messageId, long playerId) {
        messages.insertIfAbsent(newMessage(messageId, SCORES_CHANNEL, playerId, T0.plusMinutes(messageId)));
    }
}
