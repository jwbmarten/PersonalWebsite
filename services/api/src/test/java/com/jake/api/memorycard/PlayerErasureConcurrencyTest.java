package com.jake.api.memorycard;

import static com.jake.api.memorycard.IngestFixtures.ALICE;
import static com.jake.api.memorycard.IngestFixtures.BOB;
import static com.jake.api.memorycard.IngestFixtures.DAY;
import static com.jake.api.memorycard.IngestFixtures.T0;
import static com.jake.api.memorycard.IngestFixtures.mapTap;
import static com.jake.api.memorycard.IngestFixtures.message;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Erasure against concurrent ingestion of the same author (V6, D65). The serialization point is
 * the author's player row: ingestion reads it FOR SHARE before any message-row lock, erasure
 * locks it FOR UPDATE before deleting anything. As in {@link IngestConcurrencyTest}, the test
 * holds the contended lock itself and queues the competitors in a known order, so each
 * interleaving is reproduced deterministically.
 */
class PlayerErasureConcurrencyTest extends MemorycardDatabaseTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final long NEWCOMER = 3003;

    @Autowired PlatformTransactionManager transactionManager;

    private final ExecutorService pool = Executors.newFixedThreadPool(6);

    @AfterEach
    void stopPool() {
        pool.shutdownNow();
    }

    /** Runs {@code lock} in its own transaction and keeps it open until the latch is released. */
    private CountDownLatch hold(Runnable lock) throws InterruptedException {
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            lock.run();
            locked.countDown();
            try {
                release.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        assertThat(locked.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS)).isTrue();
        return release;
    }

    private CountDownLatch holdPlayerRow(long discordUserId) throws InterruptedException {
        return hold(() -> jdbc.queryForObject(
                "SELECT id FROM game_players WHERE discord_user_id = ? FOR UPDATE", Long.class, discordUserId));
    }

    private void awaitWaiters(int count, Future<?>... waiters) throws InterruptedException {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        while (System.nanoTime() < deadline) {
            for (Future<?> waiter : waiters) {
                assertThat(waiter.isDone()).as("a request finished instead of waiting for the lock").isFalse();
            }
            Integer waiting = jdbc.queryForObject("""
                    SELECT count(*) FROM pg_stat_activity
                    WHERE datname = current_database() AND wait_event_type = 'Lock'""", Integer.class);
            if (waiting != null && waiting >= count) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("Fewer than " + count + " sessions blocked on a lock within " + TIMEOUT);
    }

    private Future<IngestApi.Outcome> ingestAsync(IngestService.MessageInput message) {
        return pool.submit(() -> put(message));
    }

    private Future<AdminApi.Erasure> eraseAsync(long discordUserId) {
        return pool.submit(() -> admin.erasePlayer(discordUserId, new AdminApi.PlayerErasure(Long.toString(discordUserId))));
    }

    private int storedMessagesOf(long discordUserId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM game_messages m JOIN game_players p ON p.id = m.player_id
                WHERE p.discord_user_id = ?""", Integer.class, discordUserId);
    }

    @Test
    void anIngestionInFlightCommitsFirstAndIsThenErasedWithTheRest() throws Exception {
        put(message(100, ALICE, T0, mapTap(0, DAY, 821)));
        CountDownLatch release = holdPlayerRow(ALICE);
        Future<IngestApi.Outcome> ingestion = ingestAsync(message(101, ALICE, T0.plusSeconds(60), mapTap(0, DAY.plusDays(1), 700)));
        awaitWaiters(1, ingestion);
        Future<AdminApi.Erasure> erasure = eraseAsync(ALICE);
        awaitWaiters(2, ingestion, erasure);
        release.countDown();

        assertThat(ingestion.get(10, TimeUnit.SECONDS).status()).isEqualTo("created");
        AdminApi.Erasure erased = erasure.get(10, TimeUnit.SECONDS);
        assertThat(erased.messages()).isEqualTo(2); // including the message that committed first
        assertThat(storedMessagesOf(ALICE)).isZero();
        assertThat(counted()).isEmpty();
    }

    @Test
    void anIngestionThatWaitsForAnErasureStoresNothing() throws Exception {
        put(message(100, ALICE, T0, mapTap(0, DAY, 821)));
        put(message(200, BOB, T0, mapTap(0, DAY, 900)));
        CountDownLatch release = holdPlayerRow(ALICE);
        Future<AdminApi.Erasure> erasure = eraseAsync(ALICE);
        awaitWaiters(1, erasure);
        Future<IngestApi.Outcome> ingestion = ingestAsync(message(101, ALICE, T0.plusSeconds(60), mapTap(0, DAY.plusDays(1), 700)));
        awaitWaiters(2, erasure, ingestion);
        release.countDown();

        assertThat(erasure.get(10, TimeUnit.SECONDS).messages()).isEqualTo(1);
        IngestApi.Outcome outcome = ingestion.get(10, TimeUnit.SECONDS);
        assertThat(outcome.status()).isEqualTo("ignored");
        assertThat(outcome.confirmedGames()).isEmpty();
        assertThat(storedMessagesOf(ALICE)).isZero();
        assertThat(counted()).containsExactly("1002 maptap 2026-03-03 900");
    }

    @Test
    void aNewAuthorRacingAnErasureOfTheSameUserEndsErasedWhicheverWins() throws Exception {
        // The gate inserts the newcomer's row without committing, so both the erasure's and the
        // ingestion's inserts wait for it; once it commits, they compete for the row lock.
        CountDownLatch release = hold(() -> jdbc.update("INSERT INTO game_players (discord_user_id) VALUES (?)", NEWCOMER));
        Future<AdminApi.Erasure> erasure = eraseAsync(NEWCOMER);
        awaitWaiters(1, erasure);
        Future<IngestApi.Outcome> ingestion = ingestAsync(message(300, NEWCOMER, T0, mapTap(0, DAY, 600)));
        awaitWaiters(2, erasure, ingestion);
        release.countDown();

        AdminApi.Erasure erased = erasure.get(10, TimeUnit.SECONDS);
        IngestApi.Outcome outcome = ingestion.get(10, TimeUnit.SECONDS);
        assertThat(outcome.status()).isIn("created", "ignored");
        // Whichever committed first, nothing of the newcomer is left and the row is erased.
        assertThat(erased.messages()).isEqualTo(outcome.status().equals("created") ? 1 : 0);
        assertThat(storedMessagesOf(NEWCOMER)).isZero();
        assertThat(jdbc.queryForObject("SELECT erased_at IS NOT NULL FROM game_players WHERE discord_user_id = ?",
                Boolean.class, NEWCOMER)).isTrue();
        assertThat(put(message(301, NEWCOMER, T0.plusSeconds(60), mapTap(0, DAY, 650))).status()).isEqualTo("ignored");
    }
}
