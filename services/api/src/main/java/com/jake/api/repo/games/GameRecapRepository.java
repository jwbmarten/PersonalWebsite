package com.jake.api.repo.games;

import static com.jake.api.repo.games.GamesJdbc.code;
import static com.jake.api.repo.games.GamesJdbc.date;
import static com.jake.api.repo.games.GamesJdbc.fromCode;
import static com.jake.api.repo.games.GamesJdbc.instant;
import static com.jake.api.repo.games.GamesJdbc.longValue;
import static com.jake.api.repo.games.GamesJdbc.requiredString;
import static com.jake.api.repo.games.GamesJdbc.utc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.jake.api.model.games.GameRecap;

/**
 * {@code game_recaps} (V5). Single statements that join the caller's transaction; the recap
 * service decides every transition. Instants are the application clock's, passed in.
 */
@Repository
public class GameRecapRepository {

    private static final String SELECT = """
            SELECT recap_date, discord_channel_id, status, claim_token, first_claimed_at, claimed_at, leased_until,
                   claim_count, send_started_at, discord_message_id, completed_at
            FROM game_recaps
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public GameRecapRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** A first claim; false if the recap already has a row (which this never changes). */
    public boolean insertClaimIfAbsent(LocalDate date, long channelId, UUID token, Instant now, Instant leasedUntil) {
        Map<String, Object> params = key(date, channelId);
        params.put("token", token);
        params.put("now", utc(now));
        params.put("leasedUntil", utc(leasedUntil));
        return jdbc.update("""
                INSERT INTO game_recaps (recap_date, discord_channel_id, status, claim_token, first_claimed_at,
                                         claimed_at, leased_until)
                VALUES (:date, :channel, 'claimed', :token, :now, :now, :leasedUntil)
                ON CONFLICT (recap_date, discord_channel_id) DO NOTHING""", params) == 1;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<GameRecap> findForUpdate(LocalDate date, long channelId) {
        return jdbc.query(SELECT + "WHERE recap_date = :date AND discord_channel_id = :channel FOR UPDATE",
                key(date, channelId), GameRecapRepository::recap).stream().findFirst();
    }

    public Optional<GameRecap> find(LocalDate date, long channelId) {
        return jdbc.query(SELECT + "WHERE recap_date = :date AND discord_channel_id = :channel",
                key(date, channelId), GameRecapRepository::recap).stream().findFirst();
    }

    /** Claimed or sending, oldest first: shown by the status endpoint as needing attention. */
    public List<GameRecap> findUnresolved() {
        return jdbc.query(SELECT + "WHERE status IN ('claimed', 'sending') ORDER BY recap_date, discord_channel_id",
                GameRecapRepository::recap);
    }

    /** A new holder after the lease expired: a new token; the first claim and any send start are kept. */
    public void takeOver(LocalDate date, long channelId, UUID token, Instant now, Instant leasedUntil) {
        Map<String, Object> params = key(date, channelId);
        params.put("token", token);
        params.put("now", utc(now));
        params.put("leasedUntil", utc(leasedUntil));
        jdbc.update("""
                UPDATE game_recaps
                SET status = 'claimed', claim_token = :token, claimed_at = :now, leased_until = :leasedUntil,
                    claim_count = claim_count + 1, updated_at = now()
                WHERE recap_date = :date AND discord_channel_id = :channel""", params);
    }

    /** The holder may send: status sending, the first send start kept, the lease renewed. */
    public void startSending(LocalDate date, long channelId, Instant now, Instant leasedUntil) {
        Map<String, Object> params = key(date, channelId);
        params.put("now", utc(now));
        params.put("leasedUntil", utc(leasedUntil));
        jdbc.update("""
                UPDATE game_recaps
                SET status = 'sending', send_started_at = coalesce(send_started_at, :now),
                    leased_until = :leasedUntil, updated_at = now()
                WHERE recap_date = :date AND discord_channel_id = :channel""", params);
    }

    public void complete(LocalDate date, long channelId, GameRecap.Status status, Long messageId, Instant now) {
        Map<String, Object> params = key(date, channelId);
        params.put("status", code(status));
        params.put("messageId", messageId);
        params.put("now", utc(now));
        jdbc.update("""
                UPDATE game_recaps
                SET status = :status, discord_message_id = :messageId, completed_at = :now, updated_at = now()
                WHERE recap_date = :date AND discord_channel_id = :channel""", params);
    }

    private static Map<String, Object> key(LocalDate date, long channelId) {
        Map<String, Object> params = new HashMap<>();
        params.put("date", date);
        params.put("channel", channelId);
        return params;
    }

    private static GameRecap recap(ResultSet rs, int rowNum) throws SQLException {
        return new GameRecap(
                date(rs, "recap_date"),
                rs.getLong("discord_channel_id"),
                fromCode(GameRecap.Status.class, "game_recaps.status", requiredString(rs, "status")),
                rs.getObject("claim_token", UUID.class),
                instant(rs, "first_claimed_at"),
                instant(rs, "claimed_at"),
                instant(rs, "leased_until"),
                rs.getInt("claim_count"),
                instant(rs, "send_started_at"),
                longValue(rs, "discord_message_id"),
                instant(rs, "completed_at"));
    }
}
