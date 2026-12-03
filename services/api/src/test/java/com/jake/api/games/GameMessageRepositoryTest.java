package com.jake.api.games;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.JdbcUpdateAffectedIncorrectNumberOfRowsException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jake.api.TestcontainersConfiguration;
import com.jake.api.model.games.GameMessage;
import com.jake.api.model.games.NewGameMessage;
import com.jake.api.model.games.ParseIssue;
import com.jake.api.model.games.ParseIssue.Severity;
import com.jake.api.repo.games.GameMessageRepository;
import com.jake.api.repo.games.GamePlayerRepository;

import static com.jake.api.games.GamesTestData.SCORES_CHANNEL;
import static com.jake.api.games.GamesTestData.T0;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ResourceLock("games-schema-data")
class GameMessageRepositoryTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    /** Microsecond precision, the most PostgreSQL stores. */
    private static final Instant POSTED = Instant.parse("2026-03-03T14:03:11.123456Z");
    private static final Instant EDITED = Instant.parse("2026-03-03T14:10:02.456789Z");
    private static final List<ParseIssue> ISSUES = List.of(
            new ParseIssue("tradle", 2, Severity.ERROR, "grid_row_count"),
            new ParseIssue("maptap", 0, Severity.WARNING, "synthetic_warning"));

    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PostgreSQLContainer<?> postgres;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired ObjectMapper objectMapper;
    @Autowired GamePlayerRepository players;
    @Autowired GameMessageRepository messages;

    long player;

    @BeforeEach
    void freshGameTables() {
        GamesTestData.resetGameTables(jdbc, dataSource, postgres);
        new GamesTestData(jdbc).channels();
        player = players.findOrCreate(1001).id();
    }

    // --- Insert and read ----------------------------------------------------------------------

    @Test
    void insertsAndReadsAnUneditedMessage() {
        assertThat(messages.insertIfAbsent(message(100, null, List.of()))).isTrue();

        GameMessage stored = messages.findById(100).orElseThrow();
        assertThat(stored.messageId()).isEqualTo(100);
        assertThat(stored.channelId()).isEqualTo(SCORES_CHANNEL);
        assertThat(stored.playerId()).isEqualTo(player);
        assertThat(stored.postedAt()).isEqualTo(POSTED);
        assertThat(stored.editedAt()).isNull();
        assertThat(stored.revisionAt()).as("generated from posted_at").isEqualTo(POSTED);
        assertThat(stored.parseIssues()).isEmpty();
        assertThat(stored.parserSetVersion()).isEqualTo("0.1.0");
        assertThat(stored.createdAt()).isNotNull().isEqualTo(stored.updatedAt());
        assertThat(messages.findById(200)).isEmpty();
    }

    @Test
    void anEditedMessageAndItsIssuesRoundTrip() {
        messages.insertIfAbsent(message(100, EDITED, ISSUES));

        GameMessage stored = messages.findById(100).orElseThrow();
        assertThat(stored.editedAt()).isEqualTo(EDITED);
        assertThat(stored.revisionAt()).as("generated from edited_at").isEqualTo(EDITED);
        assertThat(stored.parseIssues()).isEqualTo(ISSUES);
    }

    @Test
    void storesIssuesAsExactlyTheContractFields() throws Exception {
        messages.insertIfAbsent(message(100, null, ISSUES));
        String json = jdbc.queryForObject("SELECT parse_issues::text FROM game_messages", String.class);
        assertThat(objectMapper.readTree(json)).isEqualTo(objectMapper.readTree("""
                [{"game": "tradle", "position": 2, "severity": "error", "reason": "grid_row_count"},
                 {"game": "maptap", "position": 0, "severity": "warning", "reason": "synthetic_warning"}]"""));
    }

    @Test
    void aSecondInsertOfTheSameMessageChangesNothing() {
        messages.insertIfAbsent(message(100, null, List.of()));
        GameMessage original = messages.findById(100).orElseThrow();

        assertThat(messages.insertIfAbsent(message(100, EDITED, ISSUES))).isFalse();

        assertThat(messages.findById(100)).contains(original);
    }

    // --- Revision updates ---------------------------------------------------------------------

    @Test
    void updateRevisionChangesOnlyTheRevisionIssuesAndVersion() {
        messages.insertIfAbsent(message(100, null, List.of()));
        jdbc.update("UPDATE game_messages SET created_at = ?, updated_at = ?", T0.minusDays(1), T0.minusDays(1));

        messages.updateRevision(100, EDITED, ISSUES, "0.2.0");

        GameMessage stored = messages.findById(100).orElseThrow();
        assertThat(stored.editedAt()).isEqualTo(EDITED);
        assertThat(stored.revisionAt()).isEqualTo(EDITED);
        assertThat(stored.parseIssues()).isEqualTo(ISSUES);
        assertThat(stored.parserSetVersion()).isEqualTo("0.2.0");
        assertThat(stored.updatedAt()).isAfter(T0.toInstant());
        // Identity, author, channel, submission time and creation time are untouched.
        assertThat(stored.messageId()).isEqualTo(100);
        assertThat(stored.playerId()).isEqualTo(player);
        assertThat(stored.channelId()).isEqualTo(SCORES_CHANNEL);
        assertThat(stored.postedAt()).isEqualTo(POSTED);
        assertThat(stored.createdAt()).isEqualTo(T0.minusDays(1).toInstant());
    }

    @Test
    void updateRevisionOfAnUnknownMessageFails() {
        assertThatThrownBy(() -> messages.updateRevision(999, EDITED, List.of(), "0.2.0"))
                .isInstanceOf(JdbcUpdateAffectedIncorrectNumberOfRowsException.class);
    }

    // --- Strict reading of stored issues ------------------------------------------------------

    /**
     * Stored issues outside the exact D23 shape fail loudly instead of being dropped, defaulted
     * or coerced. "SECRET" stands for content that must never appear in an exception.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "[{\"game\": \"maptap\", \"position\": 0, \"severity\": \"error\", \"reason\": \"x\", \"detail\": \"SECRET\"}]",
            "[{\"game\": \"maptap\", \"severity\": \"error\", \"reason\": \"SECRET\"}]",
            "[{\"game\": \"maptap\", \"position\": null, \"severity\": \"error\", \"reason\": \"SECRET\"}]",
            "[{\"game\": \"maptap\", \"position\": 0, \"severity\": \"error\", \"reason\": null}]",
            "[{\"game\": null, \"position\": 0, \"severity\": \"error\", \"reason\": \"SECRET\"}]",
            "[{\"game\": \"maptap\", \"position\": 0, \"reason\": \"SECRET\"}]",
            "[{\"game\": \"maptap\", \"position\": \"0\", \"severity\": \"error\", \"reason\": \"SECRET\"}]",
            "[{\"game\": \"maptap\", \"position\": 1.5, \"severity\": \"error\", \"reason\": \"SECRET\"}]",
            "[{\"game\": \"maptap\", \"position\": true, \"severity\": \"error\", \"reason\": \"SECRET\"}]",
            "[{\"game\": \"maptap\", \"position\": -1, \"severity\": \"error\", \"reason\": \"SECRET\"}]",
            "[{\"game\": 5, \"position\": 0, \"severity\": \"error\", \"reason\": \"SECRET\"}]",
            "[{\"game\": \"maptap\", \"position\": 0, \"severity\": \"error\", \"reason\": 7}]",
            "[{\"game\": \"maptap\", \"position\": 0, \"severity\": \"fatal\", \"reason\": \"SECRET\"}]",
            "[{\"game\": \"maptap\", \"position\": 0, \"severity\": 0, \"reason\": \"SECRET\"}]",
            "[null]",
            "[\"SECRET\"]"})
    void storedIssuesOutsideTheContractFailLoudlyWithoutQuotingThem(String stored) {
        messages.insertIfAbsent(message(100, null, List.of()));
        jdbc.update("UPDATE game_messages SET parse_issues = CAST(? AS jsonb)", stored);

        assertThatThrownBy(() -> messages.findById(100))
                .isInstanceOf(DataRetrievalFailureException.class)
                .hasMessageContaining("parse_issues")
                .hasNoCause()
                .message().doesNotContain("SECRET").doesNotContain("maptap");
    }

    // --- Locking ------------------------------------------------------------------------------

    @Test
    void lockingReadRequiresATransaction() {
        messages.insertIfAbsent(message(100, null, List.of()));

        assertThatThrownBy(() -> messages.findByIdForUpdate(100)).isInstanceOf(IllegalTransactionStateException.class);
        assertThat(inTransaction(() -> messages.findByIdForUpdate(100))).get()
                .extracting(GameMessage::messageId).isEqualTo(100L);
        assertThat(inTransaction(() -> messages.findByIdForUpdate(200))).isEmpty();
    }

    /**
     * T1 locks the message and updates it. T2's locking read of the same message waits until T1
     * commits, then sees T1's update.
     */
    @Test
    void aSecondLockingReadWaitsForTheFirstTransaction() throws Exception {
        messages.insertIfAbsent(message(100, null, List.of()));
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            Future<?> first = workers.submit(() -> inTransaction(() -> {
                messages.findByIdForUpdate(100).orElseThrow();
                messages.updateRevision(100, EDITED, ISSUES, "0.2.0");
                locked.countDown();
                release.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
                return null;
            }));
            assertThat(locked.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS)).isTrue();

            Future<Optional<GameMessage>> second = workers.submit(() -> inTransaction(() -> messages.findByIdForUpdate(100)));
            GamesTestData.awaitLockWait(jdbc, second, TIMEOUT);
            assertThat(second.isDone()).as("still waiting while T1 holds the lock").isFalse();
            release.countDown();

            first.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            GameMessage seen = second.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS).orElseThrow();
            assertThat(seen.parserSetVersion()).as("T2 reads T1's committed update").isEqualTo("0.2.0");
            assertThat(seen.revisionAt()).isEqualTo(EDITED);
        } finally {
            release.countDown();
            workers.shutdownNow();
            assertThat(workers.awaitTermination(TIMEOUT.toSeconds(), TimeUnit.SECONDS)).as("worker threads stopped").isTrue();
        }
    }

    // --- Tombstones ---------------------------------------------------------------------------

    @Test
    void aDeletionMayBeRecordedBeforeItsMessageExists() {
        assertThat(messages.isDeleted(100)).isFalse();
        assertThat(messages.recordDeletion(100, POSTED)).isTrue();
        assertThat(messages.isDeleted(100)).isTrue();
        assertThat(messages.findById(100)).isEmpty();
        assertThat(messages.isDeleted(200)).isFalse();
    }

    @Test
    void repeatedDeletionsKeepTheFirstObservation() {
        messages.insertIfAbsent(message(100, null, List.of()));
        messages.recordDeletion(100, POSTED);
        jdbc.update("UPDATE game_message_deletions SET recorded_at = ?", T0);

        assertThat(messages.recordDeletion(100, EDITED)).isFalse();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_message_deletions", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT observed_at FROM game_message_deletions", OffsetDateTime.class).toInstant())
                .as("first observation kept").isEqualTo(POSTED);
        assertThat(jdbc.queryForObject("SELECT recorded_at FROM game_message_deletions", OffsetDateTime.class).toInstant())
                .as("first recording time kept").isEqualTo(T0.toInstant());
    }

    // --- Helpers ------------------------------------------------------------------------------

    private NewGameMessage message(long messageId, Instant editedAt, List<ParseIssue> issues) {
        return new NewGameMessage(messageId, SCORES_CHANNEL, player, POSTED, editedAt, issues, "0.1.0");
    }

    private <T> T inTransaction(Callable<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            try {
                return work.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }
}
