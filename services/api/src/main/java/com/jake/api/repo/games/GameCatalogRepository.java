package com.jake.api.repo.games;

import static com.jake.api.repo.games.GamesJdbc.date;
import static com.jake.api.repo.games.GamesJdbc.fromCode;
import static com.jake.api.repo.games.GamesJdbc.integer;
import static com.jake.api.repo.games.GamesJdbc.requiredString;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.jake.api.model.games.Game;
import com.jake.api.model.games.PuzzleKind;

/** Reads the game catalog. Catalog changes are migrations, not application writes. */
@Repository
public class GameCatalogRepository {

    private static final String SELECT = """
            SELECT slug, display_name, puzzle_kind, primary_metric, higher_is_better, max_score,
                   max_attempts, puzzle_epoch, epoch_status, details_version, sort_order, active
            FROM games
            """;

    private static final RowMapper<Game> GAME = (rs, rowNum) -> new Game(
            rs.getString("slug"),
            rs.getString("display_name"),
            fromCode(PuzzleKind.class, "games.puzzle_kind", requiredString(rs, "puzzle_kind")),
            fromCode(Game.PrimaryMetric.class, "games.primary_metric", requiredString(rs, "primary_metric")),
            rs.getBoolean("higher_is_better"),
            integer(rs, "max_score"),
            integer(rs, "max_attempts"),
            date(rs, "puzzle_epoch"),
            fromCode(Game.EpochStatus.class, "games.epoch_status", rs.getString("epoch_status")),
            rs.getInt("details_version"),
            rs.getInt("sort_order"),
            rs.getBoolean("active"));

    private final NamedParameterJdbcTemplate jdbc;

    public GameCatalogRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Game> findBySlug(String slug) {
        return jdbc.query(SELECT + "WHERE slug = :slug", Map.of("slug", slug), GAME).stream().findFirst();
    }

    /** Every game, active or not, in display order. */
    public List<Game> findAll() {
        return jdbc.query(SELECT + "ORDER BY sort_order, slug", GAME);
    }
}
