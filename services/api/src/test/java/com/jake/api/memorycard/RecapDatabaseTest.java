package com.jake.api.memorycard;

import static com.jake.api.memorycard.IngestFixtures.LEGACY_CHANNEL;
import static com.jake.api.memorycard.IngestFixtures.SCORES_CHANNEL;
import static com.jake.api.memorycard.IngestFixtures.mapTap;
import static com.jake.api.memorycard.IngestFixtures.message;
import static com.jake.api.memorycard.IngestFixtures.tradle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Recap posting state (V5) against PostgreSQL: the date and channel guards, the lease, takeovers
 * that keep the first claim and any send start, the rules for completing, concurrent claims, and
 * the recap data (population ALL).
 */
class RecapDatabaseTest extends MemorycardDatabaseTest {

    /** 08:00 in New York (EST) on 2026-03-03: the recap covers 2026-03-02. */
    static final Instant MORNING = Instant.parse("2026-03-03T13:00:00Z");
    static final LocalDate RECAP_DAY = LocalDate.of(2026, 3, 2);
    static final Instant GO_LIVE = Instant.parse("2026-03-01T17:00:00Z");

    @Autowired RecapService recaps;
    @Autowired MockMvc mvc;

    @BeforeEach
    void goLive() {
        admin.reactionsSince(SCORES_CHANNEL, GO_LIVE);
    }

    RecapApi.Claim claim(Instant now) {
        return recaps.claim(RECAP_DAY, SCORES_CHANNEL, now);
    }

    static UUID token(RecapApi.Claim claim) {
        return UUID.fromString(claim.claimToken());
    }

    static String conflict(Runnable call) {
        try {
            call.run();
        } catch (InternalApiException e) {
            return e.code();
        }
        throw new AssertionError("expected a refusal");
    }

    // --- Guards ----------------------------------------------------------------------------------

    @Test
    void onlyYesterdayInNewYorkCanBeClaimed() {
        assertThat(conflict(() -> recaps.claim(RECAP_DAY.plusDays(1), SCORES_CHANNEL, MORNING)))
                .isEqualTo("recap_date_not_allowed");
        assertThat(conflict(() -> recaps.claim(RECAP_DAY.minusDays(1), SCORES_CHANNEL, MORNING)))
                .isEqualTo("recap_date_not_allowed");
        // 23:59 in New York on 2026-03-02 (04:59Z on 03-03): yesterday is still 2026-03-01.
        assertThat(conflict(() -> recaps.claim(RECAP_DAY, SCORES_CHANNEL, Instant.parse("2026-03-03T04:59:00Z"))))
                .isEqualTo("recap_date_not_allowed");
        assertThat(recaps.claim(RECAP_DAY, SCORES_CHANNEL, Instant.parse("2026-03-03T05:00:00Z")).state())
                .isEqualTo("claimed");
    }

    @Test
    void theDateRuleFollowsDaylightSavingTime() {
        // DST starts on 2026-03-08: 04:30Z on 03-09 is 00:30 EDT, so yesterday is 03-08.
        admin.reactionsSince(SCORES_CHANNEL, GO_LIVE);
        assertThat(recaps.claim(LocalDate.of(2026, 3, 8), SCORES_CHANNEL, Instant.parse("2026-03-09T04:30:00Z")).state())
                .isEqualTo("claimed");
        // 04:30Z on 03-08 was still 23:30 EST on 03-07.
        assertThat(conflict(() -> recaps.claim(LocalDate.of(2026, 3, 7), SCORES_CHANNEL,
                Instant.parse("2026-03-08T04:30:00Z")))).isEqualTo("recap_date_not_allowed");
    }

    @Test
    void noRecapsBeforeGoLiveOrOutsideTheLiveScoresChannel() {
        assertThat(conflict(() -> recaps.claim(RECAP_DAY, LEGACY_CHANNEL, MORNING))).isEqualTo("recap_channel_not_scores");
        // Go-live on 2026-03-03 at 01:00 New York time: 2026-03-02 is backlog.
        admin.reactionsSince(SCORES_CHANNEL, Instant.parse("2026-03-03T06:00:00Z"));
        assertThat(conflict(() -> claim(MORNING))).isEqualTo("recap_date_not_allowed");
        admin.reactionsSince(SCORES_CHANNEL, null);
        assertThat(conflict(() -> claim(MORNING))).isEqualTo("recaps_not_enabled");
        admin.reactionsSince(SCORES_CHANNEL, GO_LIVE);
        admin.freeze(SCORES_CHANNEL);
        assertThat(conflict(() -> claim(MORNING))).isEqualTo("recap_channel_frozen");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_recaps", Integer.class)).isZero();
    }

    // --- Claims and leases -------------------------------------------------------------------------

    @Test
    void aPostedRecapIsDoneForEveryLaterClaim() {
        RecapApi.Claim first = claim(MORNING);
        assertThat(first).extracting(RecapApi.Claim::state, RecapApi.Claim::takeover, RecapApi.Claim::sendAttempted)
                .containsExactly("claimed", false, false);
        assertThat(first.firstClaimedAt()).isEqualTo(MORNING);
        assertThat(claim(MORNING.plusSeconds(60))).extracting(RecapApi.Claim::state, RecapApi.Claim::leasedUntil)
                .containsExactly("busy", MORNING.plus(RecapService.LEASE));

        recaps.beginSending(RECAP_DAY, SCORES_CHANNEL, token(first), MORNING.plusSeconds(5));
        RecapApi.Recap posted = recaps.complete(RECAP_DAY, SCORES_CHANNEL, token(first), "posted", 777L,
                MORNING.plusSeconds(6));
        assertThat(posted.status()).isEqualTo("posted");
        // Confirming again is idempotent.
        assertThat(recaps.complete(RECAP_DAY, SCORES_CHANNEL, token(first), "posted", 777L, MORNING.plusSeconds(7))
                .completedAt()).isEqualTo(MORNING.plusSeconds(6));

        RecapApi.Claim later = claim(MORNING.plus(Duration.ofHours(1)));
        assertThat(later).extracting(RecapApi.Claim::state, RecapApi.Claim::status, RecapApi.Claim::messageId)
                .containsExactly("done", "posted", "777");
    }

    @Test
    void aTakeoverKeepsTheFirstClaimAndSaysWhetherASendMayHaveHappened() {
        RecapApi.Claim first = claim(MORNING);
        recaps.beginSending(RECAP_DAY, SCORES_CHANNEL, token(first), MORNING.plusSeconds(5));
        // The holder crashed. The sending lease runs 10 minutes from the send start.
        assertThat(claim(MORNING.plusSeconds(5).plus(RecapService.LEASE).minusSeconds(1)).state()).isEqualTo("busy");
        RecapApi.Claim second = claim(MORNING.plus(Duration.ofMinutes(16)));
        assertThat(second).extracting(RecapApi.Claim::state, RecapApi.Claim::takeover, RecapApi.Claim::sendAttempted,
                RecapApi.Claim::firstClaimedAt).containsExactly("claimed", true, true, MORNING);
        RecapApi.Claim third = claim(MORNING.plus(Duration.ofMinutes(40)));
        assertThat(third.firstClaimedAt()).isEqualTo(MORNING);
        assertThat(third.sendAttempted()).isTrue();

        // The superseded holder can no longer send, skip or miss…
        Instant later = MORNING.plus(Duration.ofMinutes(41));
        assertThat(conflict(() -> recaps.beginSending(RECAP_DAY, SCORES_CHANNEL, token(second), later)))
                .isEqualTo("claim_superseded");
        assertThat(conflict(() -> recaps.complete(RECAP_DAY, SCORES_CHANNEL, token(second), "missed", null, later)))
                .isEqualTo("claim_superseded");
        // …and a send may have happened, so the recap can never be skipped as empty.
        assertThat(conflict(() -> recaps.complete(RECAP_DAY, SCORES_CHANNEL, token(third), "skipped_empty", null, later)))
                .isEqualTo("recap_send_attempted");
        assertThat(jdbc.queryForObject("SELECT claim_count FROM game_recaps", Integer.class)).isEqualTo(3);
    }

    @Test
    void aPostReportedByASupersededHolderIsRecordedAndADifferentSecondPostIsRefused() {
        RecapApi.Claim first = claim(MORNING);
        recaps.beginSending(RECAP_DAY, SCORES_CHANNEL, token(first), MORNING.plusSeconds(1));
        RecapApi.Claim second = claim(MORNING.plus(Duration.ofMinutes(12)));
        // The first holder's post did land: it reports it, and that is the truth.
        assertThat(recaps.complete(RECAP_DAY, SCORES_CHANNEL, token(first), "posted", 555L,
                MORNING.plus(Duration.ofMinutes(13))).messageId()).isEqualTo("555");
        // The new holder can no longer send, and a second message is never recorded.
        Instant later = MORNING.plus(Duration.ofMinutes(14));
        assertThat(conflict(() -> recaps.beginSending(RECAP_DAY, SCORES_CHANNEL, token(second), later)))
                .isEqualTo("recap_finished");
        assertThat(conflict(() -> recaps.complete(RECAP_DAY, SCORES_CHANNEL, token(second), "posted", 556L, later)))
                .isEqualTo("recap_already_posted");
        assertThat(recaps.complete(RECAP_DAY, SCORES_CHANNEL, token(second), "posted", 555L, later).messageId())
                .isEqualTo("555");
    }

    @Test
    void anExpiredLeaseCannotStartSending() {
        RecapApi.Claim first = claim(MORNING);
        assertThat(conflict(() -> recaps.beginSending(RECAP_DAY, SCORES_CHANNEL, token(first),
                MORNING.plus(RecapService.LEASE)))).isEqualTo("claim_expired");
        // Nobody took over, so the same holder can still record it as missed after checking.
        assertThat(recaps.complete(RECAP_DAY, SCORES_CHANNEL, token(first), "missed", null,
                MORNING.plus(Duration.ofHours(4))).status()).isEqualTo("missed");
    }

    @Test
    void anEmptyDayIsSkippedOnceAndCompletionsAreChecked() {
        RecapApi.Claim first = claim(MORNING);
        UUID token = token(first);
        assertThat(conflict(() -> recaps.complete(RECAP_DAY, SCORES_CHANNEL, token, "posted", null, MORNING)))
                .isEqualTo("message_id_required");
        assertThat(conflict(() -> recaps.complete(RECAP_DAY, SCORES_CHANNEL, token, "done", null, MORNING)))
                .isEqualTo("invalid_status");
        assertThat(conflict(() -> recaps.complete(RECAP_DAY, SCORES_CHANNEL, null, "missed", null, MORNING)))
                .isEqualTo("claim_token_required");
        assertThat(recaps.complete(RECAP_DAY, SCORES_CHANNEL, token, "skipped_empty", null, MORNING).status())
                .isEqualTo("skipped_empty");
        assertThat(recaps.complete(RECAP_DAY, SCORES_CHANNEL, token, "skipped_empty", null, MORNING).status())
                .isEqualTo("skipped_empty");
        assertThat(conflict(() -> recaps.complete(RECAP_DAY, SCORES_CHANNEL, token, "missed", null, MORNING)))
                .isEqualTo("recap_finished");
        assertThat(conflict(() -> recaps.complete(RECAP_DAY, SCORES_CHANNEL, token, "posted", 9L, MORNING)))
                .isEqualTo("recap_finished");
    }

    @Test
    void twoConcurrentClaimsGiveOneHolder() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        Callable<String> attempt = () -> {
            start.await();
            return claim(MORNING).state();
        };
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> a = pool.submit(attempt);
            Future<String> b = pool.submit(attempt);
            start.countDown();
            assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder("claimed", "busy");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void unresolvedRecapsAppearInTheStatus() {
        RecapApi.Claim first = claim(MORNING);
        recaps.beginSending(RECAP_DAY, SCORES_CHANNEL, token(first), MORNING.plusSeconds(1));
        assertThat(admin.status().unresolvedRecaps()).extracting(RecapApi.Recap::recapDate, RecapApi.Recap::status)
                .containsExactly(tuple(RECAP_DAY, "sending"));
    }

    // --- Data and HTTP -----------------------------------------------------------------------------

    @Test
    void recapDataIncludesEveryPlayerAndOnlyGamesWithResults() {
        long number = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.of(2022, 3, 7), RECAP_DAY) + 1;
        Instant posted = Instant.parse("2026-03-02T15:00:00Z");
        put(message(301, IngestFixtures.ALICE, posted, mapTap(0, RECAP_DAY, 800), tradle(1, number, false, 6)));
        put(message(302, IngestFixtures.BOB, posted, mapTap(0, RECAP_DAY, 800), tradle(1, number, true, 4)));
        admin.updatePlayer(IngestFixtures.ALICE, new AdminApi.PlayerUpdate(true, "Alice", "alice"));

        RecapApi.RecapData data = recaps.data(RECAP_DAY);
        assertThat(data.reportingZone()).isEqualTo("America/New_York");
        assertThat(data.games()).extracting(RecapApi.RecapGame::game, RecapApi.RecapGame::name,
                RecapApi.RecapGame::participants).containsExactly(tuple("maptap", "MapTap", 2), tuple("tradle", "Tradle", 2));
        // A tie is listed by internal player ID; Bob is hidden but recaps include everyone (D7).
        assertThat(data.games().get(0).entries()).extracting(RecapApi.RecapEntry::rank, RecapApi.RecapEntry::discordUserId,
                RecapApi.RecapEntry::winner).containsExactly(tuple(1, "1001", true), tuple(1, "1002", true));
        assertThat(data.games().get(1).entries()).extracting(RecapApi.RecapEntry::discordUserId,
                RecapApi.RecapEntry::solved).containsExactly(tuple("1002", true), tuple("1001", false));
        assertThat(recaps.data(RECAP_DAY.minusDays(1)).games()).isEmpty();
    }

    @Test
    void theHttpFlowUsesTheServerClockAndStrictJson() throws Exception {
        clock.set(MORNING);
        String path = "/internal/memorycard/recaps/" + RECAP_DAY;
        String body = "{\"channelId\":\"" + SCORES_CHANNEL + "\"}";
        String response = mvc.perform(post(path + "/claim").header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("claimed"))
                .andExpect(jsonPath("$.firstClaimedAt").value("2026-03-03T13:00:00Z"))
                .andReturn().getResponse().getContentAsString();
        String token = new com.fasterxml.jackson.databind.ObjectMapper().readTree(response).get("claimToken").asText();

        mvc.perform(post(path + "/claim").header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"channelId\":\"12\",\"text\":\"x\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("malformed_request"));
        mvc.perform(post(path + "/sending").header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"channelId\":\"12\",\"claimToken\":\"" + token.toUpperCase() + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_claim_token"));
        mvc.perform(post(path + "/sending").header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"channelId\":\"12\",\"claimToken\":\"" + token + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("sending"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path).header("Authorization", "Bearer " + TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"channelId\":\"12\",\"claimToken\":\"" + token
                                + "\",\"status\":\"posted\",\"messageId\":\"912345678901234567\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.messageId").value("912345678901234567"));
        mvc.perform(get(path + "/state").param("channelId", "12").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("posted"));
        mvc.perform(get("/internal/memorycard/recaps/2026-02-30").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_date"));
        mvc.perform(post(path + "/claim").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        assertThatThrownBy(() -> recaps.state(RECAP_DAY.minusDays(1), SCORES_CHANNEL))
                .isInstanceOf(InternalApiException.class);
    }
}
