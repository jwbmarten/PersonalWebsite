package com.jake.api.games;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import com.jake.api.TestcontainersConfiguration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Upgrading keeps existing data: V3 (production today) to V4 keeps the website's data, V4 with
 * games data to V5 keeps every games row, and V5 with games data (the local development database
 * before Milestone 4) to V6 keeps every row and erases nobody. Uses its
 * own disposable containers and the Flyway API directly, with no Spring context, so it can stop
 * at an earlier version first.
 */
class GamesMigrationUpgradeTest {

    private static final OffsetDateTime VISIT_AT = OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC);

    @Test
    void upgradesAV3DatabaseToV4WithoutTouchingSiteData() throws SQLException {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(TestcontainersConfiguration.POSTGRES_IMAGE)) {
            postgres.start();

            MigrateResult toV3 = flyway(postgres, "3").migrate();
            assertThat(toV3.targetSchemaVersion).isEqualTo("3");

            try (Connection connection = DriverManager.getConnection(
                    postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())) {
                JdbcTemplate jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));

                assertThat(tableExists(jdbc, "games")).isFalse();

                // Synthetic site data, as an existing database would have (no visitor IP).
                jdbc.update("INSERT INTO page_views (path, country, referrer, user_agent, created_at) VALUES (?, ?, ?, ?, ?)",
                        "/upgrade-check", "ZZ", "https://example.invalid/", "synthetic-agent", VISIT_AT);
                jdbc.update("INSERT INTO music_recommendation (title, artist) VALUES ('Synthetic Song', 'Synthetic Artist')");
                List<Map<String, Object>> visitsBefore = jdbc.queryForList("SELECT * FROM page_views ORDER BY id");
                int musicBefore = count(jdbc, "music_recommendation");
                int moviesBefore = count(jdbc, "movie_recommendation");
                assertThat(musicBefore).isPositive();
                assertThat(moviesBefore).isPositive();

                MigrateResult toV4 = flyway(postgres, "4").migrate();
                assertThat(toV4.initialSchemaVersion).isEqualTo("3");
                assertThat(toV4.targetSchemaVersion).isEqualTo("4");
                assertThat(toV4.migrationsExecuted).isEqualTo(1);

                assertThat(jdbc.queryForList("SELECT * FROM page_views ORDER BY id")).isEqualTo(visitsBefore);
                assertThat(count(jdbc, "music_recommendation")).isEqualTo(musicBefore);
                assertThat(count(jdbc, "movie_recommendation")).isEqualTo(moviesBefore);
                assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM music_recommendation WHERE title = 'Synthetic Song'", Integer.class))
                        .isEqualTo(1);

                assertThat(jdbc.queryForList("SELECT slug FROM games ORDER BY sort_order", String.class))
                        .containsExactly("maptap", "geohistory", "tradle");
                for (String table : List.of("game_players", "game_channels", "game_messages",
                        "game_message_deletions", "game_results", "game_processing_failures")) {
                    assertThat(count(jdbc, table)).as(table + " starts empty").isZero();
                }
            }
        }
    }

    @Test
    void upgradesAV4DatabaseWithGamesDataToV5WithoutTouchingIt() throws SQLException {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(TestcontainersConfiguration.POSTGRES_IMAGE)) {
            postgres.start();
            assertThat(flyway(postgres, "4").migrate().targetSchemaVersion).isEqualTo("4");

            try (Connection connection = DriverManager.getConnection(
                    postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())) {
                JdbcTemplate jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
                assertThat(tableExists(jdbc, "game_recaps")).isFalse();

                // Synthetic games data, as the local development database has after V4.
                jdbc.update("INSERT INTO game_channels (discord_channel_id, role) VALUES (11, 'scores')");
                jdbc.update("INSERT INTO game_players (discord_user_id) VALUES (101)");
                Long playerId = jdbc.queryForObject("SELECT id FROM game_players", Long.class);
                jdbc.update("""
                        INSERT INTO game_messages (discord_message_id, discord_channel_id, player_id, posted_at,
                                                   parse_issues, parser_set_version)
                        VALUES (1001, 11, ?, ?, '[]', '0.2.0')""", playerId, VISIT_AT);
                jdbc.update("""
                        INSERT INTO game_results (discord_message_id, player_id, game, puzzle_kind, puzzle_key,
                                                  puzzle_number, position, solved, attempts, max_attempts,
                                                  details, parser_version)
                        VALUES (1001, ?, 'tradle', 'number', '1700', 1700, 0, true, 3, 6,
                                '{"grid":["🟩🟨⬜⬜⬜","🟩🟩🟨⬜⬜","🟩🟩🟩🟩🟩"]}', 'tradle/1')""", playerId);
                Map<String, List<Map<String, Object>>> before = gamesData(jdbc);

                MigrateResult toV5 = flyway(postgres, "5").migrate();
                assertThat(toV5.initialSchemaVersion).isEqualTo("4");
                assertThat(toV5.targetSchemaVersion).isEqualTo("5");
                assertThat(toV5.migrationsExecuted).isEqualTo(1);

                assertThat(gamesData(jdbc)).isEqualTo(before);
                assertThat(count(jdbc, "game_recaps")).isZero();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM counted_game_results", Integer.class)).isEqualTo(1);
            }
        }
    }

    @Test
    void upgradesAV5DatabaseWithGamesDataToV6WithoutErasingAnyone() throws SQLException {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(TestcontainersConfiguration.POSTGRES_IMAGE)) {
            postgres.start();
            assertThat(flyway(postgres, "5").migrate().targetSchemaVersion).isEqualTo("5");

            try (Connection connection = DriverManager.getConnection(
                    postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())) {
                JdbcTemplate jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));

                // Synthetic games data: a public and a hidden player, a message and a result.
                jdbc.update("INSERT INTO game_channels (discord_channel_id, role) VALUES (11, 'scores')");
                jdbc.update("""
                        INSERT INTO game_players (discord_user_id, is_public, public_name, public_slug, consent_updated_at)
                        VALUES (101, true, 'Synthetic', 'synthetic', ?)""", VISIT_AT);
                jdbc.update("INSERT INTO game_players (discord_user_id) VALUES (102)");
                Long playerId = jdbc.queryForObject("SELECT id FROM game_players WHERE discord_user_id = 101", Long.class);
                jdbc.update("""
                        INSERT INTO game_messages (discord_message_id, discord_channel_id, player_id, posted_at,
                                                   parse_issues, parser_set_version)
                        VALUES (1001, 11, ?, ?, '[]', '0.2.0')""", playerId, VISIT_AT);
                jdbc.update("""
                        INSERT INTO game_results (discord_message_id, player_id, game, puzzle_kind, puzzle_key,
                                                  puzzle_number, position, solved, attempts, max_attempts,
                                                  details, parser_version)
                        VALUES (1001, ?, 'tradle', 'number', '1700', 1700, 0, true, 3, 6,
                                '{"grid":["🟩🟨⬜⬜⬜","🟩🟩🟨⬜⬜","🟩🟩🟩🟩🟩"]}', 'tradle/1')""", playerId);
                Map<String, List<Map<String, Object>>> before = gamesData(jdbc);

                MigrateResult toV6 = flyway(postgres, "latest").migrate();
                assertThat(toV6.initialSchemaVersion).isEqualTo("5");
                assertThat(toV6.targetSchemaVersion).isEqualTo("6");
                assertThat(toV6.migrationsExecuted).isEqualTo(1);

                // Every row is unchanged apart from the new, empty column.
                Map<String, List<Map<String, Object>>> after = gamesData(jdbc);
                assertThat(after.get("game_players")).allSatisfy(row -> assertThat(row.get("erased_at")).isNull());
                after.get("game_players").forEach(row -> row.remove("erased_at"));
                assertThat(after).isEqualTo(before);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM counted_game_results", Integer.class)).isEqualTo(1);
            }
        }
    }

    private static Map<String, List<Map<String, Object>>> gamesData(JdbcTemplate jdbc) {
        Map<String, List<Map<String, Object>>> data = new java.util.LinkedHashMap<>();
        for (String table : List.of("games", "game_channels", "game_players", "game_messages", "game_results")) {
            data.put(table, jdbc.queryForList("SELECT * FROM " + table + " ORDER BY 1"));
        }
        return data;
    }

    private static Flyway flyway(PostgreSQLContainer<?> postgres, String target) {
        return Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target(target)
                .load();
    }

    private static boolean tableExists(JdbcTemplate jdbc, String table) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT to_regclass(?) IS NOT NULL", Boolean.class, table));
    }

    private static int count(JdbcTemplate jdbc, String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }
}
