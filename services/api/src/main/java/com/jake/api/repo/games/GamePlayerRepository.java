package com.jake.api.repo.games;

import static com.jake.api.repo.games.GamesJdbc.instant;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.jake.api.model.games.GamePlayer;

/**
 * Player identities. Ingestion only creates hidden players; visibility and consent are
 * written only by {@link #updateVisibility}, the owner's player endpoint, never as a side effect
 * of ingestion. {@link #erase} is the owner's personal-data erasure (V6).
 *
 * <p><b>Player-level serialization (V6).</b> Ingestion reads its author's row with
 * {@link #findForIngest} ({@code FOR SHARE}) before it locks any message row; erasure locks the
 * same row {@code FOR UPDATE} before it deletes anything. An ingestion in flight therefore
 * commits before an erasure of its author starts (and is then erased with the rest), and an
 * ingestion that waits for an erasure reads the committed, erased row and stores nothing.
 */
@Repository
public class GamePlayerRepository {

    private static final String COLUMNS = """
            id, discord_user_id, is_public, public_name, public_slug, consent_updated_at,
            created_at, updated_at, erased_at""";

    private static final RowMapper<GamePlayer> PLAYER = (rs, rowNum) -> new GamePlayer(
            rs.getLong("id"),
            rs.getLong("discord_user_id"),
            rs.getBoolean("is_public"),
            rs.getString("public_name"),
            rs.getString("public_slug"),
            instant(rs, "consent_updated_at"),
            instant(rs, "created_at"),
            instant(rs, "updated_at"),
            instant(rs, "erased_at"));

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

    public List<GamePlayer> findAll() {
        return jdbc.query("SELECT " + COLUMNS + " FROM game_players ORDER BY id", PLAYER);
    }

    /**
     * The owner's visibility and consent record (D7, D20). Creates the hidden player first if
     * needed, and sets {@code consent_updated_at} to the transaction time. The caller has
     * normalized and validated the name and slug; the database's checks still apply.
     *
     * <p>An erased player is never changed: the result is empty. Under READ COMMITTED an update
     * that waited for a concurrent erasure re-checks the committed row, so it cannot republish
     * the identity either.
     *
     * @throws org.springframework.dao.DuplicateKeyException if another player has the slug
     */
    public Optional<GamePlayer> updateVisibility(long discordUserId, boolean isPublic, String publicName,
                                                 String publicSlug) {
        findOrCreate(discordUserId);
        return jdbc.query("""
                UPDATE game_players
                SET is_public = :isPublic, public_name = :publicName, public_slug = :publicSlug,
                    consent_updated_at = now(), updated_at = now()
                WHERE discord_user_id = :discordUserId AND erased_at IS NULL
                RETURNING\s""" + COLUMNS,
                new MapSqlParameterSource()
                        .addValue("discordUserId", discordUserId)
                        .addValue("isPublic", isPublic)
                        .addValue("publicName", publicName)
                        .addValue("publicSlug", publicSlug),
                PLAYER).stream().findFirst();
    }

    /**
     * The author's row for ingestion, locked {@code FOR SHARE} until the caller's transaction
     * ends, so an erasure of this author waits for it (see the class comment). Empty when the
     * author has never been stored; then there is nothing to lock, and the caller checks again
     * after {@link #findOrCreate}.
     */
    public Optional<GamePlayer> findForIngest(long discordUserId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM game_players WHERE discord_user_id = :discordUserId FOR SHARE",
                Map.of("discordUserId", discordUserId), PLAYER).stream().findFirst();
    }

    /** The Discord user IDs of every erased player, ascending. */
    public List<Long> findErasedDiscordUserIds() {
        return jdbc.queryForList(
                "SELECT discord_user_id FROM game_players WHERE erased_at IS NOT NULL ORDER BY discord_user_id",
                Map.of(), Long.class);
    }

    /** What one erasure removed. {@code alreadyErased}: the player was erased before this call. */
    public record Erasure(long playerId, boolean alreadyErased, int messages, int results, int failures,
                          Instant erasedAt) {
    }

    /**
     * Erases a player's personal data in the caller's transaction (READ COMMITTED): every result
     * and message they authored and the failure records of those messages, then the public name,
     * slug, consent time and creation time. The row keeps only its Discord user ID and
     * {@code erased_at}, which makes ingestion refuse that author from then on. An unknown user
     * gets such a row too, so their future messages are refused. Repeating it changes nothing and
     * removes nothing. Deletion tombstones stay: they hold bare message IDs and no author.
     */
    public Erasure erase(long discordUserId) {
        Map<String, Object> user = Map.of("discordUserId", discordUserId);
        jdbc.update("INSERT INTO game_players (discord_user_id) VALUES (:discordUserId) "
                + "ON CONFLICT (discord_user_id) DO NOTHING", user);
        Map<String, Object> locked = jdbc.queryForMap(
                "SELECT id, erased_at IS NOT NULL AS erased FROM game_players "
                        + "WHERE discord_user_id = :discordUserId FOR UPDATE", user);
        long playerId = ((Number) locked.get("id")).longValue();
        boolean alreadyErased = Boolean.TRUE.equals(locked.get("erased"));
        Map<String, Object> player = Map.of("playerId", playerId);
        int failures = jdbc.update("""
                DELETE FROM game_processing_failures f USING game_messages m
                WHERE m.player_id = :playerId AND f.discord_message_id = m.discord_message_id""", player);
        int results = jdbc.update("DELETE FROM game_results WHERE player_id = :playerId", player);
        int messages = jdbc.update("DELETE FROM game_messages WHERE player_id = :playerId", player);
        Instant erasedAt = jdbc.queryForObject("""
                UPDATE game_players
                SET is_public = false, public_name = NULL, public_slug = NULL, consent_updated_at = NULL,
                    created_at = CASE WHEN erased_at IS NULL THEN now() ELSE created_at END,
                    erased_at = coalesce(erased_at, now()), updated_at = now()
                WHERE id = :playerId
                RETURNING erased_at""", player, (rs, n) -> instant(rs, "erased_at"));
        return new Erasure(playerId, alreadyErased, messages, results, failures, erasedAt);
    }

    public Optional<GamePlayer> findByDiscordUserId(long discordUserId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM game_players WHERE discord_user_id = :discordUserId",
                Map.of("discordUserId", discordUserId), PLAYER).stream().findFirst();
    }
}
