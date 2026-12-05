package com.jake.api.games;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.jake.api.TestcontainersConfiguration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * V1-V4 applied by Flyway to a fresh disposable database (the context shared with
 * {@code ApiApplicationTests}). Read only: it checks the migration's result, not behavior.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ResourceLock("games-schema-data")
class GamesMigrationTest {

    @Autowired JdbcTemplate jdbc;

    @Test
    void flywayAppliesV1ThroughV6() {
        List<String> versions = jdbc.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank", String.class);
        assertThat(versions).containsExactly("1", "2", "3", "4", "5", "6");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE NOT success", Integer.class))
                .isZero();
    }

    @Test
    void createsTheApprovedTablesAndViews() {
        List<String> tables = jdbc.queryForList("""
                SELECT table_name FROM information_schema.tables
                WHERE table_schema = 'public' AND table_type = 'BASE TABLE' AND table_name LIKE 'game%'
                ORDER BY table_name""", String.class);
        assertThat(tables).containsExactly(
                "game_channels", "game_message_deletions", "game_messages", "game_players",
                "game_processing_failures", "game_recaps", "game_results", "games");

        List<String> views = jdbc.queryForList("""
                SELECT table_name FROM information_schema.views
                WHERE table_schema = 'public' ORDER BY table_name""", String.class);
        assertThat(views).containsExactly("counted_game_results", "geohistory_rounds", "maptap_rounds");
    }

    @Test
    void seedsOnlyTheThreeCatalogGames() {
        List<Map<String, Object>> games = jdbc.queryForList("SELECT * FROM games ORDER BY sort_order");
        assertThat(games)
                .extracting(g -> g.get("slug"), g -> g.get("display_name"), g -> g.get("puzzle_kind"),
                        g -> g.get("primary_metric"), g -> g.get("higher_is_better"),
                        g -> g.get("max_score"), g -> g.get("max_attempts"),
                        g -> g.get("epoch_status"), g -> g.get("details_version"), g -> g.get("active"))
                .containsExactly(
                        tuple("maptap", "MapTap", "date", "score", true, 1000, null, null, 1, true),
                        tuple("geohistory", "GeoHistory", "date", "score", true, 1000, null, null, 1, true),
                        tuple("tradle", "Tradle", "number", "attempts", false, null, 6, "observed", 1, true));

        assertThat(jdbc.queryForObject("SELECT puzzle_epoch FROM games WHERE slug = 'tradle'", LocalDate.class))
                .isEqualTo(LocalDate.of(2022, 3, 7));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM games WHERE puzzle_epoch IS NOT NULL", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void createsOnlyTheApprovedSecondaryIndexes() {
        List<String> indexes = jdbc.queryForList("""
                SELECT i.indexname FROM pg_indexes i
                WHERE i.schemaname = 'public' AND i.tablename LIKE 'game%'
                  AND NOT EXISTS (SELECT 1 FROM pg_constraint c WHERE c.conname = i.indexname)
                ORDER BY i.indexname""", String.class);
        assertThat(indexes).containsExactly("game_messages_channel_message_idx", "game_results_latest_idx");

        String latest = jdbc.queryForObject(
                "SELECT indexdef FROM pg_indexes WHERE indexname = 'game_results_latest_idx'", String.class);
        assertThat(latest)
                .contains("(game, player_id, puzzle_key, discord_message_id DESC)")
                .contains("WHERE ((removed_at IS NULL) AND (excluded_at IS NULL))");
    }

    @Test
    void revisionAtIsAStoredGeneratedColumn() {
        Map<String, Object> column = jdbc.queryForMap("""
                SELECT is_generated, generation_expression FROM information_schema.columns
                WHERE table_name = 'game_messages' AND column_name = 'revision_at'""");
        assertThat(column.get("is_generated")).isEqualTo("ALWAYS");
        assertThat((String) column.get("generation_expression")).contains("COALESCE(edited_at, posted_at)");
    }
}
