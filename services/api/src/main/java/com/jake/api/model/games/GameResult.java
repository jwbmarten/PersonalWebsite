package com.jake.api.model.games;

import java.time.Instant;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * A stored {@code game_results} row, active or not.
 *
 * <p>Lifecycle columns are nullable instants: {@code retainedAt} (kept from an earlier revision
 * because its game has an error issue, D24), {@code removedAt}, and the owner's exclusion
 * ({@code excludedAt} with {@code excludedReason}, always set together). Whether a result counts
 * also depends on its message's tombstone, which is not part of this row.
 */
public record GameResult(
        long id,
        long messageId,
        long playerId,
        String game,
        PuzzleId puzzle,
        int position,
        ResultMetric metric,
        JsonNode details,
        String parserVersion,
        Instant retainedAt,
        Instant removedAt,
        Instant excludedAt,
        String excludedReason,
        Instant createdAt,
        Instant updatedAt) {
}
