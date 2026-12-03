package com.jake.api.repo.games;

import static com.jake.api.repo.games.GamesJdbc.code;
import static com.jake.api.repo.games.GamesJdbc.fromCode;
import static com.jake.api.repo.games.GamesJdbc.instant;
import static com.jake.api.repo.games.GamesJdbc.longValue;
import static com.jake.api.repo.games.GamesJdbc.requiredString;
import static com.jake.api.repo.games.GamesJdbc.utc;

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
 * registering again cannot reset its checkpoint, frozen state or configuration. Configuration
 * changes, checkpoints and freezing belong to Phases 4a.2 and 4a.4.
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
        return jdbc.query("""
                SELECT discord_channel_id, role, window_start, window_end, reactions_since,
                       checkpoint_message_id, frozen_at, created_at, updated_at
                FROM game_channels WHERE discord_channel_id = :channelId""",
                Map.of("channelId", channelId), CHANNEL).stream().findFirst();
    }
}
