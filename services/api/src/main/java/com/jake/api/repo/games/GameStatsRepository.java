package com.jake.api.repo.games;

import static com.jake.api.repo.games.GamesJdbc.date;
import static com.jake.api.repo.games.GamesJdbc.metric;
import static com.jake.api.repo.games.GamesJdbc.puzzle;
import static com.jake.api.repo.games.GamesJdbc.readTree;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jake.api.gamestats.PlayerRef;
import com.jake.api.gamestats.Population;
import com.jake.api.model.games.CountedResult;

/**
 * Reads for the statistics service (Phase 4b). Every query starts from {@code counted_game_results},
 * so superseded, removed, excluded and deleted submissions never take part (R1, R2, R5), and the
 * population filter is applied in SQL, before any calculation (D7): for {@link Population#PUBLIC}
 * only players with {@code is_public}. The filter is one of two fixed SQL fragments, never text
 * built from input. Each query states its ORDER BY.
 */
@Repository
public class GameStatsRepository {

    /** A counted result with its player; for the statistics service only. Never log it. */
    public record Row(PlayerRef player, CountedResult result) {
    }

    /** Counted-result counts for one channel, latest wins within the channel (import verification). */
    public record ChannelSummary(long messages, long activeResults, Map<String, Long> countedByGame,
                                 List<KeyCount> countedByPuzzle, List<KeyCount> countedByPlayer, long needsReview) {
    }

    /** A count for (game, key): a puzzle key, or a player's Discord user ID in decimal. */
    public record KeyCount(String game, String key, long count) {
    }

    public record LatestPuzzle(String puzzleKey, LocalDate puzzleDate) {
    }

    private static final String SELECT = """
            SELECT c.player_id, p.discord_user_id, p.is_public, p.public_name, p.public_slug,
                   c.result_id, c.discord_message_id, c.game, c.puzzle_kind, c.puzzle_key, c.puzzle_number,
                   c.puzzle_date, c.score, c.max_score, c.solved, c.attempts, c.max_attempts, c.details
            FROM counted_game_results c
            JOIN game_players p ON p.id = c.player_id
            """;

    private static final String ORDER = " ORDER BY c.game, c.puzzle_number, c.puzzle_date, c.player_id";

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final RowMapper<Row> rowMapper = this::row;

    public GameStatsRepository(NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    private static String population(Population population) {
        return population == Population.PUBLIC ? " AND p.is_public" : "";
    }

    /**
     * One game's counted results. With both dates, only puzzles dated in [from, to] (inclusive);
     * a number game without an epoch then has none. With neither, all time.
     */
    public List<Row> findByGame(String game, Population population, LocalDate from, LocalDate to) {
        Map<String, Object> params = new HashMap<>();
        params.put("game", game);
        String range = "";
        if (from != null && to != null) {
            range = " AND c.puzzle_date BETWEEN :from AND :to";
            params.put("from", from);
            params.put("to", to);
        }
        return jdbc.query(SELECT + "WHERE c.game = :game" + population(population) + range + ORDER, params, rowMapper);
    }

    /** Every game's counted results for one puzzle date (Tradle's is derived from its epoch). */
    public List<Row> findByDate(LocalDate date, Population population) {
        return jdbc.query(SELECT + "WHERE c.puzzle_date = :date" + population(population) + ORDER,
                Map.of("date", date), rowMapper);
    }

    /** One puzzle's counted results. */
    public List<Row> findByPuzzle(String game, String puzzleKey, Population population) {
        return jdbc.query(SELECT + "WHERE c.game = :game AND c.puzzle_key = :key" + population(population) + ORDER,
                Map.of("game", game, "key", puzzleKey), rowMapper);
    }

    /** The newest puzzle of a game with at least one result of the population. */
    public Optional<LatestPuzzle> findLatestPuzzle(String game, Population population) {
        return jdbc.query("""
                SELECT c.puzzle_key, c.puzzle_date
                FROM counted_game_results c
                JOIN game_players p ON p.id = c.player_id
                WHERE c.game = :game""" + population(population) + """

                ORDER BY c.puzzle_number DESC NULLS LAST, c.puzzle_date DESC NULLS LAST
                LIMIT 1""",
                Map.of("game", game),
                (rs, n) -> new LatestPuzzle(rs.getString("puzzle_key"), date(rs, "puzzle_date"))).stream().findFirst();
    }

    /** A player who approved public display, by public slug; hidden players are never found. */
    public Optional<PlayerRef> findPublicPlayer(String publicSlug) {
        return jdbc.query("""
                SELECT id, discord_user_id, is_public, public_name, public_slug
                FROM game_players
                WHERE is_public AND public_slug = :slug""",
                Map.of("slug", publicSlug),
                (rs, n) -> new PlayerRef(rs.getLong("id"), rs.getLong("discord_user_id"), rs.getBoolean("is_public"),
                        rs.getString("public_name"), rs.getString("public_slug"))).stream().findFirst();
    }

    /**
     * Import verification: the results of one channel's messages, with latest-wins applied
     * <b>within that channel</b> and every player included, which is exactly what Memorycard's
     * dry-run analysis counts. Active means not removed, not excluded and not deleted.
     */
    public ChannelSummary channelSummary(long channelId) {
        Map<String, Object> params = Map.of("channel", channelId);
        String active = """
                FROM game_results r
                JOIN game_messages m ON m.discord_message_id = r.discord_message_id
                WHERE m.discord_channel_id = :channel
                  AND r.removed_at IS NULL AND r.excluded_at IS NULL
                  AND NOT EXISTS (SELECT 1 FROM game_message_deletions d
                                  WHERE d.discord_message_id = r.discord_message_id)
                """;
        String counted = "SELECT DISTINCT r.game, r.player_id, r.puzzle_key " + active;
        long messages = jdbc.queryForObject("""
                SELECT count(*) FROM game_messages m
                WHERE m.discord_channel_id = :channel
                  AND NOT EXISTS (SELECT 1 FROM game_message_deletions d WHERE d.discord_message_id = m.discord_message_id)""",
                params, Long.class);
        long activeResults = jdbc.queryForObject("SELECT count(*) " + active, params, Long.class);
        Map<String, Long> byGame = new java.util.TreeMap<>();
        jdbc.query("SELECT game, count(*) AS n FROM (" + counted + ") k GROUP BY game ORDER BY game", params,
                (ResultSet rs) -> {
                    byGame.put(rs.getString("game"), rs.getLong("n"));
                });
        // Needs review: as in the status endpoint, a stored message with an error issue.
        List<KeyCount> byPuzzle = jdbc.query("SELECT game, puzzle_key AS key, count(*) AS n FROM (" + counted
                + ") k GROUP BY game, puzzle_key ORDER BY game, puzzle_key", params, GameStatsRepository::keyCount);
        List<KeyCount> byPlayer = jdbc.query("SELECT k.game, p.discord_user_id::text AS key, count(*) AS n FROM ("
                + counted + ") k JOIN game_players p ON p.id = k.player_id"
                + " GROUP BY k.game, p.discord_user_id ORDER BY k.game, p.discord_user_id", params,
                GameStatsRepository::keyCount);
        long needsReview = jdbc.queryForObject("""
                SELECT count(*) FROM game_messages m
                WHERE m.discord_channel_id = :channel
                  AND NOT EXISTS (SELECT 1 FROM game_message_deletions d WHERE d.discord_message_id = m.discord_message_id)
                  AND jsonb_path_exists(m.parse_issues, '$[*] ? (@.severity == "error")')""",
                params, Long.class);
        return new ChannelSummary(messages, activeResults, byGame, byPuzzle, byPlayer, needsReview);
    }

    private static KeyCount keyCount(ResultSet rs, int rowNum) throws SQLException {
        return new KeyCount(rs.getString("game"), rs.getString("key"), rs.getLong("n"));
    }

    private Row row(ResultSet rs, int rowNum) throws SQLException {
        PlayerRef player = new PlayerRef(rs.getLong("player_id"), rs.getLong("discord_user_id"),
                rs.getBoolean("is_public"), rs.getString("public_name"), rs.getString("public_slug"));
        CountedResult result = new CountedResult(
                rs.getLong("result_id"),
                rs.getLong("discord_message_id"),
                rs.getLong("player_id"),
                rs.getString("game"),
                puzzle(rs),
                date(rs, "puzzle_date"),
                metric(rs),
                readTree(objectMapper, "counted_game_results.details", rs.getString("details")));
        return new Row(player, result);
    }
}
