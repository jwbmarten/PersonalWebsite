package com.jake.api.games;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.jake.api.TestcontainersConfiguration;
import com.jake.api.model.games.Game;
import com.jake.api.model.games.Game.EpochStatus;
import com.jake.api.model.games.Game.PrimaryMetric;
import com.jake.api.model.games.PuzzleKind;
import com.jake.api.repo.games.GameCatalogRepository;

import static org.assertj.core.api.Assertions.assertThat;

/** Catalog mapping. Read only; the one temporary catalog row is rolled back. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ResourceLock("games-schema-data")
class GameCatalogRepositoryTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired GameCatalogRepository catalog;

    @Test
    void mapsTheSeededGamesInDisplayOrder() {
        assertThat(catalog.findAll()).containsExactly(
                new Game("maptap", "MapTap", PuzzleKind.DATE, PrimaryMetric.SCORE, true, 1000, null, null, null, 1, 1, true),
                new Game("geohistory", "GeoHistory", PuzzleKind.DATE, PrimaryMetric.SCORE, true, 1000, null, null, null, 1, 2, true),
                new Game("tradle", "Tradle", PuzzleKind.NUMBER, PrimaryMetric.ATTEMPTS, false, null, 6,
                        LocalDate.of(2022, 3, 7), EpochStatus.OBSERVED, 1, 3, true));
    }

    @Test
    void findsOneGameBySlug() {
        assertThat(catalog.findBySlug("tradle")).get().extracting(Game::puzzleEpoch).isEqualTo(LocalDate.of(2022, 3, 7));
        assertThat(catalog.findBySlug("no_such_game")).isEmpty();
    }

    @Test
    void mapsAChallengeGameAndListsInactiveGames() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.update("""
                    INSERT INTO games (slug, display_name, puzzle_kind, primary_metric, higher_is_better, sort_order, active)
                    VALUES ('synthetic_challenge', 'Synthetic Challenge', 'challenge', 'score', true, 99, false)""");

            assertThat(catalog.findAll()).last().isEqualTo(new Game("synthetic_challenge", "Synthetic Challenge",
                    PuzzleKind.CHALLENGE, PrimaryMetric.SCORE, true, null, null, null, null, 1, 99, false));
        });
        assertThat(catalog.findAll()).hasSize(3);
    }
}
