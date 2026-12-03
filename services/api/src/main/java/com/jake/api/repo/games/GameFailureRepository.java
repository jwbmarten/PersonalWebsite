package com.jake.api.repo.games;

import static com.jake.api.repo.games.GamesJdbc.instant;

import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.jake.api.model.games.ProcessingFailure;

/**
 * The processing-failure ledger (codes only). Memorycard records a failure, the checkpoint may
 * then pass the message, and a later successful ingestion or deletion resolves it.
 *
 * <p>Times use the database's {@code now()}: audit only, never precedence.
 */
@Repository
public class GameFailureRepository {

    private static final String COLUMNS = """
            discord_message_id, discord_channel_id, error_code, attempts, first_failed_at,
            last_failed_at, resolved_at""";

    private static final RowMapper<ProcessingFailure> FAILURE = (rs, rowNum) -> new ProcessingFailure(
            rs.getLong("discord_message_id"),
            rs.getLong("discord_channel_id"),
            rs.getString("error_code"),
            rs.getInt("attempts"),
            instant(rs, "first_failed_at"),
            instant(rs, "last_failed_at"),
            instant(rs, "resolved_at"));

    private final NamedParameterJdbcTemplate jdbc;

    public GameFailureRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Records a failure, or another attempt of an existing one: the count goes up, the code is
     * replaced, and a resolved failure opens again. The first failure time is kept.
     */
    public ProcessingFailure record(long messageId, long channelId, String errorCode) {
        return jdbc.queryForObject("""
                INSERT INTO game_processing_failures (discord_message_id, discord_channel_id, error_code,
                                                      first_failed_at, last_failed_at)
                VALUES (:messageId, :channelId, :errorCode, now(), now())
                ON CONFLICT (discord_message_id) DO UPDATE
                SET error_code     = EXCLUDED.error_code,
                    attempts       = game_processing_failures.attempts + 1,
                    last_failed_at = greatest(game_processing_failures.last_failed_at, now()),
                    resolved_at    = NULL
                RETURNING\s""" + COLUMNS,
                new MapSqlParameterSource()
                        .addValue("messageId", messageId)
                        .addValue("channelId", channelId)
                        .addValue("errorCode", errorCode),
                FAILURE);
    }

    /** Resolves the message's open failure, if any. Returns whether one was resolved. */
    public boolean resolve(long messageId) {
        return jdbc.update("""
                UPDATE game_processing_failures SET resolved_at = now()
                WHERE discord_message_id = :messageId AND resolved_at IS NULL""",
                Map.of("messageId", messageId)) == 1;
    }

    /** Open failures, oldest message first. */
    public List<ProcessingFailure> findOpen() {
        return jdbc.query("SELECT " + COLUMNS + " FROM game_processing_failures WHERE resolved_at IS NULL "
                + "ORDER BY discord_message_id", FAILURE);
    }

    public List<ProcessingFailure> findAll() {
        return jdbc.query("SELECT " + COLUMNS + " FROM game_processing_failures ORDER BY discord_message_id", FAILURE);
    }
}
