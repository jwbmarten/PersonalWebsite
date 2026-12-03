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

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.jake.api.model.games.ParseIssue;

/**
 * Reconciliation against a real PostgreSQL: R1–R8 with amendments A1–A2, every status,
 * precision, deletions and the owner operations. Synthetic data only.
 */
@ExtendWith(OutputCaptureExtension.class)
class IngestServiceTest extends MemorycardDatabaseTest {

    private static IngestService.MessageInput allThree(long messageId, Instant postedAt, Instant editedAt,
                                                       IngestApi.Result tradleResult, IngestApi.Issue... issues) {
        List<IngestApi.Result> results = tradleResult == null
                ? List.of(mapTap(0, DAY, 821), geoHistory(1, DAY, 742))
                : List.of(mapTap(0, DAY, 821), geoHistory(1, DAY, 742), tradleResult);
        return message(messageId, ALICE, postedAt, editedAt, results, List.of(issues));
    }

    // --- Statuses, idempotency and the reaction sets (R3, R6, R8) ----------------------------

    @Test
    void aNewMessageIsCreatedAndEveryGameIsConfirmedInCatalogOrder() {
        IngestApi.Outcome outcome = put(allThree(100, T0, null, tradle(2, 1727, false, 6)));
        assertThat(outcome.status()).isEqualTo("created");
        assertThat(outcome.activeGames()).containsExactly("maptap", "geohistory", "tradle");
        assertThat(outcome.confirmedGames()).containsExactly("maptap", "geohistory", "tradle"); // X/6 included
        assertThat(outcome.retainedGames()).isEmpty();
        assertThat(outcome.rejected()).isEmpty();
        assertThat(outcome.revisionAt()).isEqualTo(T0);
        assertThat(outcome.react()).isFalse(); // no reactions_since yet
        assertThat(counted()).containsExactly(
                "1001 geohistory 2026-03-03 742", "1001 maptap 2026-03-03 821", "1001 tradle 1727 6");
    }

    @Test
    void aReplayIsUnchangedAndWritesNothing() {
        put(allThree(100, T0, null, tradle(2, 1727, true, 3)));
        Object updatedAt = resultRow(100, "maptap", "2026-03-03").get("updated_at");

        IngestApi.Outcome replay = put(allThree(100, T0, null, tradle(2, 1727, true, 3)));
        assertThat(replay.status()).isEqualTo("unchanged");
        assertThat(replay.confirmedGames()).containsExactly("maptap", "geohistory", "tradle");
        assertThat(resultRow(100, "maptap", "2026-03-03").get("updated_at")).isEqualTo(updatedAt);

        // Reprocessing the same revision with newer parsers: still unchanged, version stored.
        assertThat(ingest.ingest("0.3.0", false, List.of(allThree(100, T0, null, tradle(2, 1727, true, 3))))
                .get(0).status()).isEqualTo("unchanged");
        assertThat(jdbc.queryForObject("SELECT parser_set_version FROM game_messages WHERE discord_message_id = 100",
                String.class)).isEqualTo("0.3.0");
    }

    /** The design's worked example (§7): a corrupt edit, then its fix. */
    @Test
    void aCorruptEditRetainsTheEarlierResultAndAFixConfirmsItAgain() {
        put(allThree(100, T0, null, tradle(2, 1727, true, 3)));

        IngestApi.Outcome corrupt = put(allThree(100, T0, T0.plusSeconds(60), null, error("tradle", 2, "grid_row_count")));
        assertThat(corrupt.status()).isEqualTo("updated");
        assertThat(corrupt.activeGames()).containsExactly("maptap", "geohistory", "tradle");
        assertThat(corrupt.confirmedGames()).containsExactly("maptap", "geohistory");
        assertThat(corrupt.retainedGames()).containsExactly("tradle");
        Object retainedAt = resultRow(100, "tradle", "1727").get("retained_at");
        assertThat(retainedAt).isNotNull();
        assertThat(counted()).contains("1001 tradle 1727 3"); // R4: a failure never erases

        // Reprocessing the corrupt revision keeps the first retention time.
        assertThat(put(allThree(100, T0, T0.plusSeconds(60), null, error("tradle", 2, "grid_row_count"))).status())
                .isEqualTo("unchanged");
        assertThat(resultRow(100, "tradle", "1727").get("retained_at")).isEqualTo(retainedAt);

        IngestApi.Outcome fixed = put(allThree(100, T0, T0.plusSeconds(120), tradle(2, 1727, true, 4)));
        assertThat(fixed.status()).isEqualTo("updated");
        assertThat(fixed.confirmedGames()).containsExactly("maptap", "geohistory", "tradle");
        assertThat(fixed.retainedGames()).isEmpty();
        assertThat(resultRow(100, "tradle", "1727").get("retained_at")).isNull();
        assertThat(counted()).contains("1001 tradle 1727 4");
    }

    @Test
    void editingAGameOutRemovesItAndEditingEverythingOutIsRemoved() {
        put(allThree(100, T0, null, tradle(2, 1727, true, 3)));
        IngestApi.Outcome edited = put(message(100, ALICE, T0, T0.plusSeconds(60),
                List.of(mapTap(0, DAY, 821), geoHistory(1, DAY, 742)), List.of()));
        assertThat(edited.status()).isEqualTo("updated");
        assertThat(edited.activeGames()).containsExactly("maptap", "geohistory");
        assertThat(resultRow(100, "tradle", "1727").get("removed_at")).isNotNull();

        IngestApi.Outcome emptied = put(message(100, ALICE, T0, T0.plusSeconds(120), List.of(), List.of()));
        assertThat(emptied.status()).isEqualTo("removed");
        assertThat(emptied.activeGames()).isEmpty();
        assertThat(counted()).isEmpty();

        // Adding a game back in a later edit restores it (the upsert clears removed_at).
        assertThat(put(message(100, ALICE, T0, T0.plusSeconds(180), List.of(tradle(0, 1727, true, 3)), List.of()))
                .confirmedGames()).containsExactly("tradle");
    }

    @Test
    void anOlderRevisionIsStaleAndReportsTheStoredState() {
        put(allThree(100, T0, T0.plusSeconds(120), tradle(2, 1727, true, 3)));
        IngestApi.Outcome stale = put(allThree(100, T0, T0.plusSeconds(60), null, error("tradle", 2, "grid_row_count")));
        assertThat(stale.status()).isEqualTo("stale");
        assertThat(stale.confirmedGames()).containsExactly("maptap", "geohistory", "tradle");
        assertThat(stale.revisionAt()).isEqualTo(T0.plusSeconds(120));
        assertThat(put(allThree(100, T0, null, null)).status()).isEqualTo("stale"); // the unedited original
        assertThat(counted()).contains("1001 tradle 1727 3");
    }

    /** D27: revisions are compared at PostgreSQL's microsecond precision. */
    @Test
    void revisionsAreComparedAtMicrosecondPrecision() {
        Instant posted = Instant.parse("2026-03-03T14:00:00.123456789Z");
        assertThat(put(message(100, ALICE, posted, mapTap(0, DAY, 821))).status()).isEqualTo("created");
        // The same microsecond with different nanoseconds is the same revision, not a newer one.
        assertThat(put(message(100, ALICE, Instant.parse("2026-03-03T14:00:00.123456001Z"), mapTap(0, DAY, 821)))
                .status()).isEqualTo("unchanged");
        Instant edited = Instant.parse("2026-03-03T14:05:00.000002999Z");
        assertThat(put(message(100, ALICE, posted, edited, List.of(mapTap(0, DAY, 900)), List.of())).status())
                .isEqualTo("updated");
        assertThat(put(message(100, ALICE, posted, Instant.parse("2026-03-03T14:05:00.000002Z"),
                List.of(mapTap(0, DAY, 900)), List.of())).status()).isEqualTo("unchanged");
        assertThat(put(message(100, ALICE, posted, Instant.parse("2026-03-03T14:05:00.000001999Z"),
                List.of(mapTap(0, DAY, 500)), List.of())).status()).isEqualTo("stale");
        assertThat(counted()).containsExactly("1001 maptap 2026-03-03 900");
    }

    @Test
    void unknownMessagesWithNothingToStoreAreIgnoredButErrorOnlyMessagesAreKeptForReview() {
        IngestApi.Outcome ignored = put(message(100, ALICE, T0));
        assertThat(ignored.status()).isEqualTo("ignored");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_messages", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_players", Integer.class)).isZero();

        IngestApi.Outcome malformed = put(message(101, ALICE, T0, null, List.of(), List.of(error("maptap", 0, "round_count"))));
        assertThat(malformed.status()).isEqualTo("created");
        assertThat(malformed.activeGames()).isEmpty();
        assertThat(admin.status().channels().stream().filter(c -> c.role().equals("scores")).findFirst().orElseThrow()
                .needsReview()).isEqualTo(1);
        assertThat(put(message(101, ALICE, T0, T0.plusSeconds(60), List.of(mapTap(0, DAY, 821)), List.of()))
                .confirmedGames()).containsExactly("maptap");
    }

    // --- Several puzzles of one game in a message (A2) ---------------------------------------

    @Test
    void severalPuzzlesOfOneGameCoexistAndAreReconciledIndividually() {
        IngestApi.Outcome both = put(message(100, ALICE, T0, mapTap(0, DAY.minusDays(1), 700), mapTap(1, DAY, 821)));
        assertThat(both.confirmedGames()).containsExactly("maptap");
        assertThat(counted()).containsExactly("1001 maptap 2026-03-02 700", "1001 maptap 2026-03-03 821");

        // An edit that removes one leaves the other.
        put(message(100, ALICE, T0, T0.plusSeconds(60), List.of(mapTap(0, DAY, 821)), List.of()));
        assertThat(counted()).containsExactly("1001 maptap 2026-03-03 821");

        // An edit that changes one result's date replaces only that result.
        put(message(100, ALICE, T0, T0.plusSeconds(120), List.of(mapTap(0, DAY.minusDays(2), 650), mapTap(1, DAY, 821)),
                List.of()));
        assertThat(counted()).containsExactly("1001 maptap 2026-03-01 650", "1001 maptap 2026-03-03 821");

        // A broken MapTap block keeps every unmatched MapTap result of the message, flagged.
        IngestApi.Outcome broken = put(message(100, ALICE, T0, T0.plusSeconds(180), List.of(mapTap(0, DAY, 821)),
                List.of(error("maptap", 1, "round_count"))));
        assertThat(broken.confirmedGames()).isEmpty();
        assertThat(broken.retainedGames()).containsExactly("maptap");
        assertThat(resultRow(100, "maptap", "2026-03-01").get("retained_at")).isNotNull();
        assertThat(resultRow(100, "maptap", "2026-03-03").get("retained_at")).isNull();
        assertThat(counted()).containsExactly("1001 maptap 2026-03-01 650", "1001 maptap 2026-03-03 821");
    }

    // --- Rejections (R4) ---------------------------------------------------------------------

    @Test
    void aRejectedResultIsAnErrorIssueThatKeepsTheEarlierResult() {
        put(message(100, ALICE, T0, tradle(0, 1727, true, 3), mapTap(1, DAY, 821)));
        IngestApi.Outcome outcome = put(message(100, ALICE, T0, T0.plusSeconds(60),
                List.of(tradle(0, 0, true, 2), mapTap(1, DAY.plusDays(5), 821)), List.of()));
        assertThat(outcome.rejected()).containsExactly(
                new IngestApi.Rejection("tradle", 0, "puzzle_number_out_of_range"),
                new IngestApi.Rejection("maptap", 1, "puzzle_date_in_future"));
        assertThat(outcome.confirmedGames()).isEmpty();
        assertThat(outcome.retainedGames()).containsExactly("maptap", "tradle");
        assertThat(counted()).containsExactly("1001 maptap 2026-03-03 821", "1001 tradle 1727 3");
        assertThat(admin.message(100).issues()).containsExactly(
                new ParseIssue("tradle", 0, ParseIssue.Severity.ERROR, "puzzle_number_out_of_range"),
                new ParseIssue("maptap", 1, ParseIssue.Severity.ERROR, "puzzle_date_in_future"));
    }

    @Test
    void warningsAreStoredAtTheirResultsPositionAndDoNotBlockConfirmation() {
        IngestApi.Outcome outcome = put(message(100, ALICE, T0, mapTap(3, DAY, 820, "weighted_sum_mismatch")));
        assertThat(outcome.confirmedGames()).containsExactly("maptap");
        assertThat(admin.message(100).issues()).containsExactly(
                new ParseIssue("maptap", 3, ParseIssue.Severity.WARNING, "weighted_sum_mismatch"));
    }

    @Test
    void contractViolationsRefuseTheWholeMessage() {
        assertThat(put(message(100, ALICE, T0, null, List.of(), List.of(error("maptap", 0, "made_up_code")))).error())
                .isEqualTo("unknown_reason_code");
        assertThat(put(message(100, ALICE, T0, mapTap(0, DAY, 821, "made_up_warning"))).error())
                .isEqualTo("unknown_reason_code");
        assertThat(put(message(100, ALICE, T0, T0.minusSeconds(1), List.of(mapTap(0, DAY, 821)), List.of())).error())
                .isEqualTo("invalid_message");
        assertThat(put(message(100, ALICE, T0, null, List.of(),
                List.of(new IngestApi.Issue("maptap", 0L, "warning", "round_count")))).error()).isEqualTo("invalid_message");
        IngestApi.Outcome refused = put(message(100, ALICE, T0, mapTap(1000, DAY, 821)));
        assertThat(refused.status()).isEqualTo("error");
        assertThat(refused.retryable()).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_messages", Integer.class)).isZero();
    }

    @Test
    void aMessageNeverChangesItsAuthorChannelOrPostingTime() {
        put(message(100, ALICE, T0, mapTap(0, DAY, 821)));
        assertThat(put(message(100, BOB, T0, mapTap(0, DAY, 821))).error()).isEqualTo("message_conflict");
        assertThat(put(message(100, ALICE, T0.plusSeconds(1), mapTap(0, DAY, 821))).error()).isEqualTo("message_conflict");
        assertThat(put(new IngestService.MessageInput(100, LEGACY_CHANNEL, ALICE, Instant.parse("2026-02-01T00:00:00Z"),
                null, List.of(mapTap(0, DAY, 821)), List.of())).error()).isEqualTo("message_conflict");
        assertThat(put(new IngestService.MessageInput(101, 99, ALICE, T0, null, List.of(mapTap(0, DAY, 821)), List.of()))
                .error()).isEqualTo("channel_not_registered");
    }

    // --- Latest wins and deletion (R1, R2, R5) -----------------------------------------------

    @Test
    void theLatestSubmissionWinsAndDeletingItRestoresThePreviousOne() {
        put(message(100, ALICE, T0, mapTap(0, DAY, 700)));
        put(message(200, ALICE, T0.plusSeconds(600), mapTap(0, DAY, 900)));
        put(message(150, BOB, T0.plusSeconds(300), mapTap(0, DAY, 800)));
        assertThat(counted()).containsExactly("1001 maptap 2026-03-03 900", "1002 maptap 2026-03-03 800");

        // An edit to the older message does not make it newer (R1).
        put(message(100, ALICE, T0, T0.plusSeconds(900), List.of(mapTap(0, DAY, 999)), List.of()));
        assertThat(counted()).contains("1001 maptap 2026-03-03 900");

        assertThat(ingest.recordDeletions(SCORES_CHANNEL, List.of(200L), T0.plusSeconds(1000), false))
                .containsExactly(new IngestApi.DeletionOutcome("200", "deleted"));
        assertThat(counted()).contains("1001 maptap 2026-03-03 999");

        // A deleted message stays deleted (R3 b): nothing is written, nothing confirmed.
        IngestApi.Outcome again = put(message(200, ALICE, T0.plusSeconds(600), T0.plusSeconds(2000),
                List.of(mapTap(0, DAY, 950)), List.of()));
        assertThat(again.status()).isEqualTo("deleted");
        assertThat(again.confirmedGames()).isEmpty();
        assertThat(again.react()).isFalse();
        assertThat(counted()).contains("1001 maptap 2026-03-03 999");
        assertThat(ingest.recordDeletions(SCORES_CHANNEL, List.of(200L), T0.plusSeconds(3000), false))
                .containsExactly(new IngestApi.DeletionOutcome("200", "already_deleted"));
    }

    @Test
    void aTombstoneMayPrecedeItsMessageInTheScoresChannel() {
        assertThat(ingest.recordDeletions(SCORES_CHANNEL, List.of(300L), T0, false))
                .containsExactly(new IngestApi.DeletionOutcome("300", "deleted"));
        assertThat(put(message(300, ALICE, T0, mapTap(0, DAY, 821))).status()).isEqualTo("deleted");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_messages", Integer.class)).isZero();
    }

    /** D22: in the legacy channel only known stored messages of that channel get a tombstone. */
    @Test
    void legacyDeletionsAreLimitedToStoredMessagesOfThatChannel() {
        Instant inWindow = Instant.parse("2026-02-01T12:00:00Z");
        put(new IngestService.MessageInput(50, LEGACY_CHANNEL, ALICE, inWindow, null,
                List.of(mapTap(0, java.time.LocalDate.of(2026, 2, 1), 600)), List.of()));
        put(message(100, ALICE, T0, mapTap(0, DAY, 821)));
        assertThat(ingest.recordDeletions(LEGACY_CHANNEL, List.of(51L, 50L, 100L), T0, false)).containsExactly(
                new IngestApi.DeletionOutcome("50", "deleted"),
                new IngestApi.DeletionOutcome("51", "not_stored"),
                new IngestApi.DeletionOutcome("100", "channel_mismatch"));
        assertThat(jdbc.queryForList("SELECT discord_message_id FROM game_message_deletions", Long.class))
                .containsExactly(50L);
    }

    @Test
    void aFrozenChannelRefusesWritesWithoutForceAndAWindowIsEnforced() {
        Instant inWindow = Instant.parse("2026-02-01T12:00:00Z");
        IngestService.MessageInput legacy = new IngestService.MessageInput(50, LEGACY_CHANNEL, ALICE, inWindow, null,
                List.of(mapTap(0, java.time.LocalDate.of(2026, 2, 1), 600)), List.of());
        put(legacy);
        admin.freeze(LEGACY_CHANNEL);
        assertThat(put(legacy).error()).isEqualTo("channel_frozen");
        assertThat(ingest.ingest("0.2.0", true, List.of(legacy)).get(0).status()).isEqualTo("unchanged");
        assertThatThrownBy(() -> ingest.recordDeletions(LEGACY_CHANNEL, List.of(50L), T0, false))
                .isInstanceOf(InternalApiException.class).hasMessageContaining("frozen");

        IngestService.MessageInput late = new IngestService.MessageInput(60, LEGACY_CHANNEL, ALICE,
                Instant.parse("2026-03-01T00:00:00Z"), null, List.of(mapTap(0, DAY, 600)), List.of());
        assertThat(ingest.ingest("0.2.0", true, List.of(late)).get(0).error()).isEqualTo("outside_channel_window");
    }

    @Test
    void reactionsAreOnlyRequestedFromReactionsSince() {
        admin.reactionsSince(SCORES_CHANNEL, T0.plusSeconds(60));
        assertThat(put(message(100, ALICE, T0, mapTap(0, DAY, 821))).react()).isFalse();
        assertThat(put(message(101, ALICE, T0.plusSeconds(60), mapTap(0, DAY, 821))).react()).isTrue();
    }

    // --- Owner operations --------------------------------------------------------------------

    @Test
    void anExcludedResultNeitherCountsNorConfirmsAndSurvivesRefreshes() {
        put(message(100, ALICE, T0, mapTap(0, DAY, 821)));
        long resultId = ((Number) resultRow(100, "maptap", "2026-03-03").get("id")).longValue();
        admin.exclude(resultId, "  unreadable history  ");
        assertThat(resultRow(100, "maptap", "2026-03-03").get("excluded_at")).isNotNull();
        assertThat(counted()).isEmpty();
        IngestApi.Outcome refreshed = put(message(100, ALICE, T0, T0.plusSeconds(60), List.of(mapTap(0, DAY, 830)), List.of()));
        assertThat(refreshed.confirmedGames()).isEmpty();
        assertThat(counted()).isEmpty();
        admin.include(resultId);
        assertThat(counted()).containsExactly("1001 maptap 2026-03-03 830");
        assertThatThrownBy(() -> admin.exclude(resultId, " ")).isInstanceOf(InternalApiException.class);
        assertThatThrownBy(() -> admin.exclude(999, "x")).isInstanceOf(InternalApiException.class);
    }

    @Test
    void theCheckpointOnlyMovesForwardUnlessForced() {
        admin.checkpoint(SCORES_CHANNEL, 500, false);
        admin.checkpoint(SCORES_CHANNEL, 500, false);
        assertThatThrownBy(() -> admin.checkpoint(SCORES_CHANNEL, 400, false))
                .isInstanceOf(InternalApiException.class).hasMessageContaining("backwards");
        assertThat(admin.checkpoint(SCORES_CHANNEL, 400, true).checkpointMessageId()).isEqualTo("400");
        assertThatThrownBy(() -> admin.checkpoint(99, 400, false)).isInstanceOf(InternalApiException.class);
    }

    @Test
    void registrationIsInsertOnlyAndRefusesARoleChange() {
        admin.checkpoint(SCORES_CHANNEL, 500, false);
        AdminApi.Channel again = admin.registerChannel(SCORES_CHANNEL,
                new AdminApi.ChannelRegistration("scores", null, null, T0));
        assertThat(again.created()).isFalse();
        assertThat(again.checkpointMessageId()).isEqualTo("500");
        assertThat(again.reactionsSince()).isNull();
        assertThatThrownBy(() -> admin.registerChannel(SCORES_CHANNEL,
                new AdminApi.ChannelRegistration("legacy", null, null, null)))
                .isInstanceOf(InternalApiException.class).hasMessageContaining("another role");
    }

    @Test
    void failuresAreRecordedCountedAndResolvedByALaterSuccess() {
        for (int i = 0; i < 5; i++) {
            admin.recordFailure(100, SCORES_CHANNEL, "bot_exception");
        }
        admin.recordFailure(101, SCORES_CHANNEL, "fetch_failed");
        admin.recordFailure(102, SCORES_CHANNEL, "fetch_failed");
        AdminApi.Failures open = admin.failures(true);
        assertThat(open.failures()).extracting(AdminApi.Failure::messageId).containsExactly("100", "101", "102");
        assertThat(open.failures().get(0).attempts()).isEqualTo(5);
        assertThat(open.failures().get(0).needsAttention()).isTrue();
        assertThat(admin.status().failuresNeedingAttention()).isEqualTo(1);

        put(message(100, ALICE, T0, mapTap(0, DAY, 821)));       // stored: resolves
        put(message(101, ALICE, T0));                              // ignored: resolves too
        ingest.recordDeletions(SCORES_CHANNEL, List.of(102L), T0, false); // deleted: resolves
        assertThat(admin.failures(true).failures()).isEmpty();
        assertThat(admin.failures(false).failures()).allMatch(f -> f.resolvedAt() != null);
        assertThatThrownBy(() -> admin.recordFailure(103, SCORES_CHANNEL, "Not A Code"))
                .isInstanceOf(InternalApiException.class);
    }

    @Test
    void aStaleOrDeletedAnswerAlsoResolvesTheFailure() {
        put(message(100, ALICE, T0, T0.plusSeconds(120), List.of(mapTap(0, DAY, 900)), List.of()));
        admin.recordFailure(100, SCORES_CHANNEL, "discord_fetch_failed");
        assertThat(put(message(100, ALICE, T0, T0.plusSeconds(60), List.of(mapTap(0, DAY, 700)), List.of())).status())
                .isEqualTo("stale");

        ingest.recordDeletions(SCORES_CHANNEL, List.of(101L), T0, false);
        admin.recordFailure(101, SCORES_CHANNEL, "discord_fetch_failed");
        assertThat(put(message(101, ALICE, T0, mapTap(0, DAY, 821))).status()).isEqualTo("deleted");

        assertThat(admin.failures(true).failures()).isEmpty();
    }

    @Test
    void playerNamesAreNormalizedAndSlugsAreUnique() {
        AdminApi.Player player = admin.updatePlayer(ALICE, new AdminApi.PlayerUpdate(true, " Café Fan　", "cafe-fan"));
        assertThat(player.publicName()).isEqualTo("Café Fan");
        assertThat(player.isPublic()).isTrue();
        assertThat(player.consentUpdatedAt()).isNotNull();
        assertThatThrownBy(() -> admin.updatePlayer(BOB, new AdminApi.PlayerUpdate(true, "Other", "cafe-fan")))
                .isInstanceOf(InternalApiException.class).hasMessageContaining("slug");
        assertThatThrownBy(() -> admin.updatePlayer(BOB, new AdminApi.PlayerUpdate(true, null, null)))
                .isInstanceOf(InternalApiException.class);
        assertThatThrownBy(() -> admin.updatePlayer(BOB, new AdminApi.PlayerUpdate(false, "x".repeat(41), null)))
                .isInstanceOf(InternalApiException.class);
        assertThatThrownBy(() -> admin.updatePlayer(BOB, new AdminApi.PlayerUpdate(false, "a\nb", null)))
                .isInstanceOf(InternalApiException.class);
        // Withdrawing consent hides the player at once; the record stays.
        assertThat(admin.updatePlayer(ALICE, new AdminApi.PlayerUpdate(false, "Café Fan", "cafe-fan")).isPublic()).isFalse();
        // Ingestion never changes visibility.
        put(message(100, ALICE, T0, mapTap(0, DAY, 821)));
        assertThat(admin.players().players()).singleElement().satisfies(p -> assertThat(p.isPublic()).isFalse());
    }

    // --- Reconciliation listing and status ---------------------------------------------------

    @Test
    void theListingShowsStoredMessagesWithTheirSetsAndLeavesOutDeletedOnes() {
        admin.reactionsSince(SCORES_CHANNEL, T0);
        put(allThree(100, T0, null, tradle(2, 1727, true, 3)));
        put(allThree(100, T0, T0.plusSeconds(60), null, error("tradle", 2, "grid_row_count")));
        put(message(101, BOB, T0.plusSeconds(30), mapTap(0, DAY, 700)));
        put(message(102, BOB, T0.plusSeconds(40), mapTap(0, DAY, 710)));
        ingest.recordDeletions(SCORES_CHANNEL, List.of(102L), T0, false);

        List<IngestApi.StoredMessage> listed = admin.listMessages(SCORES_CHANNEL, null, null, 100).messages();
        assertThat(listed).extracting(IngestApi.StoredMessage::messageId).containsExactly("100", "101");
        IngestApi.StoredMessage first = listed.get(0);
        assertThat(first.revisionAt()).isEqualTo(T0.plusSeconds(60));
        assertThat(first.confirmedGames()).containsExactly("maptap", "geohistory");
        assertThat(first.retainedGames()).containsExactly("tradle");
        assertThat(first.needsReview()).isTrue();
        assertThat(first.react()).isTrue();
        assertThat(listed.get(1).needsReview()).isFalse();

        assertThat(admin.listMessages(SCORES_CHANNEL, 100L, null, 100).messages())
                .extracting(IngestApi.StoredMessage::messageId).containsExactly("101");
        assertThat(admin.listMessages(SCORES_CHANNEL, null, 101L, 100).messages())
                .extracting(IngestApi.StoredMessage::messageId).containsExactly("100");

        AdminApi.Status status = admin.status();
        AdminApi.ChannelStatus scores = status.channels().stream().filter(c -> c.role().equals("scores")).findFirst().orElseThrow();
        assertThat(scores.messages()).isEqualTo(2);
        assertThat(scores.newestResultMessageId()).isEqualTo("101");
        assertThat(scores.needsReview()).isEqualTo(1);
        assertThat(status.tombstones()).isEqualTo(1);
        assertThat(status.countedResults()).isEqualTo(4);
    }

    // --- Privacy -----------------------------------------------------------------------------

    @Test
    void logsCarryMessageIdsAndCodesButNeverUserIdsOrContent(CapturedOutput output) {
        long author = 987_654_321_012_345L;
        put(message(100, author, T0, mapTap(0, DAY, 821)));
        put(message(100, author, T0, T0.plusSeconds(60), List.of(), List.of(error("maptap", 0, "round_count"))));
        put(message(100, BOB, T0, mapTap(0, DAY, 821)));
        ingest.recordDeletions(SCORES_CHANNEL, List.of(100L), T0, false);
        assertThat(output.getAll()).contains("memorycard ingest message=100 status=created")
                .contains("error=message_conflict")
                .contains("memorycard deletion message=100 status=deleted")
                .doesNotContain(Long.toString(author))
                .doesNotContain("1002")
                .doesNotContain("🔥")
                .doesNotContain("rounds");
        Map<String, Object> stored = jdbc.queryForMap("SELECT parse_issues::text AS issues FROM game_messages");
        assertThat(stored.get("issues").toString()).doesNotContain("detail");
    }
}
