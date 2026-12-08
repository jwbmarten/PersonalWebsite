package com.jake.api.gamestats;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * How a leaderboard orders its eligible players (D125). Both methods use the same eligibility
 * rule, compare the exact (unrounded) values, and share a rank only when both values are equal.
 *
 * <ul>
 *   <li>{@link #WIN_RATE}: the highest win percentage, then the best average.</li>
 *   <li>{@link #AVERAGE}: the best average (highest score; Tradle: fewest guesses), then the
 *       highest win percentage.</li>
 * </ul>
 *
 * A player without a win percentage (no competitive puzzle played) comes after every player
 * with one, including 0%. The website's default is {@link #WIN_RATE}; it always asks for a
 * method. A request without one gets {@link #API_DEFAULT}, {@link #AVERAGE}, the ranking every
 * client had before D125, so older clients see no change.
 */
public enum Ranking {
    WIN_RATE("win-rate"),
    AVERAGE("average");

    /** The ranking of a request that names none (backwards compatible). */
    public static final Ranking API_DEFAULT = AVERAGE;

    private final String code;

    Ranking(String code) {
        this.code = code;
    }

    @JsonValue
    public String code() {
        return code;
    }

    /** The {@code ranking} query parameter: absent means {@link #API_DEFAULT}; anything unknown is a 400. */
    public static Ranking parse(String value) {
        if (value == null) {
            return API_DEFAULT;
        }
        for (Ranking ranking : values()) {
            if (ranking.code.equals(value)) {
                return ranking;
            }
        }
        throw StatsException.badRequest("invalid_parameter");
    }
}
