package com.jake.api.memorycard;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.jake.api.gamestats.Stats;

/**
 * The JSON contract of the internal recap and statistics endpoints. Internal only: recap entries
 * carry Discord user IDs (as strings) because the recap mentions players. Never log these records.
 */
public final class RecapApi {

    private RecapApi() {
    }

    // --- Recap data (population ALL) -----------------------------------------------------------

    /**
     * {@code medals} (D121): the medals earned on the recap date, from the same winners as
     * {@code games}; empty when nobody earned one, and null when the server could not compute them
     * (an unexpected error, logged): Memorycard then posts the recap without medals.
     */
    public record RecapData(LocalDate recapDate, String reportingZone, List<RecapGame> games,
                            List<RecapMedal> medals) {
    }

    /** One game's board for the recap date; only games with at least one result are listed. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RecapGame(String game, String name, String puzzleKey, int participants, boolean competitive,
                            Stats.GroupStats group, List<RecapEntry> entries) {
    }

    /** Ordered by rank, then deterministically; every failure ties for last. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RecapEntry(int rank, boolean winner, String discordUserId, Integer score, Integer maxScore,
                             Boolean solved, Integer attempts, Integer maxAttempts) {
    }

    /**
     * A medal earned on the recap date: {@code medal} is its key (also the Discord emoji's name),
     * {@code kind} {@code multikill} or {@code streak}, and {@code value} the games won that day or
     * the streak's length in days. Ordered by each player's first win in {@code games}, a
     * multikill before a spree.
     */
    public record RecapMedal(String discordUserId, String medal, String name, String kind, int value) {
    }

    // --- Claims and posting state ---------------------------------------------------------------

    public record ClaimRequest(String channelId) {
    }

    /**
     * {@code state}:
     * <ul>
     *   <li>{@code claimed}: the caller holds {@code claimToken} until {@code leasedUntil}. When
     *       {@code takeover} is true, an earlier holder never finished: the caller must search the
     *       channel for an earlier post since {@code firstClaimedAt} before doing anything else,
     *       and {@code sendAttempted} says whether that holder was allowed to send.</li>
     *   <li>{@code busy}: another holder's lease runs until {@code leasedUntil}.</li>
     *   <li>{@code done}: finished as {@code status}; nothing more to do.</li>
     * </ul>
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Claim(String state, String status, String claimToken, Instant firstClaimedAt, Instant leasedUntil,
                        Boolean sendAttempted, Boolean takeover, String messageId) {
    }

    public record SendingRequest(String channelId, String claimToken) {
    }

    /** {@code status}: {@code posted} (with {@code messageId}), {@code skipped_empty} or {@code missed}. */
    public record Completion(String channelId, String claimToken, String status, String messageId) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Recap(LocalDate recapDate, String channelId, String status, Instant firstClaimedAt,
                        Instant claimedAt, Instant leasedUntil, int claimCount, Instant sendStartedAt,
                        String messageId, Instant completedAt) {
    }

    // --- Import verification ----------------------------------------------------------------------

    /**
     * Counted results of one channel's messages, latest wins within the channel, all players.
     * {@code countedByPlayer} keys are Discord user IDs: Memorycard keeps them in its private
     * report and never prints them. {@code erasedPlayers} lists the Discord user IDs of every
     * erased player (V6), whose messages the server refuses, so {@code import verify} can leave
     * them out of the dry run's counts.
     */
    public record ChannelSummary(String channelId, String role, Instant windowStart, Instant windowEnd,
                                 long messages, long activeResults, long needsReview, long openFailures,
                                 Map<String, Long> countedByGame, List<KeyCount> countedByPuzzle,
                                 List<KeyCount> countedByPlayer, List<String> erasedPlayers) {
    }

    public record KeyCount(String game, String key, long count) {
    }
}
