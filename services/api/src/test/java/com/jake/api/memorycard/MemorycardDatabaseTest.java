package com.jake.api.memorycard;

import static com.jake.api.memorycard.IngestFixtures.LEGACY_CHANNEL;
import static com.jake.api.memorycard.IngestFixtures.SCORES_CHANNEL;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import com.jake.api.TestcontainersConfiguration;
import com.jake.api.games.GamesTestData;

/**
 * Shared setup for the Memorycard tests that need PostgreSQL: a disposable Testcontainers
 * database (decision 8), the internal API enabled with a synthetic token, and empty game tables
 * with the two synthetic channels registered before each test. Subclasses share one Spring
 * context, so one container.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClock.Config.class})
@TestPropertySource(properties = "MEMORYCARD_INGEST_TOKEN=" + MemorycardDatabaseTest.TOKEN)
@ResourceLock("games-schema-data")
abstract class MemorycardDatabaseTest {

    static final String TOKEN = "synthetic-db-test-token-0123456789abcdef";

    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PostgreSQLContainer<?> postgres;
    @Autowired IngestService ingest;
    @Autowired AdminService admin;
    @Autowired TestClock clock;

    @BeforeEach
    void freshGameTables() {
        clock.reset();
        GamesTestData.resetGameTables(jdbc, dataSource, postgres);
        admin.registerChannel(SCORES_CHANNEL, new AdminApi.ChannelRegistration("scores", null, null, null));
        admin.registerChannel(LEGACY_CHANNEL, new AdminApi.ChannelRegistration("legacy",
                Instant.parse("2026-01-01T05:00:00Z"), Instant.parse("2026-03-01T00:00:00Z"), null));
    }

    IngestApi.Outcome put(IngestService.MessageInput message) {
        return ingest.ingest("0.2.0", false, List.of(message)).get(0);
    }

    /** The counted view, as (player Discord ID, game, puzzle key, score or attempts) rows. */
    List<String> counted() {
        return jdbc.query("""
                SELECT p.discord_user_id, c.game, c.puzzle_key, coalesce(c.score, c.attempts) AS value
                FROM counted_game_results c JOIN game_players p ON p.id = c.player_id
                ORDER BY c.game, c.puzzle_key, p.discord_user_id""",
                (rs, n) -> rs.getLong(1) + " " + rs.getString(2) + " " + rs.getString(3) + " " + rs.getInt(4));
    }

    Map<String, Object> resultRow(long messageId, String game, String puzzleKey) {
        return jdbc.queryForMap("""
                SELECT id, position, retained_at, removed_at, excluded_at, updated_at
                FROM game_results WHERE discord_message_id = ? AND game = ? AND puzzle_key = ?""",
                messageId, game, puzzleKey);
    }
}
