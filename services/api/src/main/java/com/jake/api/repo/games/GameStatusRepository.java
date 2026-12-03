package com.jake.api.repo.games;

import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Aggregate counts for Memorycard's {@code status} command. Counts and message IDs only: no
 * content, no user IDs. Messages with a tombstone are left out everywhere.
 */
@Repository
public class GameStatusRepository {

    /** Per-channel figures. {@code newestResultMessageId} is the "newest stored result" marker. */
    public record ChannelCounts(long channelId, long messages, Long newestResultMessageId, long needsReview) {
    }

    public record Totals(long countedResults, long activeResults, long tombstones, long openFailures,
                         long failuresNeedingAttention) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    public GameStatusRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<ChannelCounts> channelCounts() {
        return jdbc.query("""
                SELECT c.discord_channel_id,
                       (SELECT count(*) FROM game_messages m
                        WHERE m.discord_channel_id = c.discord_channel_id
                          AND NOT EXISTS (SELECT 1 FROM game_message_deletions d
                                          WHERE d.discord_message_id = m.discord_message_id)) AS messages,
                       (SELECT max(r.discord_message_id) FROM game_results r
                        JOIN game_messages m ON m.discord_message_id = r.discord_message_id
                        WHERE m.discord_channel_id = c.discord_channel_id
                          AND r.removed_at IS NULL AND r.excluded_at IS NULL
                          AND NOT EXISTS (SELECT 1 FROM game_message_deletions d
                                          WHERE d.discord_message_id = m.discord_message_id)) AS newest_result,
                       (SELECT count(*) FROM game_messages m
                        WHERE m.discord_channel_id = c.discord_channel_id
                          AND jsonb_path_exists(m.parse_issues, '$[*] ? (@.severity == "error")')
                          AND NOT EXISTS (SELECT 1 FROM game_message_deletions d
                                          WHERE d.discord_message_id = m.discord_message_id)) AS needs_review
                FROM game_channels c
                ORDER BY c.discord_channel_id""",
                (rs, rowNum) -> new ChannelCounts(rs.getLong("discord_channel_id"), rs.getLong("messages"),
                        rs.getObject("newest_result", Long.class), rs.getLong("needs_review")));
    }

    /** {@code attemptsForAttention}: open failures with at least this many attempts need the owner. */
    public Totals totals(int attemptsForAttention) {
        return jdbc.queryForObject("""
                SELECT (SELECT count(*) FROM counted_game_results) AS counted,
                       (SELECT count(*) FROM game_results r
                        WHERE r.removed_at IS NULL AND r.excluded_at IS NULL
                          AND NOT EXISTS (SELECT 1 FROM game_message_deletions d
                                          WHERE d.discord_message_id = r.discord_message_id)) AS active,
                       (SELECT count(*) FROM game_message_deletions) AS tombstones,
                       (SELECT count(*) FROM game_processing_failures WHERE resolved_at IS NULL) AS open_failures,
                       (SELECT count(*) FROM game_processing_failures
                        WHERE resolved_at IS NULL AND attempts >= :attempts) AS attention""",
                Map.of("attempts", attemptsForAttention),
                (rs, rowNum) -> new Totals(rs.getLong("counted"), rs.getLong("active"), rs.getLong("tombstones"),
                        rs.getLong("open_failures"), rs.getLong("attention")));
    }
}
