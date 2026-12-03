package com.jake.api.repo.games;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;

import org.springframework.dao.DataRetrievalFailureException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jake.api.model.games.PuzzleId;
import com.jake.api.model.games.PuzzleKind;
import com.jake.api.model.games.ResultMetric;

/**
 * Mapping shared by the games repositories.
 *
 * <ul>
 *   <li>Instants are bound as UTC {@link OffsetDateTime}s and read back as {@link Instant}s, so
 *       neither the JVM nor the database session time zone takes part. Dates are
 *       {@link LocalDate}s both ways.</li>
 *   <li>Nullable numbers and booleans are read boxed, so NULL never becomes 0 or false.</li>
 *   <li>A stored value that Java cannot represent faithfully throws
 *       {@link DataRetrievalFailureException}; nothing is skipped or defaulted.</li>
 *   <li>Error messages name the column, never the stored JSON or any personal data, and JSON
 *       exceptions are not chained as causes, because their messages can quote the payload.</li>
 * </ul>
 */
final class GamesJdbc {

    private GamesJdbc() {
    }

    // --- Times ------------------------------------------------------------------------------

    static OffsetDateTime utc(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    static LocalDate date(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, LocalDate.class);
    }

    // --- Nullable scalars -------------------------------------------------------------------

    static Integer integer(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, Integer.class);
    }

    static Long longValue(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, Long.class);
    }

    static Boolean bool(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, Boolean.class);
    }

    static int requiredInt(ResultSet rs, String column) throws SQLException {
        Integer value = integer(rs, column);
        if (value == null) {
            throw new DataRetrievalFailureException("Unexpected NULL in " + column);
        }
        return value;
    }

    static String requiredString(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        if (value == null) {
            throw new DataRetrievalFailureException("Unexpected NULL in " + column);
        }
        return value;
    }

    // --- Enum-like text columns ---------------------------------------------------------------

    /** The database code of an enum constant: its lowercase name ({@code SCORES} is {@code scores}). */
    static String code(Enum<?> value) {
        return value == null ? null : value.name().toLowerCase(Locale.ROOT);
    }

    /** The constant whose {@link #code} is exactly {@code code}; null stays null. */
    static <E extends Enum<E>> E fromCode(Class<E> type, String column, String code) {
        if (code == null) {
            return null;
        }
        for (E constant : type.getEnumConstants()) {
            if (code(constant).equals(code)) {
                return constant;
            }
        }
        throw new DataRetrievalFailureException("Unexpected enum code in " + column);
    }

    // --- Results (game_results and counted_game_results share these columns) ----------------

    /**
     * The typed puzzle identity from {@code puzzle_kind}, {@code puzzle_date} or
     * {@code puzzle_number}, checked against the stored {@code puzzle_key}. For number games
     * only the number is read: the view's {@code puzzle_date} is a derived date, not identity.
     */
    static PuzzleId puzzle(ResultSet rs) throws SQLException {
        PuzzleKind kind = fromCode(PuzzleKind.class, "puzzle_kind", requiredString(rs, "puzzle_kind"));
        PuzzleId puzzle;
        try {
            puzzle = switch (kind) {
                case DATE -> {
                    LocalDate date = date(rs, "puzzle_date");
                    yield date == null ? null : PuzzleId.ofDate(date);
                }
                case NUMBER -> {
                    Integer number = integer(rs, "puzzle_number");
                    yield number == null ? null : PuzzleId.ofNumber(number);
                }
                case CHALLENGE -> throw new DataRetrievalFailureException(
                        "Challenge-game results are not supported by the Java persistence layer yet");
            };
        } catch (IllegalArgumentException e) {
            throw new DataRetrievalFailureException("Stored puzzle identity is out of range", e);
        }
        if (puzzle == null || !puzzle.key().equals(rs.getString("puzzle_key"))) {
            throw new DataRetrievalFailureException("Stored puzzle_key does not match its typed puzzle identity");
        }
        return puzzle;
    }

    static ResultMetric metric(ResultSet rs) throws SQLException {
        Integer score = integer(rs, "score");
        Integer maxScore = integer(rs, "max_score");
        Boolean solved = bool(rs, "solved");
        Integer attempts = integer(rs, "attempts");
        Integer maxAttempts = integer(rs, "max_attempts");
        if (score != null && maxScore != null && solved == null && attempts == null && maxAttempts == null) {
            return new ResultMetric.Score(score, maxScore);
        }
        if (score == null && maxScore == null && solved != null && attempts != null && maxAttempts != null) {
            return new ResultMetric.Attempts(solved, attempts, maxAttempts);
        }
        throw new DataRetrievalFailureException("Stored result metric is neither a score nor an attempts result");
    }

    // --- JSON -------------------------------------------------------------------------------

    /** Serializes a value for a {@code CAST(:param AS jsonb)} parameter. */
    static String writeJson(ObjectMapper mapper, String column, Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(
                    "Cannot serialize " + column + " as JSON (" + e.getClass().getSimpleName() + ")");
        }
    }

    static JsonNode readTree(ObjectMapper mapper, String column, String json) {
        if (json == null) {
            throw new DataRetrievalFailureException("Unexpected NULL in " + column);
        }
        try {
            return mapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new DataRetrievalFailureException(
                    "Stored " + column + " is not readable JSON (" + e.getClass().getSimpleName() + ")");
        }
    }
}
