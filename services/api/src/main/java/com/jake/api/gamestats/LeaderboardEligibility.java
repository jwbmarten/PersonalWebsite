package com.jake.api.gamestats;

import java.math.BigDecimal;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The leaderboard eligibility rule (decision D39), read once at startup from the environment so
 * that it can be tuned without a code change or a migration:
 * {@code minPlayed = min(available, max(GAMES_LEADERBOARD_MIN_PLAYED, ceil(GAMES_LEADERBOARD_MIN_PERCENT% × available)))}.
 *
 * <ul>
 *   <li>{@code GAMES_LEADERBOARD_MIN_PLAYED}: the floor, a whole number of puzzles from 1 to 366
 *       (default 3, which keeps weekly leaderboards meaningful).</li>
 *   <li>{@code GAMES_LEADERBOARD_MIN_PERCENT}: the share of the range's available puzzles, a
 *       percentage from 0 to 100 with at most two decimal places and no {@code %} sign
 *       (default 25).</li>
 * </ul>
 *
 * An unset or blank variable means its default. Any other invalid value stops the API at
 * startup with a message naming the variable, rather than silently using a default.
 * {@link StatsCalculator} is the only place the rule is applied.
 */
@Configuration
public class LeaderboardEligibility {

    public static final String MIN_PLAYED_VARIABLE = "GAMES_LEADERBOARD_MIN_PLAYED";
    public static final String MIN_PERCENT_VARIABLE = "GAMES_LEADERBOARD_MIN_PERCENT";
    public static final int DEFAULT_MIN_PLAYED = 3;
    public static final BigDecimal DEFAULT_MIN_PERCENT = new BigDecimal("25");
    /** A floor above a year of puzzles would make every explicit range (at most 366 days) unreachable. */
    public static final int MAX_MIN_PLAYED = 366;
    public static final Stats.EligibilityRule DEFAULT =
            new Stats.EligibilityRule(DEFAULT_MIN_PLAYED, DEFAULT_MIN_PERCENT.movePointLeft(2));

    private static final Pattern WHOLE = Pattern.compile("\\d{1,3}");
    private static final Pattern PERCENT = Pattern.compile("\\d{1,3}(\\.\\d{1,2})?");

    @Bean
    public Stats.EligibilityRule eligibilityRule(@Value("${" + MIN_PLAYED_VARIABLE + ":}") String minPlayed,
                                                 @Value("${" + MIN_PERCENT_VARIABLE + ":}") String minPercent) {
        return parse(minPlayed, minPercent);
    }

    /** The rule from the two settings; blank means the default. Throws {@link IllegalStateException}. */
    public static Stats.EligibilityRule parse(String minPlayed, String minPercent) {
        int minimum = DEFAULT_MIN_PLAYED;
        if (minPlayed != null && !minPlayed.isBlank()) {
            String value = minPlayed.strip();
            if (!WHOLE.matcher(value).matches() || Integer.parseInt(value) < 1
                    || Integer.parseInt(value) > MAX_MIN_PLAYED) {
                throw new IllegalStateException(MIN_PLAYED_VARIABLE + " must be a whole number of puzzles from 1 to "
                        + MAX_MIN_PLAYED + " (default " + DEFAULT_MIN_PLAYED + ")");
            }
            minimum = Integer.parseInt(value);
        }
        BigDecimal percent = DEFAULT_MIN_PERCENT;
        if (minPercent != null && !minPercent.isBlank()) {
            String value = minPercent.strip();
            if (!PERCENT.matcher(value).matches() || new BigDecimal(value).compareTo(BigDecimal.valueOf(100)) > 0) {
                throw new IllegalStateException(MIN_PERCENT_VARIABLE + " must be a percentage from 0 to 100 with at "
                        + "most two decimal places and no % sign (default " + DEFAULT_MIN_PERCENT + ")");
            }
            percent = new BigDecimal(value);
        }
        return new Stats.EligibilityRule(minimum, percent.movePointLeft(2));
    }
}
