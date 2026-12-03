package com.jake.api.games;

import java.time.Instant;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import com.jake.api.TestcontainersConfiguration;
import com.jake.api.model.games.GameChannel;
import com.jake.api.model.games.GameChannel.Role;
import com.jake.api.model.games.NewGameChannel;
import com.jake.api.repo.games.GameChannelRepository;

import static com.jake.api.games.GamesTestData.T0;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ResourceLock("games-schema-data")
class GameChannelRepositoryTest {

    private static final Instant START = Instant.parse("2026-10-23T04:00:00Z");
    private static final Instant END = Instant.parse("2026-11-20T17:30:00.123456Z");

    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PostgreSQLContainer<?> postgres;
    @Autowired GameChannelRepository channels;

    @BeforeEach
    void freshGameTables() {
        GamesTestData.resetGameTables(jdbc, dataSource, postgres);
    }

    @Test
    void registersAndReadsBothRoles() {
        assertThat(channels.insertIfAbsent(new NewGameChannel(11, Role.LEGACY, START, END, null))).isTrue();
        assertThat(channels.insertIfAbsent(new NewGameChannel(12, Role.SCORES, null, null, END))).isTrue();

        GameChannel legacy = channels.findById(11).orElseThrow();
        assertThat(legacy.role()).isEqualTo(Role.LEGACY);
        assertThat(legacy.windowStart()).isEqualTo(START);
        assertThat(legacy.windowEnd()).isEqualTo(END);
        assertThat(legacy.reactionsSince()).isNull();
        assertThat(legacy.checkpointMessageId()).isNull();
        assertThat(legacy.frozenAt()).isNull();
        assertThat(legacy.createdAt()).isNotNull();

        GameChannel scores = channels.findById(12).orElseThrow();
        assertThat(scores.role()).isEqualTo(Role.SCORES);
        assertThat(scores.windowStart()).isNull();
        assertThat(scores.windowEnd()).isNull();
        assertThat(scores.reactionsSince()).isEqualTo(END);

        assertThat(jdbc.queryForObject("SELECT role FROM game_channels WHERE discord_channel_id = 12", String.class))
                .isEqualTo("scores");
        assertThat(channels.findById(13)).isEmpty();
    }

    @Test
    void registeringAgainChangesNothingIncludingCheckpointAndFreeze() {
        channels.insertIfAbsent(new NewGameChannel(11, Role.LEGACY, START, END, null));
        jdbc.update("UPDATE game_channels SET checkpoint_message_id = 500, frozen_at = ?, updated_at = ? WHERE discord_channel_id = 11",
                T0.plusDays(1), T0);
        GameChannel before = channels.findById(11).orElseThrow();

        assertThat(channels.insertIfAbsent(new NewGameChannel(11, Role.SCORES, null, null, START))).isFalse();

        GameChannel after = channels.findById(11).orElseThrow();
        assertThat(after).isEqualTo(before);
        assertThat(after.checkpointMessageId()).isEqualTo(500L);
        assertThat(after.frozenAt()).isEqualTo(T0.plusDays(1).toInstant());
        assertThat(after.role()).isEqualTo(Role.LEGACY);
    }
}
