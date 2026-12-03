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
 * Upgrading an existing V3 database (the state of the development and production databases
 * today) to V4 keeps the website's data. Uses its own disposable container and the Flyway API
 * directly, with no Spring context, so it can stop at V3 first.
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

                MigrateResult toLatest = flyway(postgres, "latest").migrate();
                assertThat(toLatest.initialSchemaVersion).isEqualTo("3");
                assertThat(toLatest.targetSchemaVersion).isEqualTo("4");
                assertThat(toLatest.migrationsExecuted).isEqualTo(1);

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
