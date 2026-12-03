package com.jake.api.repo.games;

import static com.jake.api.repo.games.GamesJdbc.instant;
import static com.jake.api.repo.games.GamesJdbc.utc;
import static com.jake.api.repo.games.GamesJdbc.writeJson;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.JdbcUpdateAffectedIncorrectNumberOfRowsException;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.jake.api.model.games.GameMessage;
import com.jake.api.model.games.NewGameMessage;
import com.jake.api.model.games.ParseIssue;

/**
 * Stored messages and their deletion tombstones. Never message content.
 *
 * <p>Every method is a single SQL statement that joins the caller's transaction, if any. The
 * whole-message reconciliation (stale guard, deleted check, result changes) is Phase 4a.2's
 * service, which calls these inside one transaction.
 */
@Repository
public class GameMessageRepository {

    private static final String SELECT = """
            SELECT discord_message_id, discord_channel_id, player_id, posted_at, edited_at, revision_at,
                   parse_issues, parser_set_version, created_at, updated_at
            FROM game_messages
            WHERE discord_message_id = :messageId
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final ObjectReader issuesReader;

    public GameMessageRepository(NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.issuesReader = strictIssuesReader(objectMapper);
    }

    /**
     * A reader for stored {@code parse_issues} that accepts only the exact D23 shape. Spring
     * Boot's mapper ignores unknown properties and coerces scalars ({@code "0"} to 0, 1.5 to 1);
     * this reader rejects those instead. The settings apply to a private copy of the mapper, so
     * the application's {@code ObjectMapper} is unchanged.
     */
    private static ObjectReader strictIssuesReader(ObjectMapper objectMapper) {
        ObjectMapper strict = objectMapper.copy();
        strict.coercionConfigFor(LogicalType.Integer)
                .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
        strict.coercionConfigFor(LogicalType.Textual)
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
        return strict.readerFor(new TypeReference<List<ParseIssue>>() { })
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                        DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                        DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES,
                        DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES,
                        DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT,
                        DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY);
    }

    /**
     * Inserts the message unless one with this ID exists; returns whether this call inserted it.
     * An existing message is left untouched (the caller locks it and compares). A concurrent
     * insert of the same ID waits for the other transaction and then returns false rather than
     * failing with a unique violation.
     */
    public boolean insertIfAbsent(NewGameMessage message) {
        return jdbc.update("""
                INSERT INTO game_messages (discord_message_id, discord_channel_id, player_id, posted_at,
                                           edited_at, parse_issues, parser_set_version)
                VALUES (:messageId, :channelId, :playerId, :postedAt, :editedAt,
                        CAST(:parseIssues AS jsonb), :parserSetVersion)
                ON CONFLICT (discord_message_id) DO NOTHING""",
                new MapSqlParameterSource()
                        .addValue("messageId", message.messageId())
                        .addValue("channelId", message.channelId())
                        .addValue("playerId", message.playerId())
                        .addValue("postedAt", utc(message.postedAt()))
                        .addValue("editedAt", utc(message.editedAt()))
                        .addValue("parseIssues", writeJson(objectMapper, "parse_issues", message.parseIssues()))
                        .addValue("parserSetVersion", message.parserSetVersion())) == 1;
    }

    public Optional<GameMessage> findById(long messageId) {
        return jdbc.query(SELECT, Map.of("messageId", messageId), this::message).stream().findFirst();
    }

    /**
     * Reads the message and locks its row ({@code FOR UPDATE}) until the surrounding transaction
     * ends, so concurrent reconciliations of one message run one after the other. Must be called
     * inside a transaction; without one it throws {@code IllegalTransactionStateException}.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<GameMessage> findByIdForUpdate(long messageId) {
        return jdbc.query(SELECT + "FOR UPDATE", Map.of("messageId", messageId), this::message).stream().findFirst();
    }

    /**
     * Takes the message's transaction-scoped advisory lock ({@code pg_advisory_xact_lock}),
     * waiting for any other transaction that holds it. It is released when the transaction ends.
     *
     * <p>This is the serialization point for everything that changes one message: its
     * reconciliation and its deletion (D26). Unlike {@link #findByIdForUpdate}, it also works for
     * a message that is not stored yet, which is what closes the race between a deletion and the
     * first ingestion of the same message.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(long messageId) {
        jdbc.query("SELECT pg_advisory_xact_lock(:messageId)", Map.of("messageId", messageId),
                (ResultSetExtractor<Void>) rs -> null);
    }

    /**
     * The channel's stored messages without a tombstone, oldest first, with IDs strictly between
     * the optional bounds. At most {@code limit} rows.
     */
    public List<GameMessage> listByChannel(long channelId, Long afterId, Long beforeId, int limit) {
        return jdbc.query("""
                SELECT discord_message_id, discord_channel_id, player_id, posted_at, edited_at, revision_at,
                       parse_issues, parser_set_version, created_at, updated_at
                FROM game_messages m
                WHERE discord_channel_id = :channelId
                  AND (CAST(:afterId AS bigint) IS NULL OR discord_message_id > :afterId)
                  AND (CAST(:beforeId AS bigint) IS NULL OR discord_message_id < :beforeId)
                  AND NOT EXISTS (SELECT 1 FROM game_message_deletions d
                                  WHERE d.discord_message_id = m.discord_message_id)
                ORDER BY discord_message_id
                LIMIT :limit""",
                new MapSqlParameterSource()
                        .addValue("channelId", channelId)
                        .addValue("afterId", afterId)
                        .addValue("beforeId", beforeId)
                        .addValue("limit", limit),
                this::message);
    }

    /**
     * Stores a new revision of an existing message: its edit time, issues and parser set
     * version. The ID, channel, author, {@code posted_at} and {@code created_at} never change,
     * and PostgreSQL recomputes {@code revision_at}.
     *
     * <p>This is not a stale guard: the caller has locked the message with
     * {@link #findByIdForUpdate} and decided that this revision is not older than the stored one.
     *
     * @throws JdbcUpdateAffectedIncorrectNumberOfRowsException if there is no such message
     */
    public void updateRevision(long messageId, Instant editedAt, List<ParseIssue> parseIssues, String parserSetVersion) {
        String sql = """
                UPDATE game_messages
                SET edited_at = :editedAt, parse_issues = CAST(:parseIssues AS jsonb),
                    parser_set_version = :parserSetVersion, updated_at = now()
                WHERE discord_message_id = :messageId""";
        int rows = jdbc.update(sql, new MapSqlParameterSource()
                .addValue("messageId", messageId)
                .addValue("editedAt", utc(editedAt))
                .addValue("parseIssues", writeJson(objectMapper, "parse_issues", List.copyOf(parseIssues)))
                .addValue("parserSetVersion", parserSetVersion));
        if (rows != 1) {
            throw new JdbcUpdateAffectedIncorrectNumberOfRowsException(sql, 1, rows);
        }
    }

    /**
     * Records a permanent deletion tombstone (D22). Idempotent: only the first call inserts, and
     * the first {@code observed_at} and {@code recorded_at} are kept. The message need not exist.
     * Returns whether this call recorded it.
     */
    public boolean recordDeletion(long messageId, Instant observedAt) {
        return jdbc.update("""
                INSERT INTO game_message_deletions (discord_message_id, observed_at)
                VALUES (:messageId, :observedAt)
                ON CONFLICT (discord_message_id) DO NOTHING""",
                new MapSqlParameterSource()
                        .addValue("messageId", messageId)
                        .addValue("observedAt", utc(observedAt))) == 1;
    }

    public boolean isDeleted(long messageId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM game_message_deletions WHERE discord_message_id = :messageId)",
                Map.of("messageId", messageId), Boolean.class));
    }

    private GameMessage message(ResultSet rs, int rowNum) throws SQLException {
        return new GameMessage(
                rs.getLong("discord_message_id"),
                rs.getLong("discord_channel_id"),
                rs.getLong("player_id"),
                instant(rs, "posted_at"),
                instant(rs, "edited_at"),
                instant(rs, "revision_at"),
                parseIssues(rs.getString("parse_issues")),
                rs.getString("parser_set_version"),
                instant(rs, "created_at"),
                instant(rs, "updated_at"));
    }

    /** Reads stored issues strictly. The message never quotes the JSON, and the cause is not chained. */
    private List<ParseIssue> parseIssues(String json) {
        List<ParseIssue> issues;
        try {
            issues = json == null ? null : issuesReader.readValue(json);
        } catch (JsonProcessingException e) {
            throw new DataRetrievalFailureException(
                    "Stored game_messages.parse_issues is not a valid issue list (" + e.getClass().getSimpleName() + ")");
        }
        if (issues == null || issues.contains(null)) {
            throw new DataRetrievalFailureException("Stored game_messages.parse_issues is not a valid issue list");
        }
        return issues;
    }
}
