package com.jake.api.memorycard;

import static com.jake.api.memorycard.IngestFixtures.ALICE;
import static com.jake.api.memorycard.IngestFixtures.DAY;
import static com.jake.api.memorycard.IngestFixtures.SCORES_CHANNEL;
import static com.jake.api.memorycard.IngestFixtures.T0;
import static com.jake.api.memorycard.IngestFixtures.mapTap;
import static com.jake.api.memorycard.IngestFixtures.message;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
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

import com.jake.api.repo.games.GameMessageRepository;

/**
 * Concurrent work on one message (D26). The test holds the message's advisory lock in its own
 * transaction, queues the competing requests behind it in a known order, then releases it.
 * PostgreSQL grants a contended lock to waiters in queue order, so each interleaving is
 * reproduced deterministically rather than by timing luck.
 */
class IngestConcurrencyTest extends MemorycardDatabaseTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    @Autowired PlatformTransactionManager transactionManager;
    @Autowired GameMessageRepository messages;

    private final ExecutorService pool = Executors.newFixedThreadPool(12);

    @AfterEach
    void stopPool() {
        pool.shutdownNow();
    }

    /** Holds the message's advisory lock until the returned latch is counted down. */
    private CountDownLatch holdLock(long messageId) throws InterruptedException {
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            messages.lock(messageId);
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

    /** Waits until {@code count} sessions are blocked on a lock, and the futures are still running. */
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

    private Future<List<IngestApi.DeletionOutcome>> deleteAsync(long messageId) {
        return pool.submit(() -> ingest.recordDeletions(SCORES_CHANNEL, List.of(messageId), T0.plusSeconds(500), false));
    }

    @Test
    void aDeletionThatCommitsFirstMakesTheFirstIngestionAnswerDeleted() throws Exception {
        CountDownLatch release = holdLock(100);
        Future<List<IngestApi.DeletionOutcome>> deletion = deleteAsync(100);
        awaitWaiters(1, deletion);
        Future<IngestApi.Outcome> ingestion = ingestAsync(message(100, ALICE, T0, mapTap(0, DAY, 821)));
        awaitWaiters(2, deletion, ingestion);
        release.countDown();

        assertThat(deletion.get(10, TimeUnit.SECONDS)).containsExactly(new IngestApi.DeletionOutcome("100", "deleted"));
        IngestApi.Outcome outcome = ingestion.get(10, TimeUnit.SECONDS);
        assertThat(outcome.status()).isEqualTo("deleted");
        assertThat(outcome.confirmedGames()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_messages", Integer.class)).isZero();
        assertThat(counted()).isEmpty();
    }

    @Test
    void anIngestionThatCommitsFirstReportsWhatItCommittedAndTheDeletionSupersedesIt() throws Exception {
        CountDownLatch release = holdLock(100);
        Future<IngestApi.Outcome> ingestion = ingestAsync(message(100, ALICE, T0, mapTap(0, DAY, 821)));
        awaitWaiters(1, ingestion);
        Future<List<IngestApi.DeletionOutcome>> deletion = deleteAsync(100);
        awaitWaiters(2, ingestion, deletion);
        release.countDown();

        IngestApi.Outcome outcome = ingestion.get(10, TimeUnit.SECONDS);
        assertThat(outcome.status()).isEqualTo("created");
        assertThat(outcome.confirmedGames()).containsExactly("maptap"); // true when it committed
        assertThat(deletion.get(10, TimeUnit.SECONDS)).containsExactly(new IngestApi.DeletionOutcome("100", "deleted"));
        assertThat(counted()).isEmpty(); // the deletion now suppresses it
        assertThat(put(message(100, ALICE, T0, mapTap(0, DAY, 821))).status()).isEqualTo("deleted");
    }

    @Test
    void concurrentRevisionsOfOneMessageEndAtTheNewestWhateverTheOrder() throws Exception {
        IngestService.MessageInput older = message(100, ALICE, T0, T0.plusSeconds(60), List.of(mapTap(0, DAY, 700)), List.of());
        IngestService.MessageInput newer = message(100, ALICE, T0, T0.plusSeconds(120), List.of(mapTap(0, DAY, 900)), List.of());

        // Newer first: the older one is stale.
        CountDownLatch release = holdLock(100);
        Future<IngestApi.Outcome> first = ingestAsync(newer);
        awaitWaiters(1, first);
        Future<IngestApi.Outcome> second = ingestAsync(older);
        awaitWaiters(2, first, second);
        release.countDown();
        assertThat(first.get(10, TimeUnit.SECONDS).status()).isEqualTo("created");
        assertThat(second.get(10, TimeUnit.SECONDS).status()).isEqualTo("stale");
        assertThat(counted()).containsExactly("1001 maptap 2026-03-03 900");

        // Older first (a different message): the newer one updates it.
        IngestService.MessageInput older2 = message(200, ALICE, T0, T0.plusSeconds(60), List.of(mapTap(0, DAY.minusDays(1), 700)), List.of());
        IngestService.MessageInput newer2 = message(200, ALICE, T0, T0.plusSeconds(120), List.of(mapTap(0, DAY.minusDays(1), 900)), List.of());
        release = holdLock(200);
        first = ingestAsync(older2);
        awaitWaiters(1, first);
        second = ingestAsync(newer2);
        awaitWaiters(2, first, second);
        release.countDown();
        assertThat(first.get(10, TimeUnit.SECONDS).status()).isEqualTo("created");
        assertThat(second.get(10, TimeUnit.SECONDS).status()).isEqualTo("updated");
        assertThat(counted()).contains("1001 maptap 2026-03-02 900");
    }

    /** A new player's first messages arriving at once: one player row, no errors (READ COMMITTED). */
    @Test
    void manyFirstMessagesFromANewPlayerAtOnceCreateOnePlayer() throws Exception {
        List<Future<IngestApi.Outcome>> futures = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            futures.add(ingestAsync(message(300 + i, ALICE, T0.plusSeconds(i), mapTap(0, DAY.minusDays(i), 500 + i))));
        }
        for (Future<IngestApi.Outcome> future : futures) {
            assertThat(future.get(20, TimeUnit.SECONDS).status()).isEqualTo("created");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_players", Integer.class)).isEqualTo(1);
        assertThat(counted()).hasSize(10);
    }
}
