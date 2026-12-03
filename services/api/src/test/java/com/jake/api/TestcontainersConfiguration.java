package com.jake.api;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * A disposable PostgreSQL for tests that need a database (decision 8).
 *
 * <p>{@code @ServiceConnection} registers the container's connection details as a bean. Spring
 * Boot builds the DataSource, and therefore runs Flyway, from that bean instead of
 * {@code spring.datasource.*}, so any {@code SPRING_DATASOURCE_*} environment variables are
 * ignored and these tests can never reach the development or production database. The
 * container starts before the DataSource is created and is removed when the test JVM exits.
 *
 * <p>The image matches the PostgreSQL major version used in Docker Compose.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    public static final DockerImageName POSTGRES_IMAGE = DockerImageName.parse("postgres:15-alpine");

    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> postgresContainer() {
        return new PostgreSQLContainer<>(POSTGRES_IMAGE);
    }
}
