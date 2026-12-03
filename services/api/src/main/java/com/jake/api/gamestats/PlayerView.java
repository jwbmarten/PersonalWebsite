package com.jake.api.gamestats;

import java.util.Comparator;
import java.util.function.Function;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * How players appear in a statistics result: which population is read, how a {@link PlayerRef}
 * is mapped, and the order of equal entries. {@link #PUBLIC} is the only view the public API uses.
 */
public record PlayerView<P>(Population population, Function<PlayerRef, P> map, Comparator<P> order) {

    /** A public player: the approved slug and name, nothing else. */
    public record PublicPlayer(String slug, String name) {
    }

    /**
     * An internal player (recaps, owner tools): the internal surrogate ID, the Discord user ID as a
     * string, and the public name and slug if any. Internal endpoints only; never log it.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record InternalPlayer(long playerId, String discordUserId, String publicName, String publicSlug) {
    }

    /** Ties are listed by name (case-insensitively, then exactly), then slug. */
    public static final PlayerView<PublicPlayer> PUBLIC = new PlayerView<>(Population.PUBLIC,
            ref -> new PublicPlayer(ref.publicSlug(), ref.publicName()),
            Comparator.comparing(PublicPlayer::name, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(PublicPlayer::name).thenComparing(PublicPlayer::slug));

    /** Every player; ties are listed by internal player ID, which is stable. */
    public static final PlayerView<InternalPlayer> ALL = new PlayerView<>(Population.ALL,
            ref -> new InternalPlayer(ref.playerId(), Long.toString(ref.discordUserId()),
                    ref.isPublic() ? ref.publicName() : null, ref.isPublic() ? ref.publicSlug() : null),
            Comparator.comparingLong(InternalPlayer::playerId));
}
