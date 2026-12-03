package com.jake.api.games;

import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Future;

import javax.sql.DataSource;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jake.api.model.games.NewGameMessage;
import com.jake.api.model.games.NewGameResult;
import com.jake.api.model.games.PuzzleId;
import com.jake.api.model.games.ResultMetric;
import com.zaxxer.hikari.HikariDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Synthetic games data for schema tests. Every ID, name and score here is invented.
 *
 * <p>Statements run in autocommit mode (no test-managed transaction), so a statement that a
 * constraint rejects cannot abort the statements after it. Each test starts from empty game
 * tables via {@link #resetGameTables}; the catalog seeds are never deleted.
 */
public final class GamesTestData {

    static final long LEGACY_CHANNEL = 11;
    static final long SCORES_CHANNEL = 12;

    /** A fixed UTC instant; tests offset from it so nothing depends on the clock. */
    static final OffsetDateTime T0 = OffsetDateTime.of(2026, 3, 3, 14, 0, 0, 0, ZoneOffset.UTC);

    static final String MAPTAP_DETAILS = """
            {"rounds": [{"score": 90, "emoji": "🔥"}, {"score": 75, "emoji": "👏"},
                        {"score": 100, "emoji": "🎯"}, {"score": 88, "emoji": "🎓"},
                        {"score": 64, "emoji": "🤨"}]}""";
    static final String GEOHISTORY_DETAILS = """
            {"rounds": [{"symbol": "🟢", "tier": "great"}, {"symbol": "🟡", "tier": "ballpark"},
                        {"symbol": "📜", "tier": "perfect"}, {"symbol": "🟡", "tier": "ballpark"},
                        {"symbol": "🔴", "tier": "off"}]}""";

    private final JdbcTemplate jdbc;

    GamesTestData(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Empties the game tables, after checking (fail closed) that the connection really is the
     * disposable Testcontainers database. The catalog ({@code games}) is kept.
     */
    public static void resetGameTables(JdbcTemplate jdbc, DataSource dataSource, PostgreSQLContainer<?> postgres) {
        String poolUrl;
        try {
            poolUrl = dataSource.unwrap(HikariDataSource.class).getJdbcUrl();
        } catch (SQLException e) {
            throw new IllegalStateException("Refusing to TRUNCATE: cannot identify the connection pool", e);
        }
        String connectionUrl = jdbc.execute((ConnectionCallback<String>) c -> c.getMetaData().getURL());
        String database = jdbc.queryForObject("select current_database()", String.class);
        boolean disposable = postgres.isRunning()
                && postgres.getJdbcUrl().equals(poolUrl)
                && postgres.getJdbcUrl().equals(connectionUrl)
                && postgres.getDatabaseName().equals(database)
                && !Set.of("pwdev", "pwprod").contains(String.valueOf(database).toLowerCase());
        if (!disposable) {
            throw new IllegalStateException("Refusing to TRUNCATE: not connected to the disposable test container");
        }
        jdbc.execute("""
                TRUNCATE game_recaps, game_results, game_message_deletions, game_processing_failures,
                         game_messages, game_channels, game_players RESTART IDENTITY""");
    }

    /** Runs {@code statement} and expects PostgreSQL to reject it with the named constraint. */
    static void assertViolates(String constraint, Runnable statement) {
        assertThatThrownBy(statement::run)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }

    /**
     * Waits (bounded) until some session of the test database is blocked on a lock, and checks
     * that {@code waiter} is still running: the evidence that it is waiting for another
     * transaction rather than finished or failed.
     */
    public static void awaitLockWait(JdbcTemplate jdbc, Future<?> waiter, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            assertThat(waiter.isDone()).as("the second transaction finished instead of waiting").isFalse();
            Integer waiting = jdbc.queryForObject("""
                    SELECT count(*) FROM pg_stat_activity
                    WHERE datname = current_database() AND wait_event_type = 'Lock'""", Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("No session blocked on a lock within " + timeout);
    }

    // --- Repository inputs (synthetic) ------------------------------------------------------

    /** Parses test JSON. Test input only; the repositories use Spring's ObjectMapper. */
    static JsonNode json(String text) {
        try {
            return new ObjectMapper().readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }

    static NewGameMessage newMessage(long messageId, long channelId, long playerId, OffsetDateTime postedAt) {
        return new NewGameMessage(messageId, channelId, playerId, postedAt.toInstant(), null, List.of(), "0.1.0");
    }

    static NewGameResult newMapTap(long messageId, long playerId, LocalDate date, int score) {
        return new NewGameResult(messageId, playerId, "maptap", PuzzleId.ofDate(date), 0,
                new ResultMetric.Score(score, 1000), json(MAPTAP_DETAILS), "maptap/1");
    }

    static NewGameResult newGeoHistory(long messageId, long playerId, LocalDate date, int score) {
        return new NewGameResult(messageId, playerId, "geohistory", PuzzleId.ofDate(date), 0,
                new ResultMetric.Score(score, 1000), json(GEOHISTORY_DETAILS), "geohistory/1");
    }

    /** A Tradle result out of 6; a failure records all 6 attempts. */
    static NewGameResult newTradle(long messageId, long playerId, int number, boolean solved, int attempts) {
        return new NewGameResult(messageId, playerId, "tradle", PuzzleId.ofNumber(number), 0,
                new ResultMetric.Attempts(solved, attempts, 6),
                json(ResultRow.tradle(messageId, playerId, number, solved, attempts).details()), "tradle/1");
    }

    // --- Inserts ---------------------------------------------------------------------------

    void channels() {
        channel(LEGACY_CHANNEL, "legacy");
        channel(SCORES_CHANNEL, "scores");
    }

    void channel(long channelId, String role) {
        jdbc.update("INSERT INTO game_channels (discord_channel_id, role) VALUES (?, ?)", channelId, role);
    }

    /** Inserts a hidden player and returns its surrogate id. */
    long player(long discordUserId) {
        return jdbc.queryForObject(
                "INSERT INTO game_players (discord_user_id) VALUES (?) RETURNING id", Long.class, discordUserId);
    }

    void message(long messageId, long channelId, long playerId, OffsetDateTime postedAt) {
        message(messageId, channelId, playerId, postedAt, null);
    }

    void message(long messageId, long channelId, long playerId, OffsetDateTime postedAt, OffsetDateTime editedAt) {
        jdbc.update("""
                INSERT INTO game_messages (discord_message_id, discord_channel_id, player_id,
                                           posted_at, edited_at, parser_set_version)
                VALUES (?, ?, ?, ?, ?, '0.1.0')""",
                messageId, channelId, playerId, postedAt, editedAt);
    }

    long result(ResultRow row) {
        return jdbc.queryForObject("""
                INSERT INTO game_results (discord_message_id, player_id, game, puzzle_kind, puzzle_key,
                                          puzzle_date, puzzle_number, position, score, max_score,
                                          solved, attempts, max_attempts, details, parser_version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?)
                RETURNING id""",
                Long.class,
                row.messageId(), row.playerId(), row.game(), row.puzzleKind(), row.puzzleKey(),
                row.puzzleDate(), row.puzzleNumber(), row.position(), row.score(), row.maxScore(),
                row.solved(), row.attempts(), row.maxAttempts(), row.details(), row.parserVersion());
    }

    void tombstone(long messageId) {
        jdbc.update("INSERT INTO game_message_deletions (discord_message_id, observed_at) VALUES (?, ?)",
                messageId, T0.plusDays(30));
    }

    void remove(long resultId) {
        jdbc.update("UPDATE game_results SET removed_at = ?, retained_at = NULL WHERE id = ?", T0.plusDays(30), resultId);
    }

    void exclude(long resultId) {
        jdbc.update("UPDATE game_results SET excluded_at = ?, excluded_reason = 'synthetic_test' WHERE id = ?",
                T0.plusDays(30), resultId);
    }

    void retain(long resultId) {
        jdbc.update("UPDATE game_results SET retained_at = coalesce(retained_at, ?) WHERE id = ?",
                T0.plusDays(30), resultId);
    }

    /**
     * One game_results row as the tests insert it. The factories give valid rows; the
     * {@code with...} methods change one aspect so a test can break exactly one rule.
     */
    record ResultRow(long messageId, long playerId, String game, String puzzleKind, String puzzleKey,
                     LocalDate puzzleDate, Integer puzzleNumber, Integer position,
                     Integer score, Integer maxScore, Boolean solved, Integer attempts, Integer maxAttempts,
                     String details, String parserVersion) {

        static ResultRow mapTap(long messageId, long playerId, LocalDate date, int score) {
            return new ResultRow(messageId, playerId, "maptap", "date", date.toString(), date, null, 0,
                    score, 1000, null, null, null, MAPTAP_DETAILS, "maptap/1");
        }

        static ResultRow geoHistory(long messageId, long playerId, LocalDate date, int score) {
            return new ResultRow(messageId, playerId, "geohistory", "date", date.toString(), date, null, 0,
                    score, 1000, null, null, null, GEOHISTORY_DETAILS, "geohistory/1");
        }

        /** A Tradle result out of 6; a failure ({@code solved = false}) records all 6 attempts. */
        static ResultRow tradle(long messageId, long playerId, int number, boolean solved, int attempts) {
            StringBuilder grid = new StringBuilder();
            for (int row = 1; row <= attempts; row++) {
                grid.append(row > 1 ? ", " : "")
                        .append(solved && row == attempts ? "\"🟩🟩🟩🟩🟩\"" : "\"🟩🟨⬜⬜⬜\"");
            }
            return new ResultRow(messageId, playerId, "tradle", "number", Integer.toString(number), null, number, 0,
                    null, null, solved, attempts, 6, "{\"grid\": [" + grid + "]}", "tradle/1");
        }

        ResultRow withGame(String newGame, String newKind) {
            return new ResultRow(messageId, playerId, newGame, newKind, puzzleKey, puzzleDate, puzzleNumber, position,
                    score, maxScore, solved, attempts, maxAttempts, details, parserVersion);
        }

        ResultRow withIdentity(String newKey, LocalDate newDate, Integer newNumber) {
            return new ResultRow(messageId, playerId, game, puzzleKind, newKey, newDate, newNumber, position,
                    score, maxScore, solved, attempts, maxAttempts, details, parserVersion);
        }

        ResultRow withPosition(Integer newPosition) {
            return new ResultRow(messageId, playerId, game, puzzleKind, puzzleKey, puzzleDate, puzzleNumber, newPosition,
                    score, maxScore, solved, attempts, maxAttempts, details, parserVersion);
        }

        ResultRow withScore(Integer newScore, Integer newMaxScore) {
            return new ResultRow(messageId, playerId, game, puzzleKind, puzzleKey, puzzleDate, puzzleNumber, position,
                    newScore, newMaxScore, solved, attempts, maxAttempts, details, parserVersion);
        }

        ResultRow withAttempts(Boolean newSolved, Integer newAttempts, Integer newMaxAttempts) {
            return new ResultRow(messageId, playerId, game, puzzleKind, puzzleKey, puzzleDate, puzzleNumber, position,
                    score, maxScore, newSolved, newAttempts, newMaxAttempts, details, parserVersion);
        }

        ResultRow withDetails(String newDetails) {
            return new ResultRow(messageId, playerId, game, puzzleKind, puzzleKey, puzzleDate, puzzleNumber, position,
                    score, maxScore, solved, attempts, maxAttempts, newDetails, parserVersion);
        }

        ResultRow withPlayer(long newPlayerId) {
            return new ResultRow(messageId, newPlayerId, game, puzzleKind, puzzleKey, puzzleDate, puzzleNumber, position,
                    score, maxScore, solved, attempts, maxAttempts, details, parserVersion);
        }
    }
}
