package com.jake.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Starts the whole application against a disposable PostgreSQL container, so Flyway applies
 * every migration to a fresh database. Needs Docker; the controller tests do not.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ApiApplicationTests {

	@Autowired JdbcTemplate jdbc;
	@Autowired PostgreSQLContainer<?> postgres;

	@Test
	void contextLoads() {
	}

	/**
	 * A secondary check only: isolation comes from {@code @ServiceConnection}
	 * (see {@link TestcontainersConfiguration}), which takes effect before Flyway runs.
	 */
	@Test
	void usesTheDisposableContainerDatabase() {
		String database = jdbc.queryForObject("select current_database()", String.class);
		assertThat(database)
				.isEqualTo(postgres.getDatabaseName())
				.isNotEqualToIgnoringCase("pwDEV")
				.isNotEqualToIgnoringCase("pwPROD");
		assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where success", Integer.class))
				.as("every migration applied to the fresh database")
				.isGreaterThanOrEqualTo(3);
	}
}
