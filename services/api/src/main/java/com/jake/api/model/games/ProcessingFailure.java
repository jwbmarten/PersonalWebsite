package com.jake.api.model.games;

import java.time.Instant;

/**
 * A {@code game_processing_failures} row: a message Memorycard could not process, by code only
 * (never content). Open while {@code resolvedAt} is null.
 */
public record ProcessingFailure(
        long messageId,
        long channelId,
        String errorCode,
        int attempts,
        Instant firstFailedAt,
        Instant lastFailedAt,
        Instant resolvedAt) {
}
