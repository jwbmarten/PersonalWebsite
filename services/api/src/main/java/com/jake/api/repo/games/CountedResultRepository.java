package com.jake.api.repo.games;

import static com.jake.api.repo.games.GamesJdbc.date;
import static com.jake.api.repo.games.GamesJdbc.metric;
import static com.jake.api.repo.games.GamesJdbc.puzzle;
import static com.jake.api.repo.games.GamesJdbc.readTree;
import static com.jake.api.repo.games.GamesJdbc.requiredInt;
import static com.jake.api.repo.games.GamesJdbc.requiredString;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jake.api.model.games.CountedResult;
import com.jake.api.model.games.GeoHistoryRound;
import com.jake.api.model.games.MapTapRound;

/**
 * Reads the latest-wins view and the round views. These are internal: every player is
 * included, and filtering to players who approved public display belongs to the Phase 4b
 * statistics service. Each query states its own ORDER BY.
 */
@Repository
public class CountedResultRepository {

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public CountedResultRepository(NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /**
     * The counted results of one game, in puzzle order, then by player. Within one game this
     * order is total: a date game's date, or a number game's number, determines its puzzle key.
     */
    public List<CountedResult> findByGame(String game) {
        return jdbc.query("""
                SELECT result_id, discord_message_id, player_id, game, puzzle_kind, puzzle_key,
                       puzzle_number, puzzle_date, score, max_score, solved, attempts, max_attempts, details
                FROM counted_game_results
                WHERE game = :game
                ORDER BY puzzle_number, puzzle_date, player_id""",
                Map.of("game", game), this::counted);
    }

    /** The rounds of one counted MapTap result, in share order; empty if it is not counted. */
    public List<MapTapRound> findMapTapRounds(long resultId) {
        return jdbc.query("""
                SELECT result_id, round_number, score, emoji
                FROM maptap_rounds
                WHERE result_id = :resultId
                ORDER BY round_number""",
                Map.of("resultId", resultId),
                (rs, rowNum) -> new MapTapRound(
                        rs.getLong("result_id"),
                        requiredInt(rs, "round_number"),
                        requiredInt(rs, "score"),
                        requiredString(rs, "emoji")));
    }

    /** The rounds of one counted GeoHistory result, in share order; empty if it is not counted. */
    public List<GeoHistoryRound> findGeoHistoryRounds(long resultId) {
        return jdbc.query("""
                SELECT result_id, round_number, symbol, tier
                FROM geohistory_rounds
                WHERE result_id = :resultId
                ORDER BY round_number""",
                Map.of("resultId", resultId),
                (rs, rowNum) -> new GeoHistoryRound(
                        rs.getLong("result_id"),
                        requiredInt(rs, "round_number"),
                        requiredString(rs, "symbol"),
                        rs.getString("tier")));
    }

    private CountedResult counted(ResultSet rs, int rowNum) throws SQLException {
        return new CountedResult(
                rs.getLong("result_id"),
                rs.getLong("discord_message_id"),
                rs.getLong("player_id"),
                rs.getString("game"),
                puzzle(rs),
                date(rs, "puzzle_date"),
                metric(rs),
                readTree(objectMapper, "counted_game_results.details", rs.getString("details")));
    }
}
