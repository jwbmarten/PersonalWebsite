package com.jake.api.memorycard;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * The JSON contract of the internal API (memorycard-design.md §8). Discord IDs are decimal
 * strings, because they exceed JavaScript's safe integers. Instants are ISO-8601 UTC.
 *
 * <p>Requests are read with {@link StrictJson}, which rejects unknown properties (so a
 * {@code detail}, {@code text} or {@code content} field can never slip in) and type coercion.
 * Numbers that the server range-checks are {@code Long}, so an oversized value becomes a reason
 * code rather than a parse error.
 *
 * <p>These records hold Discord IDs and result content: never log them (their generated
 * {@code toString()} prints every field).
 */
public final class IngestApi {

    private IngestApi() {
    }

    // --- PUT /internal/memorycard/messages ---------------------------------------------------

    /** At most {@value IngestController#MAX_BATCH} messages, each reconciled in its own transaction. */
    public record Batch(String parserSetVersion, Boolean force, List<Message> messages) {
    }

    /**
     * One message's complete parse (R3): its results and its error issues. A message with
     * neither is sent only for edits and retries, so the server can remove what it no longer holds.
     *
     * <p>{@code authorName} (optional) is the author's Discord name (server nickname, else display
     * name, else username), sent only for scores-channel messages with results. It is used once,
     * to enroll an undecided author (D83), and is otherwise neither stored nor logged.
     */
    public record Message(
            String messageId,
            String channelId,
            String authorId,
            Instant postedAt,
            Instant editedAt,
            List<Result> results,
            List<Issue> issues,
            String authorName) {
    }

    /** A score game fills {@code score} and {@code maxScore}; an attempts game the other three. */
    public record Result(
            String game,
            Long position,
            Puzzle puzzle,
            Long score,
            Long maxScore,
            Boolean solved,
            Long attempts,
            Long maxAttempts,
            JsonNode details,
            String parserVersion,
            List<String> warnings) {
    }

    /** Exactly one of a date (date games) or a number (numbered games). */
    public record Puzzle(LocalDate date, Long number) {
    }

    /** A block that produced no result: severity is always {@code error}, the reason a code. */
    public record Issue(String game, Long position, String severity, String reason) {
    }

    public record BatchOutcome(List<Outcome> messages) {
    }

    /**
     * What was committed for one message. The game sets follow R8 and are listed in catalog
     * order; reactions follow {@code confirmedGames}, and only when {@code react} is true.
     * {@code error} and {@code retryable} are present only for status {@code error}.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Outcome(
            String messageId,
            String status,
            List<String> activeGames,
            List<String> confirmedGames,
            List<String> retainedGames,
            List<Rejection> rejected,
            Instant revisionAt,
            Boolean react,
            String error,
            Boolean retryable) {
    }

    public record Rejection(String game, int position, String reason) {
    }

    // --- POST /internal/memorycard/messages/deletions ----------------------------------------

    /** Single and bulk deletes in one channel. {@code observedAt} is when Memorycard saw them. */
    public record Deletions(String channelId, List<String> messageIds, Instant observedAt, Boolean force) {
    }

    public record DeletionOutcomes(List<DeletionOutcome> messages) {
    }

    /** {@code deleted}, {@code already_deleted}, {@code not_stored} or {@code channel_mismatch}. */
    public record DeletionOutcome(String messageId, String status) {
    }

    // --- GET /internal/memorycard/messages ---------------------------------------------------

    public record StoredMessages(List<StoredMessage> messages) {
    }

    /** A stored message without a tombstone, for Memorycard's reconciliation pass. */
    public record StoredMessage(
            String messageId,
            Instant postedAt,
            Instant revisionAt,
            List<String> activeGames,
            List<String> confirmedGames,
            List<String> retainedGames,
            boolean needsReview,
            boolean react) {
    }
}
