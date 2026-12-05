package com.jake.api.memorycard;

import static com.jake.api.memorycard.IngestFixtures.ALICE;
import static com.jake.api.memorycard.IngestFixtures.BOB;
import static com.jake.api.memorycard.IngestFixtures.DAY;
import static com.jake.api.memorycard.IngestFixtures.LEGACY_CHANNEL;
import static com.jake.api.memorycard.IngestFixtures.SCORES_CHANNEL;
import static com.jake.api.memorycard.IngestFixtures.T0;
import static com.jake.api.memorycard.IngestFixtures.error;
import static com.jake.api.memorycard.IngestFixtures.geoHistory;
import static com.jake.api.memorycard.IngestFixtures.mapTap;
import static com.jake.api.memorycard.IngestFixtures.message;
import static com.jake.api.memorycard.IngestFixtures.tradle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Personal-data erasure (V6, D65) against PostgreSQL: what it removes, what it keeps, that nothing
 * brings the data back, idempotency, confirmation, atomicity and the restoration safeguards.
 * Synthetic players and IDs only.
 */
@ExtendWith(OutputCaptureExtension.class)
class PlayerErasureTest extends MemorycardDatabaseTest {

    private static final long UNKNOWN = 4242;

    @Autowired MockMvc mvc;
    @Autowired RecapService recaps;

    @BeforeEach
    void twoPlayers() {
        // Alice: three messages (one deleted later), a failure record, an exclusion; public.
        put(message(100, ALICE, T0, mapTap(0, DAY, 821), geoHistory(1, DAY, 700)));
        put(message(101, ALICE, T0.plusSeconds(60), tradle(0, 1700, true, 3)));
        put(message(102, ALICE, T0.plusSeconds(120), mapTap(0, DAY.minusDays(1), 650)));
        admin.recordFailure(101, SCORES_CHANNEL, "discord_fetch_failed");
        long excluded = jdbc.queryForObject("SELECT id FROM game_results WHERE discord_message_id = 102", Long.class);
        admin.exclude(excluded, "synthetic exclusion");
        ingest.recordDeletions(SCORES_CHANNEL, List.of(101L), T0.plusSeconds(300), false);
        admin.updatePlayer(ALICE, new AdminApi.PlayerUpdate(true, "Alice", "alice"));
        // Bob: one message, public; never affected.
        put(message(200, BOB, T0, mapTap(0, DAY, 900)));
        admin.recordFailure(200, SCORES_CHANNEL, "discord_fetch_failed");
        admin.updatePlayer(BOB, new AdminApi.PlayerUpdate(true, "Bob", "bob"));
    }

    private AdminApi.Erasure erase(long discordUserId) {
        return admin.erasePlayer(discordUserId, new AdminApi.PlayerErasure(Long.toString(discordUserId)));
    }

    private Map<String, Object> playerRow(long discordUserId) {
        return jdbc.queryForMap("""
                SELECT is_public, public_name, public_slug, consent_updated_at, erased_at, created_at
                FROM game_players WHERE discord_user_id = ?""", discordUserId);
    }

    /** Every row of every games table that is not Alice's, for "Bob is untouched" checks. */
    private Map<String, List<Map<String, Object>>> othersData() {
        Map<String, List<Map<String, Object>>> data = new LinkedHashMap<>();
        data.put("players", jdbc.queryForList("SELECT * FROM game_players WHERE discord_user_id <> ? ORDER BY id", ALICE));
        data.put("messages", jdbc.queryForList("""
                SELECT m.* FROM game_messages m JOIN game_players p ON p.id = m.player_id
                WHERE p.discord_user_id <> ? ORDER BY 1""", ALICE));
        data.put("results", jdbc.queryForList("""
                SELECT r.* FROM game_results r JOIN game_players p ON p.id = r.player_id
                WHERE p.discord_user_id <> ? ORDER BY 1""", ALICE));
        data.put("failures", jdbc.queryForList("SELECT * FROM game_processing_failures WHERE discord_message_id = 200"));
        data.put("tombstones", jdbc.queryForList("SELECT * FROM game_message_deletions ORDER BY 1"));
        data.put("channels", jdbc.queryForList("SELECT * FROM game_channels ORDER BY 1"));
        return data;
    }

    private Map<String, List<Map<String, Object>>> everything() {
        Map<String, List<Map<String, Object>>> data = new LinkedHashMap<>();
        for (String table : List.of("game_players", "game_messages", "game_results", "game_processing_failures",
                "game_message_deletions", "game_channels")) {
            data.put(table, jdbc.queryForList("SELECT * FROM " + table + " ORDER BY 1"));
        }
        return data;
    }

    @Test
    void erasureRemovesThePlayersDataAndKeepsOnlyTheBareIdentity() throws Exception {
        Map<String, List<Map<String, Object>>> others = othersData();

        AdminApi.Erasure erasure = erase(ALICE);
        assertThat(erasure.alreadyErased()).isFalse();
        assertThat(erasure.messages()).isEqualTo(3);
        assertThat(erasure.results()).isEqualTo(4);
        assertThat(erasure.failures()).isEqualTo(1);
        assertThat(erasure.erasedAt()).isNotNull();

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM game_messages m JOIN game_players p ON p.id = m.player_id
                WHERE p.discord_user_id = ?""", Integer.class, ALICE)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_results WHERE discord_message_id IN (100, 101, 102)",
                Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_processing_failures WHERE discord_message_id = 101",
                Integer.class)).isZero();
        // The tombstone of a deleted message stays: a bare message ID with no author.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_message_deletions WHERE discord_message_id = 101",
                Integer.class)).isEqualTo(1);

        Map<String, Object> row = playerRow(ALICE);
        assertThat(row.get("is_public")).isEqualTo(false);
        assertThat(row.get("public_name")).isNull();
        assertThat(row.get("public_slug")).isNull();
        assertThat(row.get("consent_updated_at")).isNull();
        assertThat(row.get("erased_at")).isNotNull();

        // Everyone else is untouched, and Alice is gone from every population.
        assertThat(othersData()).isEqualTo(others);
        assertThat(counted()).containsExactly("1002 maptap 2026-03-03 900");
        assertThat(recaps.data(DAY).games()).flatExtracting(RecapApi.RecapGame::entries)
                .extracting(RecapApi.RecapEntry::discordUserId).containsOnly("1002");
        mvc.perform(get("/games/players")).andExpect(status().isOk())
                .andExpect(jsonPath("$.players[*].player.slug").value(org.hamcrest.Matchers.contains("bob")));
        mvc.perform(get("/games/maptap/players/alice/history")).andExpect(status().isNotFound());
        String leaderboard = mvc.perform(get("/internal/memorycard/stats/maptap/leaderboard")
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(leaderboard).doesNotContain(Long.toString(ALICE)).contains(Long.toString(BOB));
        assertThat(admin.players().players()).filteredOn(p -> p.discordUserId().equals(Long.toString(ALICE)))
                .singleElement().satisfies(p -> {
                    assertThat(p.isPublic()).isFalse();
                    assertThat(p.publicName()).isNull();
                    assertThat(p.erasedAt()).isNotNull();
                });
    }

    @Test
    void nothingBringsAnErasedPlayersDataBack() {
        erase(ALICE);
        admin.freeze(LEGACY_CHANNEL);
        Map<String, List<Map<String, Object>>> after = everything();

        // A replay (catch-up, reprocess), an edit, a new post, an error-only post and a forced
        // import into a frozen legacy channel: all ignored, nothing stored.
        List<IngestService.MessageInput> attempts = List.of(
                message(100, ALICE, T0, mapTap(0, DAY, 821), geoHistory(1, DAY, 700)),
                message(100, ALICE, T0, T0.plusSeconds(30), List.of(mapTap(0, DAY, 999)), List.of()),
                message(103, ALICE, T0.plusSeconds(400), mapTap(0, DAY, 777)),
                message(104, ALICE, T0.plusSeconds(500), null, List.of(), List.of(error("tradle", 0, "grid_row_count"))));
        for (IngestService.MessageInput attempt : attempts) {
            IngestApi.Outcome outcome = put(attempt);
            assertThat(outcome.status()).isEqualTo("ignored");
            assertThat(outcome.activeGames()).isEmpty();
            assertThat(outcome.confirmedGames()).isEmpty();
        }
        IngestService.MessageInput legacy = new IngestService.MessageInput(105, LEGACY_CHANNEL, ALICE,
                Instant.parse("2026-02-01T12:00:00Z"), null, List.of(mapTap(0, DAY.minusDays(30), 640)), List.of());
        assertThat(ingest.ingest("0.2.0", true, List.of(legacy)).get(0).status()).isEqualTo("ignored");

        assertThat(everything()).isEqualTo(after);
    }

    @Test
    void anErasedIdentityCannotBeChangedOrRepublished() {
        erase(ALICE);
        for (AdminApi.PlayerUpdate update : List.of(new AdminApi.PlayerUpdate(true, "Alice", "alice"),
                new AdminApi.PlayerUpdate(true, "Someone Else", "someone"), new AdminApi.PlayerUpdate(false, null, null))) {
            assertThatThrownBy(() -> admin.updatePlayer(ALICE, update))
                    .isInstanceOfSatisfying(InternalApiException.class, e -> {
                        assertThat(e.code()).isEqualTo("player_erased");
                        assertThat(e.status().value()).isEqualTo(409);
                    });
        }
        assertThat(playerRow(ALICE).get("is_public")).isEqualTo(false);
        assertThat(playerRow(ALICE).get("public_slug")).isNull();
        // The freed slug can be used by someone else.
        admin.updatePlayer(UNKNOWN, new AdminApi.PlayerUpdate(true, "Alice Two", "alice"));
    }

    @Test
    void erasingIsIdempotentAndAnUnknownUserIsRefusedFromTheStart() {
        AdminApi.Erasure first = erase(ALICE);
        AdminApi.Erasure second = erase(ALICE);
        assertThat(second.alreadyErased()).isTrue();
        assertThat(List.of(second.messages(), second.results(), second.failures())).containsOnly(0);
        assertThat(second.erasedAt()).isEqualTo(first.erasedAt());

        // A person who never posted (or an erasure re-applied after restoring an older backup).
        AdminApi.Erasure unknown = erase(UNKNOWN);
        assertThat(unknown.alreadyErased()).isFalse();
        assertThat(List.of(unknown.messages(), unknown.results(), unknown.failures())).containsOnly(0);
        assertThat(put(message(300, UNKNOWN, T0, mapTap(0, DAY, 500))).status()).isEqualTo("ignored");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_messages WHERE discord_message_id = 300", Integer.class))
                .isZero();
    }

    @Test
    void erasureNeedsTheIdRepeatedAsConfirmation() {
        Map<String, List<Map<String, Object>>> before = everything();
        for (String confirm : new String[] {null, "", "1002", " 1001", "1001 "}) {
            assertThatThrownBy(() -> admin.erasePlayer(ALICE, new AdminApi.PlayerErasure(confirm)))
                    .isInstanceOfSatisfying(InternalApiException.class,
                            e -> assertThat(e.code()).isEqualTo("erasure_not_confirmed"));
        }
        assertThat(everything()).isEqualTo(before);
    }

    @Test
    void aFailureDuringErasureLeavesEverythingAsItWas() {
        Map<String, List<Map<String, Object>>> before = everything();
        // The final statement fails after every delete has run in the same transaction.
        jdbc.execute("""
                CREATE FUNCTION test_fail_erasure() RETURNS trigger LANGUAGE plpgsql AS
                $$ BEGIN RAISE EXCEPTION 'synthetic failure'; END $$""");
        jdbc.execute("""
                CREATE TRIGGER test_fail_erasure BEFORE UPDATE OF erased_at ON game_players
                FOR EACH ROW EXECUTE FUNCTION test_fail_erasure()""");
        try {
            assertThatThrownBy(() -> erase(ALICE)).isInstanceOf(RuntimeException.class);
        } finally {
            jdbc.execute("DROP TRIGGER test_fail_erasure ON game_players");
            jdbc.execute("DROP FUNCTION test_fail_erasure()");
        }
        assertThat(everything()).isEqualTo(before);
        assertThat(playerRow(ALICE).get("is_public")).isEqualTo(true);
    }

    @Test
    void theErasureLogCarriesCountsButNoUserIdOrName(CapturedOutput output) {
        long author = 987_654_321_012_345L;
        put(message(300, author, T0, mapTap(0, DAY, 500)));
        admin.updatePlayer(author, new AdminApi.PlayerUpdate(true, "Synthetic Name", "synthetic-name"));
        admin.erasePlayer(author, new AdminApi.PlayerErasure(Long.toString(author)));
        assertThat(output.getAll()).contains("memorycard player erased row=").contains("messages=1")
                .doesNotContain(Long.toString(author)).doesNotContain("Synthetic Name").doesNotContain("synthetic-name");
    }

    @Test
    void theDatabaseRefusesAnErasedRowThatStillHasAPublicIdentity() {
        assertThatThrownBy(() -> jdbc.update("UPDATE game_players SET erased_at = now() WHERE discord_user_id = ?", BOB))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("game_players_erased_is_bare");
    }

    @Test
    void theHttpEndpointNeedsTheTokenStrictJsonAndTheConfirmation() throws Exception {
        String path = "/internal/memorycard/players/" + ALICE + "/erase";
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":\"1001\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(path).header("Authorization", "Bearer " + TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirm\":\"1001\",\"extra\":1}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path).header("Authorization", "Bearer " + TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirm\":\"1002\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("erasure_not_confirmed"));
        mvc.perform(post(path).header("Authorization", "Bearer " + TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirm\":\"1001\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discordUserId").value("1001"))
                .andExpect(jsonPath("$.alreadyErased").value(false))
                .andExpect(jsonPath("$.messages").value(3));
        mvc.perform(post("/internal/memorycard/players/" + ALICE).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().is4xxClientError());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                        "/internal/memorycard/players/" + ALICE).header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isPublic\":true,\"publicName\":\"Alice\",\"publicSlug\":\"alice\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("player_erased"));
    }

    @Test
    void theChannelSummaryListsErasedPlayersForImportVerification() throws Exception {
        erase(ALICE);
        mvc.perform(get("/internal/memorycard/channels/" + SCORES_CHANNEL + "/summary")
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.erasedPlayers").value(org.hamcrest.Matchers.contains("1001")))
                .andExpect(jsonPath("$.countedByPlayer[*].key").value(org.hamcrest.Matchers.everyItem(
                        org.hamcrest.Matchers.is("1002"))));
    }
}
