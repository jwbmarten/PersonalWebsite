package com.jake.api.gamestats;

/**
 * A player as the statistics queries read them. Internal: it holds the Discord user ID, so it is
 * mapped to a public or internal view before it leaves the service. Never log it.
 */
public record PlayerRef(long playerId, long discordUserId, boolean isPublic, String publicName, String publicSlug) {
}
