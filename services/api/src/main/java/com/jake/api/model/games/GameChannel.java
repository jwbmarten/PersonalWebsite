package com.jake.api.model.games;

import java.time.Instant;

/** A {@code game_channels} row. The role is Memorycard's role name, never a Discord channel name. */
public record GameChannel(
        long channelId,
        Role role,
        Instant windowStart,
        Instant windowEnd,
        Instant reactionsSince,
        Long checkpointMessageId,
        Instant frozenAt,
        Instant createdAt,
        Instant updatedAt) {

    public enum Role {
        LEGACY,
        SCORES
    }
}
