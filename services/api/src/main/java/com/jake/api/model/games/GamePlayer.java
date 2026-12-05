package com.jake.api.model.games;

import java.time.Instant;

/**
 * A {@code game_players} row. Hidden by default; the public fields are null until consent.
 * {@code erasedAt} is set once the owner erased the player's data (V6): the row then holds only
 * the Discord user ID, so that author's messages are refused from then on.
 */
public record GamePlayer(
        long id,
        long discordUserId,
        boolean isPublic,
        String publicName,
        String publicSlug,
        Instant consentUpdatedAt,
        Instant createdAt,
        Instant updatedAt,
        Instant erasedAt) {
}
