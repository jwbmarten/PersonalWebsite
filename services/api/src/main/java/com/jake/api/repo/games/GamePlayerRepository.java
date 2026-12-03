package com.jake.api.repo.games;

import static com.jake.api.repo.games.GamesJdbc.instant;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.jake.api.model.games.GamePlayer;

/**
 * Player identities. This repository only creates hidden players; visibility and consent are
 * written by the owner's player endpoint (Phase 4a.2), never as a side effect of ingestion.
 */
@Repository
public class GamePlayerRepository {

    private static final String COLUMNS = """
            id, discord_user_id, is_public, public_name, public_slug, consent_updated_at,
            created_at, updated_at""";

    private static final RowMapper<GamePlayer> PLAYER = (rs, rowNum) -> new GamePlayer(
            rs.getLong("id"),
            rs.getLong("discord_user_id"),
            rs.getBoolean("is_public"),
            rs.getString("public_name"),
            rs.getString("public_slug"),
            instant(rs, "consent_updated_at"),
            instant(rs, "created_at"),
            instant(rs, "updated_at"));

    private final NamedParameterJdbcTemplate jdbc;

    public GamePlayerRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Returns the player with this Discord user ID, creating a hidden one if there is none. An
     * existing player is returned unchanged.
     *
     * <p>Concurrency: if another transaction is inserting the same user, {@code ON CONFLICT DO
     * NOTHING} waits for it to finish and then inserts nothing (no unique-violation error, so the
     * caller's transaction is not aborted). The fallback SELECT is a new statement, so under READ
     * COMMITTED (PostgreSQL's default, assumed here) it sees the row the other transaction
     * committed. Under REPEATABLE READ or SERIALIZABLE, PostgreSQL raises a serialization error
     * instead. If the other transaction rolled back, this one inserts.
     */
    public GamePlayer findOrCreate(long discordUserId) {
        List<GamePlayer> inserted = jdbc.query(
                "INSERT INTO game_players (discord_user_id) VALUES (:discordUserId) "
                        + "ON CONFLICT (discord_user_id) DO NOTHING "
                        + "RETURNING " + COLUMNS,
                Map.of("discordUserId", discordUserId), PLAYER);
        if (!inserted.isEmpty()) {
            return inserted.get(0);
        }
        return findByDiscordUserId(discordUserId).orElseThrow(() -> new DataRetrievalFailureException(
                "A conflicting player row is not visible; findOrCreate requires READ COMMITTED"));
    }

    public Optional<GamePlayer> findByDiscordUserId(long discordUserId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM game_players WHERE discord_user_id = :discordUserId",
                Map.of("discordUserId", discordUserId), PLAYER).stream().findFirst();
    }
}
