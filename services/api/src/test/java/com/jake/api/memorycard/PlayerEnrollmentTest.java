package com.jake.api.memorycard;

import static com.jake.api.memorycard.IngestFixtures.ALICE;
import static com.jake.api.memorycard.IngestFixtures.BOB;
import static com.jake.api.memorycard.IngestFixtures.DAY;
import static com.jake.api.memorycard.IngestFixtures.LEGACY_CHANNEL;
import static com.jake.api.memorycard.IngestFixtures.SCORES_CHANNEL;
import static com.jake.api.memorycard.IngestFixtures.T0;
import static com.jake.api.memorycard.IngestFixtures.error;
import static com.jake.api.memorycard.IngestFixtures.mapTap;
import static com.jake.api.memorycard.IngestFixtures.tradle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.jake.api.repo.games.GamePlayerRepository;

/**
 * Automatic enrollment (D83) against PostgreSQL: who is enrolled and when, generated names and
 * slugs, that it happens once, that the owner's decisions and erasures always win, and concurrent
 * first submissions. Synthetic names and IDs only.
 */
@ExtendWith(OutputCaptureExtension.class)
class PlayerEnrollmentTest extends MemorycardDatabaseTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final long CAROL = 1003;
    private static final long DAVE = 1004;

    @Autowired MockMvc mvc;
    @Autowired GamePlayerRepository players;
    @Autowired PlatformTransactionManager transactionManager;

    private final ExecutorService pool = Executors.newFixedThreadPool(4);

    @AfterEach
    void stopPool() {
        pool.shutdownNow();
    }

    private static IngestService.MessageInput scores(long messageId, long author, String name, Instant postedAt,
                                                     IngestApi.Result... results) {
        return new IngestService.MessageInput(messageId, SCORES_CHANNEL, author, postedAt, null, List.of(results),
                List.of(), name);
    }

    private Map<String, Object> row(long discordUserId) {
        return jdbc.queryForMap("""
                SELECT is_public, public_name, public_slug, consent_updated_at, erased_at
                FROM game_players WHERE discord_user_id = ?""", discordUserId);
    }

    private void assertPublic(long discordUserId, String name, String slug) {
        Map<String, Object> row = row(discordUserId);
        assertThat(row.get("is_public")).isEqualTo(true);
        assertThat(row.get("public_name")).isEqualTo(name);
        assertThat(row.get("public_slug")).isEqualTo(slug);
        assertThat(row.get("consent_updated_at")).isNotNull();
    }

    private void assertUndecided(long discordUserId) {
        Map<String, Object> row = row(discordUserId);
        assertThat(row.get("is_public")).isEqualTo(false);
        assertThat(row.get("public_name")).isNull();
        assertThat(row.get("consent_updated_at")).isNull();
    }

    // --- Who is enrolled ---------------------------------------------------------------------

    @Test
    void aFirstValidScoresSubmissionEnrollsTheAuthorPublicly(CapturedOutput output) throws Exception {
        IngestApi.Outcome outcome = put(scores(100, ALICE, "Alex Example", T0, mapTap(0, DAY, 821)));

        assertThat(outcome.status()).isEqualTo("created");
        assertThat(outcome.confirmedGames()).containsExactly("maptap");
        assertPublic(ALICE, "Alex Example", "alex-example");
        String directory = mvc.perform(get("/games/players")).andExpect(status().isOk())
                .andExpect(jsonPath("$.players[*].player.slug").value(Matchers.contains("alex-example")))
                .andExpect(jsonPath("$.players[*].player.name").value(Matchers.contains("Alex Example")))
                .andReturn().getResponse().getContentAsString();
        assertThat(directory).doesNotContain(Long.toString(ALICE));
        mvc.perform(get("/games/maptap/players/alex-example/history")).andExpect(status().isOk());
        // Logs carry the message ID only: never the name or the user ID.
        assertThat(output.getAll()).contains("memorycard player enrolled message=100")
                .doesNotContain("Alex Example").doesNotContain("user=" + ALICE);
    }

    @Test
    void theLegacyChannelNeverEnrolls() {
        put(new IngestService.MessageInput(50, LEGACY_CHANNEL, ALICE, Instant.parse("2026-02-01T00:00:00Z"), null,
                List.of(mapTap(0, java.time.LocalDate.of(2026, 2, 1), 700)), List.of(), "Alex"));
        assertUndecided(ALICE);
    }

    @Test
    void messagesWithoutAValidResultNeverEnroll() {
        // Only an error issue: stored for review, but nothing valid.
        IngestApi.Outcome issueOnly = put(new IngestService.MessageInput(100, SCORES_CHANNEL, ALICE, T0, null,
                List.of(), List.of(error("tradle", 0, "grid_row_count")), "Alex"));
        assertThat(issueOnly.status()).isEqualTo("created");
        assertUndecided(ALICE);
        // An ordinary message (nothing parsed): ignored, no player row at all.
        assertThat(put(scores(101, BOB, "Bo", T0)).status()).isEqualTo("ignored");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_players WHERE discord_user_id = ?", Integer.class, BOB))
                .isZero();
        // A result the server rejects (a MapTap score over the maximum).
        put(scores(102, CAROL, "Cy", T0, mapTap(0, DAY, 5000)));
        assertUndecided(CAROL);
    }

    @Test
    void withoutANameTheAuthorStaysUndecidedUntilANamedSubmission() {
        put(scores(100, ALICE, null, T0, mapTap(0, DAY, 821)));
        assertUndecided(ALICE);
        // A replay of the same message with the name (a reprocess) enrolls: still a valid submission.
        assertThat(put(scores(100, ALICE, "Alex", T0, mapTap(0, DAY, 821))).status()).isEqualTo("unchanged");
        assertPublic(ALICE, "Alex", "alex");
    }

    // --- Names and slugs ---------------------------------------------------------------------

    @Test
    void duplicateAndUnusualNamesGetDistinctNamesAndValidSlugs() {
        put(scores(100, ALICE, "Alex", T0, mapTap(0, DAY, 821)));
        put(scores(200, BOB, "  alex ", T0, mapTap(0, DAY, 700)));
        put(scores(300, CAROL, "🎯🎯", T0, mapTap(0, DAY, 600)));
        put(scores(400, DAVE, "Zoë​ " + "z".repeat(60), T0, mapTap(0, DAY, 500)));

        assertPublic(ALICE, "Alex", "alex");
        assertPublic(BOB, "alex (2)", "alex-2");
        assertPublic(CAROL, "🎯🎯", "player");
        assertPublic(DAVE, "Zoë " + "z".repeat(36), "zoe-" + "z".repeat(36));
    }

    @Test
    void aGeneratedSlugAvoidsAnOwnerChosenOne() {
        admin.updatePlayer(CAROL, new AdminApi.PlayerUpdate(true, "Someone", "alex"));
        put(scores(100, ALICE, "Alex", T0, mapTap(0, DAY, 821)));
        assertPublic(ALICE, "Alex", "alex-2");
    }

    // --- Once only, and the owner always wins ------------------------------------------------

    @Test
    void laterSubmissionsEditsAndReplaysKeepTheFirstName() {
        put(scores(100, ALICE, "Alex", T0, mapTap(0, DAY, 821)));
        Object enrolledAt = row(ALICE).get("consent_updated_at");

        put(scores(101, ALICE, "Renamed In Discord", T0.plusSeconds(60), tradle(0, 1700, true, 3)));
        put(new IngestService.MessageInput(100, SCORES_CHANNEL, ALICE, T0, T0.plusSeconds(90),
                List.of(mapTap(0, DAY, 830)), List.of(), "Another Name"));
        ingest.ingest("0.2.0", true, List.of(scores(100, ALICE, "Forced", T0, mapTap(0, DAY, 821))));

        assertPublic(ALICE, "Alex", "alex");
        assertThat(row(ALICE).get("consent_updated_at")).isEqualTo(enrolledAt);
    }

    @Test
    void anOwnerRenameIsKeptAcrossLaterSubmissions() {
        put(scores(100, ALICE, "Alex", T0, mapTap(0, DAY, 821)));
        AdminApi.Player renamed = admin.updatePlayer(ALICE, new AdminApi.PlayerUpdate(true, "Al", null));
        assertThat(renamed.publicSlug()).isEqualTo("alex"); // the profile link stays
        put(scores(101, ALICE, "Alex", T0.plusSeconds(60), tradle(0, 1700, true, 3)));
        assertPublic(ALICE, "Al", "alex");
    }

    @Test
    void aHiddenPlayerIsNeverRepublished() {
        put(scores(100, ALICE, "Alex", T0, mapTap(0, DAY, 821)));
        admin.updatePlayer(ALICE, new AdminApi.PlayerUpdate(false, null, null));
        put(scores(101, ALICE, "Alex", T0.plusSeconds(60), tradle(0, 1700, true, 3)));
        put(scores(100, ALICE, "Alex", T0, mapTap(0, DAY, 821)));
        // Hidden before ever posting (an opt-out recorded in advance).
        admin.updatePlayer(BOB, new AdminApi.PlayerUpdate(false, null, null));
        put(scores(200, BOB, "Bo", T0, mapTap(0, DAY, 700)));

        for (long hidden : new long[] {ALICE, BOB}) {
            Map<String, Object> row = row(hidden);
            assertThat(row.get("is_public")).isEqualTo(false);
            assertThat(row.get("public_name")).isNull();
            assertThat(row.get("consent_updated_at")).isNotNull();
        }
    }

    @Test
    void anErasedPlayerIsNeverEnrolled() {
        put(scores(100, ALICE, "Alex", T0, mapTap(0, DAY, 821)));
        admin.erasePlayer(ALICE, new AdminApi.PlayerErasure(Long.toString(ALICE)));
        assertThat(put(scores(101, ALICE, "Alex", T0.plusSeconds(60), tradle(0, 1700, true, 3))).status())
                .isEqualTo("ignored");
        // Erased before ever posting.
        admin.erasePlayer(BOB, new AdminApi.PlayerErasure(Long.toString(BOB)));
        assertThat(put(scores(200, BOB, "Bo", T0, mapTap(0, DAY, 700))).status()).isEqualTo("ignored");

        for (long erased : new long[] {ALICE, BOB}) {
            Map<String, Object> row = row(erased);
            assertThat(row.get("is_public")).isEqualTo(false);
            assertThat(row.get("public_name")).isNull();
            assertThat(row.get("erased_at")).isNotNull();
        }
    }

    @Test
    void theOwnerCanPublishWithoutASlug() {
        put(new IngestService.MessageInput(50, LEGACY_CHANNEL, ALICE, Instant.parse("2026-02-01T00:00:00Z"), null,
                List.of(mapTap(0, java.time.LocalDate.of(2026, 2, 1), 700)), List.of(), null));
        put(scores(100, BOB, "Zoë", T0, mapTap(0, DAY, 821)));

        AdminApi.Player published = admin.updatePlayer(ALICE, new AdminApi.PlayerUpdate(true, "Zoe", null));
        assertThat(published.publicSlug()).isEqualTo("zoe-2");
        assertThatThrownBy(() -> admin.updatePlayer(DAVE, new AdminApi.PlayerUpdate(true, null, null)))
                .isInstanceOfSatisfying(InternalApiException.class,
                        e -> assertThat(e.code()).isEqualTo("public_requires_name"));
        // A hidden player republished by the owner gets a fresh slug.
        admin.updatePlayer(BOB, new AdminApi.PlayerUpdate(false, null, null));
        assertThat(admin.updatePlayer(BOB, new AdminApi.PlayerUpdate(true, "Zoë", null)).publicSlug()).isEqualTo("zoe");
    }

    @Test
    void theInternalEndpointAcceptsTheNameAndRejectsUnknownFields() throws Exception {
        String body = """
                {"parserSetVersion": "0.2.0", "force": false, "messages": [{
                  "messageId": "100", "channelId": "%d", "authorId": "%d",
                  "postedAt": "2026-03-03T14:00:00Z", "editedAt": null,
                  "results": [{"game": "maptap", "position": 0, "puzzle": {"date": "2026-03-03"},
                    "score": 821, "maxScore": 1000, "details": %s, "parserVersion": "maptap/1", "warnings": []}],
                  "issues": [], "authorName": "Alex"}]}""".formatted(SCORES_CHANNEL, ALICE, IngestFixtures.MAPTAP_DETAILS);
        mvc.perform(MockMvcRequestBuilders.put("/internal/memorycard/messages").header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.messages[0].status").value("created"));
        assertPublic(ALICE, "Alex", "alex");
        mvc.perform(get("/internal/memorycard/players").header("Authorization", "Bearer " + TOKEN))
                .andExpect(jsonPath("$.players[0].publicName").value("Alex"));
    }

    // --- Concurrency -------------------------------------------------------------------------

    /** Runs {@code lock} in its own transaction and keeps it open until the latch is released. */
    private CountDownLatch hold(Runnable lock) throws InterruptedException {
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            lock.run();
            locked.countDown();
            try {
                release.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        assertThat(locked.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS)).isTrue();
        return release;
    }

    private void awaitWaiters(int count) throws InterruptedException {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject("""
                    SELECT count(*) FROM pg_stat_activity
                    WHERE datname = current_database() AND wait_event_type = 'Lock'""", Integer.class);
            if (waiting != null && waiting >= count) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("Fewer than " + count + " sessions blocked on a lock within " + TIMEOUT);
    }

    @Test
    void concurrentFirstSubmissionsWithTheSameNameGetDistinctSlugs() throws Exception {
        CountDownLatch release = hold(players::lockIdentities);
        Future<IngestApi.Outcome> alice = pool.submit(() -> put(scores(100, ALICE, "Alex", T0, mapTap(0, DAY, 821))));
        Future<IngestApi.Outcome> bob = pool.submit(() -> put(scores(200, BOB, "Alex", T0, mapTap(0, DAY, 700))));
        awaitWaiters(2); // both messages committed; both enrollments wait for the identity lock
        release.countDown();

        assertThat(alice.get(10, TimeUnit.SECONDS).status()).isEqualTo("created");
        assertThat(bob.get(10, TimeUnit.SECONDS).status()).isEqualTo("created");
        assertThat(jdbc.queryForList("SELECT public_slug FROM game_players ORDER BY public_slug", String.class))
                .containsExactly("alex", "alex-2");
        assertThat(jdbc.queryForList("SELECT public_name FROM game_players ORDER BY public_name", String.class))
                .containsExactly("Alex", "Alex (2)");
    }

    @Test
    void concurrentFirstSubmissionsByOneAuthorEnrollOnce() throws Exception {
        CountDownLatch release = hold(players::lockIdentities);
        Future<IngestApi.Outcome> first = pool.submit(() -> put(scores(100, ALICE, "Alex", T0, mapTap(0, DAY, 821))));
        Future<IngestApi.Outcome> second = pool.submit(() -> put(scores(101, ALICE, "Other",
                T0.plusSeconds(60), tradle(0, 1700, true, 3))));
        awaitWaiters(2);
        release.countDown();

        assertThat(first.get(10, TimeUnit.SECONDS).status()).isEqualTo("created");
        assertThat(second.get(10, TimeUnit.SECONDS).status()).isEqualTo("created");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_players", Integer.class)).isEqualTo(1);
        assertThat(row(ALICE).get("is_public")).isEqualTo(true);
        assertThat(row(ALICE).get("public_name")).isIn("Alex", "Other");
        assertThat(row(ALICE).get("public_slug")).isIn("alex", "other");
    }

    @Test
    void anOwnerHideThatRacesAnEnrollmentWins() throws Exception {
        put(scores(100, ALICE, null, T0, mapTap(0, DAY, 821))); // undecided
        CountDownLatch release = hold(players::lockIdentities);
        Future<IngestApi.Outcome> enrolling = pool.submit(() -> put(scores(101, ALICE, "Alex",
                T0.plusSeconds(60), tradle(0, 1700, true, 3))));
        awaitWaiters(1);
        Future<AdminApi.Player> hiding = pool.submit(() -> admin.updatePlayer(ALICE,
                new AdminApi.PlayerUpdate(false, null, null)));
        awaitWaiters(2);
        release.countDown();

        enrolling.get(10, TimeUnit.SECONDS);
        hiding.get(10, TimeUnit.SECONDS);
        assertThat(row(ALICE).get("is_public")).isEqualTo(false);
        assertThat(row(ALICE).get("public_name")).isNull();
    }

    @Test
    void anEnrollmentThatWaitsForAnErasureChangesNothing() throws Exception {
        put(scores(100, ALICE, null, T0, mapTap(0, DAY, 821))); // undecided, data stored
        PlayerEnrollment enrollment = new PlayerEnrollment(players, transactionManager);
        // The erasure runs in the held transaction: the row is locked and not yet committed.
        CountDownLatch release = hold(() -> players.erase(ALICE));
        Future<Boolean> enrolled = pool.submit(() -> enrollment.enroll(100, ALICE, "Alex"));
        awaitWaiters(1); // the enrollment's UPDATE waits for the erasure's row lock
        release.countDown();

        assertThat(enrolled.get(10, TimeUnit.SECONDS)).isFalse();
        Map<String, Object> row = row(ALICE);
        assertThat(row.get("erased_at")).isNotNull();
        assertThat(row.get("is_public")).isEqualTo(false);
        assertThat(row.get("public_name")).isNull();
    }
}
