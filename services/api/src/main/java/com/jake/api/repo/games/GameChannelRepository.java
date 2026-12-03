package com.jake.api.repo.games;

import static com.jake.api.repo.games.GamesJdbc.code;
import static com.jake.api.repo.games.GamesJdbc.fromCode;
import static com.jake.api.repo.games.GamesJdbc.instant;
import static com.jake.api.repo.games.GamesJdbc.longValue;
import static com.jake.api.repo.games.GamesJdbc.requiredString;
import static com.jake.api.repo.games.GamesJdbc.utc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.jake.api.model.games.GameChannel;
import com.jake.api.model.games.NewGameChannel;

/**
 * Channel registration. Registration is insert-only: an existing channel is never modified, so
 * registering again cannot reset its checkpoint, frozen state or configuration. The checkpoint,
 * {@code reactions_since} and freezing each have their own explicit write.
 */
@Repository
public class GameChannelRepository {

    private static final RowMapper<GameChannel> CHANNEL = (rs, rowNum) -> new GameChannel(
            rs.getLong("discord_channel_id"),
            fromCode(GameChannel.Role.class, "game_channels.role", requiredString(rs, "role")),
            instant(rs, "window_start"),
            instant(rs, "window_end"),
            instant(rs, "reactions_since"),
            longValue(rs, "checkpoint_message_id"),
            instant(rs, "frozen_at"),
            instant(rs, "created_at"),
            instant(rs, "updated_at"));

    private static final String SELECT = """
            SELECT discord_channel_id, role, window_start, window_end, reactions_since,
                   checkpoint_message_id, frozen_at, created_at, updated_at
            FROM game_channels
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public GameChannelRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Inserts the channel unless it exists. Returns whether this call created it. */
    public boolean insertIfAbsent(NewGameChannel channel) {
        return jdbc.update("""
                INSERT INTO game_channels (discord_channel_id, role, window_start, window_end, reactions_since)
                VALUES (:channelId, :role, :windowStart, :windowEnd, :reactionsSince)
                ON CONFLICT (discord_channel_id) DO NOTHING""",
                new MapSqlParameterSource()
                        .addValue("channelId", channel.channelId())
                        .addValue("role", code(channel.role()))
                        .addValue("windowStart", utc(channel.windowStart()))
                        .addValue("windowEnd", utc(channel.windowEnd()))
                        .addValue("reactionsSince", utc(channel.reactionsSince()))) == 1;
    }

    public Optional<GameChannel> findById(long channelId) {
        return jdbc.query(SELECT + "WHERE discord_channel_id = :channelId",
                Map.of("channelId", channelId), CHANNEL).stream().findFirst();
    }

    public List<GameChannel> findAll() {
        return jdbc.query(SELECT + "ORDER BY discord_channel_id", CHANNEL);
    }

    /**
     * Moves the checkpoint to {@code messageId}. It never moves backwards unless {@code force}
     * is set; an equal value is accepted. Returns false if the channel does not exist or the
     * move was refused.
     */
    public boolean advanceCheckpoint(long channelId, long messageId, boolean force) {
        return jdbc.update("""
                UPDATE game_channels
                SET checkpoint_message_id = :messageId, updated_at = now()
                WHERE discord_channel_id = :channelId
                  AND (:force OR checkpoint_message_id IS NULL OR checkpoint_message_id <= :messageId)""",
                new MapSqlParameterSource()
                        .addValue("channelId", channelId)
                        .addValue("messageId", messageId)
                        .addValue("force", force)) == 1;
    }

    /** Sets (or, with null, clears) the time from which live reactions are added. */
    public boolean setReactionsSince(long channelId, Instant reactionsSince) {
        return jdbc.update("""
                UPDATE game_channels SET reactions_since = :reactionsSince, updated_at = now()
                WHERE discord_channel_id = :channelId""",
                new MapSqlParameterSource()
                        .addValue("channelId", channelId)
                        .addValue("reactionsSince", utc(reactionsSince))) == 1;
    }

    /** Freezes the channel; the first freeze time is kept. Returns whether the channel exists. */
    public boolean freeze(long channelId) {
        return jdbc.update("""
                UPDATE game_channels SET frozen_at = coalesce(frozen_at, now()), updated_at = now()
                WHERE discord_channel_id = :channelId""", Map.of("channelId", channelId)) == 1;
    }
}
