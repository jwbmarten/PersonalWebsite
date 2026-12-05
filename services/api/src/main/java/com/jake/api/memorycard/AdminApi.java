package com.jake.api.memorycard;

import java.time.Instant;
import java.util.List;

import com.jake.api.model.games.ParseIssue;

/**
 * The JSON contract of the internal owner and recovery endpoints. Discord IDs are decimal
 * strings. These are internal responses: they may carry Discord IDs, but never message content,
 * and they are never served publicly. Never log these records.
 */
public final class AdminApi {

    private AdminApi() {
    }

    // --- Catalog ---------------------------------------------------------------------------

    /** {@code reportingZone}: the games reporting zone; Memorycard's recap zone must match it. */
    public record Games(List<GameEntry> games, ReasonCodeLists reasonCodes, String reportingZone) {
    }

    public record GameEntry(String slug, String displayName, String puzzleKind, String primaryMetric, boolean active) {
    }

    /** What the server accepts: Memorycard refuses to go live if its parsers can emit anything else. */
    public record ReasonCodeLists(List<String> errors, List<String> warnings, List<String> rejections) {
    }

    // --- Channels --------------------------------------------------------------------------

    /** Registration: insert-only. Window bounds are inclusive start, exclusive end; null is open. */
    public record ChannelRegistration(String role, Instant windowStart, Instant windowEnd, Instant reactionsSince) {
    }

    public record Channel(String channelId, String role, Instant windowStart, Instant windowEnd, Instant reactionsSince,
                          String checkpointMessageId, Instant frozenAt, Boolean created) {
    }

    public record Channels(List<Channel> channels) {
    }

    public record Checkpoint(String messageId, Boolean force) {
    }

    /** Null clears it: no live reactions in the channel. */
    public record ReactionsSince(Instant reactionsSince) {
    }

    // --- Players ---------------------------------------------------------------------------

    public record PlayerUpdate(Boolean isPublic, String publicName, String publicSlug) {
    }

    public record Player(String discordUserId, boolean isPublic, String publicName, String publicSlug,
                         Instant consentUpdatedAt, Instant erasedAt) {
    }

    /** {@code confirm} must repeat the Discord user ID, so a mistyped path erases nothing. */
    public record PlayerErasure(String confirm) {
    }

    /** What an erasure removed; {@code alreadyErased} means this call removed nothing new. */
    public record Erasure(String discordUserId, boolean alreadyErased, int messages, int results, int failures,
                          Instant erasedAt) {
    }

    public record Players(List<Player> players) {
    }

    // --- Messages and results --------------------------------------------------------------

    public record Exclusion(String reason) {
    }

    public record Result(String resultId, String game, String puzzleKey, int position, Integer score, Integer maxScore,
                         Boolean solved, Integer attempts, Integer maxAttempts, String parserVersion,
                         Instant retainedAt, Instant removedAt, Instant excludedAt, String excludedReason) {
    }

    /** Owner diagnostics for one stored message: codes and results, never content. */
    public record Message(String messageId, String channelId, Instant postedAt, Instant editedAt, Instant revisionAt,
                          String parserSetVersion, boolean deleted, List<ParseIssue> issues, List<Result> results,
                          List<String> activeGames, List<String> confirmedGames, List<String> retainedGames) {
    }

    // --- Failures and status ---------------------------------------------------------------

    public record FailureReport(String messageId, String channelId, String errorCode) {
    }

    public record Failure(String messageId, String channelId, String errorCode, int attempts, Instant firstFailedAt,
                          Instant lastFailedAt, Instant resolvedAt, boolean needsAttention) {
    }

    public record Failures(List<Failure> failures) {
    }

    public record ChannelStatus(String channelId, String role, String checkpointMessageId,
                                String newestResultMessageId, long messages, long needsReview,
                                Instant reactionsSince, Instant frozenAt) {
    }

    /**
     * {@code unresolvedRecaps}: recaps still claimed or sending. One whose lease has expired means
     * a holder stopped without finishing; Memorycard resolves it only when it can establish whether
     * the recap was posted.
     */
    public record Status(List<ChannelStatus> channels, long countedResults, long activeResults, long tombstones,
                         long openFailures, long failuresNeedingAttention, List<RecapApi.Recap> unresolvedRecaps) {
    }
}
