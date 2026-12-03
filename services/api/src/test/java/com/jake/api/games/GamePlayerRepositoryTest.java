package com.jake.api.games;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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
import com.jake.api.model.games.GamePlayer;
import com.jake.api.repo.games.GamePlayerRepository;

import static com.jake.api.games.GamesTestData.T0;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ResourceLock("games-schema-data")
class GamePlayerRepositoryTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PostgreSQLContainer<?> postgres;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired GamePlayerRepository players;

    @BeforeEach
    void freshGameTables() {
        GamesTestData.resetGameTables(jdbc, dataSource, postgres);
    }

    @Test
    void createsAHiddenPlayerOnceAndThenReturnsItUnchanged() {
        GamePlayer created = players.findOrCreate(1001);
        assertThat(created.id()).isPositive();
        assertThat(created.discordUserId()).isEqualTo(1001);
        assertThat(created.isPublic()).isFalse();
        assertThat(created.publicName()).isNull();
        assertThat(created.publicSlug()).isNull();
        assertThat(created.consentUpdatedAt()).isNull();
        assertThat(created.createdAt()).isNotNull().isEqualTo(created.updatedAt());

        assertThat(players.findOrCreate(1001)).isEqualTo(created);
        assertThat(players.findByDiscordUserId(1001)).contains(created);
        assertThat(players.findOrCreate(1002).id()).isNotEqualTo(created.id());
        assertThat(count()).isEqualTo(2);
    }

    @Test
    void neverChangesAnExistingPlayersVisibilityOrConsent() {
        long id = players.findOrCreate(1001).id();
        OffsetDateTime consent = OffsetDateTime.parse("2026-03-01T10:00:00.123456Z");
        jdbc.update("""
                UPDATE game_players SET is_public = true, public_name = 'Synthetic Player', public_slug = 'synthetic-player',
                                        consent_updated_at = ?, updated_at = ?
                WHERE id = ?""", consent, T0, id);
        GamePlayer before = players.findByDiscordUserId(1001).orElseThrow();

        GamePlayer again = players.findOrCreate(1001);

        assertThat(again).isEqualTo(before);
        assertThat(again.isPublic()).isTrue();
        assertThat(again.publicName()).isEqualTo("Synthetic Player");
        assertThat(again.consentUpdatedAt()).isEqualTo(consent.toInstant());
        assertThat(again.updatedAt()).isEqualTo(T0.toInstant());
    }

    @Test
    void findsNothingForAnUnknownUser() {
        assertThat(players.findByDiscordUserId(9999)).isEmpty();
    }

    /**
     * T1 creates the player in an open transaction. T2's findOrCreate blocks on T1's
     * uncommitted row, and once T1 commits it returns T1's row: no unique-violation error.
     */
    @Test
    void aConcurrentCreateWaitsAndThenReturnsTheCommittedPlayer() throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch created = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            Future<Long> first = workers.submit(() -> inTransaction(false, () -> {
                long id = players.findOrCreate(1001).id();
                created.countDown();
                release.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
                return id;
            }));
            assertThat(created.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS)).isTrue();

            Future<Long> second = workers.submit(() -> inTransaction(false, () -> players.findOrCreate(1001).id()));
            GamesTestData.awaitLockWait(jdbc, second, TIMEOUT);
            release.countDown();

            long firstId = first.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            assertThat(second.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS)).isEqualTo(firstId);
            assertThat(count()).isEqualTo(1);
        } finally {
            release.countDown();
            shutDown(workers);
        }
    }

    /** If T1 rolls back instead, the waiting T2 creates the player itself. */
    @Test
    void aConcurrentCreateInsertsItselfWhenTheFirstRollsBack() throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch created = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            Future<Long> first = workers.submit(() -> inTransaction(true, () -> {
                long id = players.findOrCreate(1001).id();
                created.countDown();
                release.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
                return id;
            }));
            assertThat(created.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS)).isTrue();

            Future<Long> second = workers.submit(() -> inTransaction(false, () -> players.findOrCreate(1001).id()));
            GamesTestData.awaitLockWait(jdbc, second, TIMEOUT);
            release.countDown();

            long rolledBackId = first.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            long secondId = second.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            assertThat(secondId).isNotEqualTo(rolledBackId);
            assertThat(players.findByDiscordUserId(1001)).get().extracting(GamePlayer::id).isEqualTo(secondId);
            assertThat(count()).isEqualTo(1);
        } finally {
            release.countDown();
            shutDown(workers);
        }
    }

    private int count() {
        return jdbc.queryForObject("SELECT count(*) FROM game_players", Integer.class);
    }

    private <T> T inTransaction(boolean rollback, java.util.concurrent.Callable<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            if (rollback) {
                status.setRollbackOnly();
            }
            try {
                return work.call();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static void shutDown(ExecutorService workers) throws InterruptedException {
        workers.shutdownNow();
        assertThat(workers.awaitTermination(TIMEOUT.toSeconds(), TimeUnit.SECONDS)).as("worker threads stopped").isTrue();
    }
}
