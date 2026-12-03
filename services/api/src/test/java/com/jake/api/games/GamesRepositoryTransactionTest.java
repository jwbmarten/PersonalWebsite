package com.jake.api.games;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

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
import com.jake.api.model.games.GameChannel.Role;
import com.jake.api.model.games.GameMessage;
import com.jake.api.model.games.GameResult;
import com.jake.api.model.games.NewGameChannel;
import com.jake.api.model.games.NewGameMessage;
import com.jake.api.model.games.PuzzleId;
import com.jake.api.repo.games.CountedResultRepository;
import com.jake.api.repo.games.GameChannelRepository;
import com.jake.api.repo.games.GameMessageRepository;
import com.jake.api.repo.games.GamePlayerRepository;
import com.jake.api.repo.games.GameResultRepository;

import static com.jake.api.games.GamesTestData.newMapTap;
import static com.jake.api.games.GamesTestData.newTradle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The repositories join a surrounding transaction (as the Phase 4a.2 service will use them) and
 * do not depend on the database session's time zone.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ResourceLock("games-schema-data")
class GamesRepositoryTransactionTest {

    private static final List<String> GAME_TABLES = List.of("game_players", "game_channels", "game_messages",
            "game_message_deletions", "game_results", "game_processing_failures");

    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PostgreSQLContainer<?> postgres;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired GamePlayerRepository players;
    @Autowired GameChannelRepository channels;
    @Autowired GameMessageRepository messages;
    @Autowired GameResultRepository results;
    @Autowired CountedResultRepository counted;

    @BeforeEach
    void freshGameTables() {
        GamesTestData.resetGameTables(jdbc, dataSource, postgres);
    }

    @Test
    void everyWriteRollsBackWithTheSurroundingTransaction() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            writeOneMessage();
            assertThat(rowCount()).as("visible inside the transaction").isEqualTo(6);
            assertThat(messages.isDeleted(100)).isTrue();
        });
        assertThat(rowCount()).isZero();
    }

    @Test
    void anExceptionRollsBackEveryEarlierWrite() {
        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            writeOneMessage();
            throw new IllegalStateException("synthetic failure after the writes");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(rowCount()).isZero();
    }

    /**
     * Instants and dates read back identically whatever the session TimeZone (UTC, UTC+14,
     * UTC-11). The post is late in the UTC day, so a leaked zone would shift a calendar date.
     */
    @Test
    void instantsAndDatesDoNotDependOnTheSessionTimeZone() {
        Instant posted = Instant.parse("2026-03-03T23:30:00.654321Z");
        List<Object> seen = new ArrayList<>();
        for (String zone : List.of("UTC", "Pacific/Kiritimati", "Pacific/Pago_Pago")) {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                status.setRollbackOnly();
                jdbc.execute("SET LOCAL TIME ZONE '" + zone + "'");
                assertThat(jdbc.queryForObject("SHOW TimeZone", String.class)).isEqualTo(zone);

                channels.insertIfAbsent(new NewGameChannel(12, Role.SCORES, null, null, null));
                long player = players.findOrCreate(1001).id();
                messages.insertIfAbsent(new NewGameMessage(100, 12, player, posted, posted.plusSeconds(60), List.of(), "0.1.0"));
                results.upsert(newMapTap(100, player, LocalDate.of(2026, 3, 3), 821));
                results.upsert(newTradle(100, player, 1727, true, 3));

                GameMessage message = messages.findById(100).orElseThrow();
                seen.add(List.of(message.postedAt(), message.editedAt(), message.revisionAt(),
                        results.findByMessage(100).stream().map(GameResult::puzzle).toList(),
                        counted.findByGame("maptap").stream().map(CountedResult::puzzleDate).toList(),
                        counted.findByGame("tradle").stream().map(CountedResult::puzzleDate).toList()));
            });
        }
        assertThat(seen).hasSize(3).containsOnly(seen.get(0));
        assertThat(seen.get(0)).isEqualTo(List.of(posted, posted.plusSeconds(60), posted.plusSeconds(60),
                List.of(PuzzleId.ofDate(LocalDate.of(2026, 3, 3)),
                        PuzzleId.ofNumber(1727)),
                List.of(LocalDate.of(2026, 3, 3)),
                List.of(LocalDate.of(2026, 11, 27))));
        assertThat(rowCount()).isZero();
    }

    /** One message's worth of writes through every repository: 6 rows in 5 tables. */
    private void writeOneMessage() {
        channels.insertIfAbsent(new NewGameChannel(12, Role.SCORES, null, null, null));
        long player = players.findOrCreate(1001).id();
        messages.insertIfAbsent(new NewGameMessage(100, 12, player, Instant.parse("2026-03-03T14:00:00Z"), null,
                List.of(), "0.1.0"));
        messages.findByIdForUpdate(100).orElseThrow();
        long mapTap = results.upsert(newMapTap(100, player, LocalDate.of(2026, 3, 3), 821));
        results.upsert(newTradle(100, player, 1727, true, 3));
        results.markRetained(mapTap);
        messages.updateRevision(100, Instant.parse("2026-03-03T14:05:00Z"), List.of(), "0.2.0");
        messages.recordDeletion(100, Instant.parse("2026-03-04T09:00:00Z"));
    }

    private int rowCount() {
        int total = 0;
        for (String table : GAME_TABLES) {
            total += jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
        }
        return total;
    }
}
