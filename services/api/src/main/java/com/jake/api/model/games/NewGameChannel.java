package com.jake.api.model.games;

import java.time.Instant;
import java.util.Objects;

/**
 * A channel to register. Only configuration: the checkpoint and frozen state are never set at
 * registration. Window bounds are inclusive start, exclusive end; null means open.
 */
public record NewGameChannel(
        long channelId,
        GameChannel.Role role,
        Instant windowStart,
        Instant windowEnd,
        Instant reactionsSince) {

    public NewGameChannel {
        Objects.requireNonNull(role, "role");
    }
}
