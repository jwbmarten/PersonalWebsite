package com.jake.api.model.games;

import java.time.Instant;

/** A {@code game_players} row. Hidden by default; the public fields are null until consent. */
public record GamePlayer(
        long id,
        long discordUserId,
        boolean isPublic,
        String publicName,
        String publicSlug,
        Instant consentUpdatedAt,
        Instant createdAt,
        Instant updatedAt) {
}
