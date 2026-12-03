package com.jake.api.repo.games;

import static com.jake.api.repo.games.GamesJdbc.code;
import static com.jake.api.repo.games.GamesJdbc.instant;
import static com.jake.api.repo.games.GamesJdbc.metric;
import static com.jake.api.repo.games.GamesJdbc.puzzle;
import static com.jake.api.repo.games.GamesJdbc.readTree;
import static com.jake.api.repo.games.GamesJdbc.writeJson;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.JdbcUpdateAffectedIncorrectNumberOfRowsException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jake.api.model.games.GameResult;
import com.jake.api.model.games.NewGameResult;
import com.jake.api.model.games.PuzzleId;
import com.jake.api.model.games.ResultMetric;

/**
 * Stored results and their lifecycle columns. These are building blocks: deciding which of a
 * message's results to refresh, retain or remove is the Phase 4a.2 reconciliation service's job
 * (R3, R4). Owner exclusion (R7) is a separate, explicit write.
 *
 * <p>Lifecycle times use the database's {@code now()}: the start of the current transaction,
 * the same for every row one reconciliation touches. It is an audit time only, not monotonic
 * across concurrent transactions, and never used for precedence or stale-revision decisions.
 */
@Repository
public class GameResultRepository {

    private static final String SELECT = """
            SELECT id, discord_message_id, player_id, game, puzzle_kind, puzzle_key, puzzle_date,
                   puzzle_number, position, score, max_score, solved, attempts, max_attempts,
                   details, parser_version, retained_at, removed_at, excluded_at, excluded_reason,
                   created_at, updated_at
            FROM game_results
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public GameResultRepository(NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /**
     * Inserts the result, or refreshes the message's existing result for the same (game,
     * puzzle). Returns its ID, which a refresh keeps.
     *
     * <p>A refresh replaces the metric, details, parser version and position, and clears
     * {@code retained_at} and {@code removed_at}. It keeps the ID, identity, {@code created_at}
     * and any owner exclusion, and it does not touch the message's tombstone, so a refreshed
     * result can still be inactive (excluded or deleted).
     *
     * @throws DataIntegrityViolationException if the existing result belongs to a different
     *         player (never re-attributed), or, on insert, if the player is not the message's author
     */
    public long upsert(NewGameResult result) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("messageId", result.messageId())
                .addValue("playerId", result.playerId())
                .addValue("game", result.game())
                .addValue("puzzleKind", code(result.puzzle().kind()))
                .addValue("puzzleKey", result.puzzle().key())
                .addValue("position", result.position())
                .addValue("details", writeJson(objectMapper, "details", result.details()))
                .addValue("parserVersion", result.parserVersion());
        switch (result.puzzle()) {
            case PuzzleId.DatePuzzle date -> params.addValue("puzzleDate", date.date()).addValue("puzzleNumber", null);
            case PuzzleId.NumberPuzzle number -> params.addValue("puzzleDate", null).addValue("puzzleNumber", number.number());
        }
        switch (result.metric()) {
            case ResultMetric.Score score -> params
                    .addValue("score", score.score()).addValue("maxScore", score.maxScore())
                    .addValue("solved", null).addValue("attempts", null).addValue("maxAttempts", null);
            case ResultMetric.Attempts attempts -> params
                    .addValue("score", null).addValue("maxScore", null)
                    .addValue("solved", attempts.solved()).addValue("attempts", attempts.attempts())
                    .addValue("maxAttempts", attempts.maxAttempts());
        }

        List<Long> ids = jdbc.queryForList("""
                INSERT INTO game_results (discord_message_id, player_id, game, puzzle_kind, puzzle_key,
                                          puzzle_date, puzzle_number, position, score, max_score,
                                          solved, attempts, max_attempts, details, parser_version)
                VALUES (:messageId, :playerId, :game, :puzzleKind, :puzzleKey,
                        :puzzleDate, :puzzleNumber, :position, :score, :maxScore,
                        :solved, :attempts, :maxAttempts, CAST(:details AS jsonb), :parserVersion)
                ON CONFLICT ON CONSTRAINT game_results_message_puzzle_key DO UPDATE
                SET position       = EXCLUDED.position,
                    score          = EXCLUDED.score,
                    max_score      = EXCLUDED.max_score,
                    solved         = EXCLUDED.solved,
                    attempts       = EXCLUDED.attempts,
                    max_attempts   = EXCLUDED.max_attempts,
                    details        = EXCLUDED.details,
                    parser_version = EXCLUDED.parser_version,
                    retained_at    = NULL,
                    removed_at     = NULL,
                    updated_at     = now()
                WHERE game_results.player_id = EXCLUDED.player_id
                RETURNING id""", params, Long.class);
        if (ids.isEmpty()) {
            throw new DataIntegrityViolationException(
                    "The message's existing result for this game and puzzle belongs to a different player");
        }
        return ids.get(0);
    }

    /** Every result of the message, active or not (retained, removed, excluded), by game and puzzle key. */
    public List<GameResult> findByMessage(long messageId) {
        return jdbc.query(SELECT + "WHERE discord_message_id = :messageId ORDER BY game, puzzle_key",
                Map.of("messageId", messageId), this::result);
    }

    /** Every result of these messages, active or not, by message, game and puzzle key. */
    public List<GameResult> findByMessages(Collection<Long> messageIds) {
        if (messageIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query(SELECT + "WHERE discord_message_id IN (:messageIds) ORDER BY discord_message_id, game, puzzle_key",
                Map.of("messageIds", messageIds), this::result);
    }

    public Optional<GameResult> findById(long resultId) {
        return jdbc.query(SELECT + "WHERE id = :id", Map.of("id", resultId), this::result).stream().findFirst();
    }

    /**
     * The owner's manual exclusion (R7), with a reason. Excluding again replaces the reason and
     * keeps the first exclusion time. Returns whether the result exists.
     */
    public boolean exclude(long resultId, String reason) {
        return jdbc.update("""
                UPDATE game_results
                SET excluded_at = coalesce(excluded_at, now()), excluded_reason = :reason, updated_at = now()
                WHERE id = :id""",
                new MapSqlParameterSource().addValue("id", resultId).addValue("reason", reason)) == 1;
    }

    /** Lifts the owner's exclusion. Returns whether the result exists. */
    public boolean include(long resultId) {
        return jdbc.update("""
                UPDATE game_results
                SET excluded_at = NULL, excluded_reason = NULL, updated_at = now()
                WHERE id = :id""", Map.of("id", resultId)) == 1;
    }

    /**
     * Marks the result retained from an earlier revision, keeping the first retention time if
     * it is already retained. A removed result cannot be retained: the database rejects it
     * ({@code game_results_retained_not_removed}).
     *
     * @throws JdbcUpdateAffectedIncorrectNumberOfRowsException if there is no such result
     */
    public void markRetained(long resultId) {
        updateOne("""
                UPDATE game_results
                SET retained_at = coalesce(retained_at, now()), updated_at = now()
                WHERE id = :id""", resultId);
    }

    /**
     * Marks the result removed (keeping the first removal time) and clears {@code retained_at},
     * since a result is never both. Exclusion is untouched.
     *
     * @throws JdbcUpdateAffectedIncorrectNumberOfRowsException if there is no such result
     */
    public void markRemoved(long resultId) {
        updateOne("""
                UPDATE game_results
                SET removed_at = coalesce(removed_at, now()), retained_at = NULL, updated_at = now()
                WHERE id = :id""", resultId);
    }

    private void updateOne(String sql, long resultId) {
        int rows = jdbc.update(sql, Map.of("id", resultId));
        if (rows != 1) {
            throw new JdbcUpdateAffectedIncorrectNumberOfRowsException(sql, 1, rows);
        }
    }

    private GameResult result(ResultSet rs, int rowNum) throws SQLException {
        return new GameResult(
                rs.getLong("id"),
                rs.getLong("discord_message_id"),
                rs.getLong("player_id"),
                rs.getString("game"),
                puzzle(rs),
                rs.getInt("position"),
                metric(rs),
                readTree(objectMapper, "game_results.details", rs.getString("details")),
                rs.getString("parser_version"),
                instant(rs, "retained_at"),
                instant(rs, "removed_at"),
                instant(rs, "excluded_at"),
                rs.getString("excluded_reason"),
                instant(rs, "created_at"),
                instant(rs, "updated_at"));
    }
}
