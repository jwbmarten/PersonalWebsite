package com.jake.api.gamestats;

import java.math.BigDecimal;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The leaderboard eligibility rule (decisions D39 and D84), read once at startup from the
 * environment so that it can be tuned without a code change or a migration:
 * {@code minPlayed = ceil(GAMES_LEADERBOARD_MIN_PERCENT% × available)}, for the game and range.
 *
 * <ul>
 *   <li>{@code GAMES_LEADERBOARD_MIN_PERCENT}: the share of the range's available puzzles, a
 *       percentage from 0 to 100 with at most two decimal places and no {@code %} sign
 *       (default 35).</li>
 *   <li>{@code GAMES_LEADERBOARD_MIN_PLAYED}, the former floor of puzzles, was removed (D84). A
 *       value still set stops the API at startup, so nobody believes a floor still applies.</li>
 * </ul>
 *
 * An unset or blank variable means its default. Any other invalid value stops the API at
 * startup with a message naming the variable, rather than silently using a default.
 * {@link StatsCalculator} is the only place the rule is applied.
 */
@Configuration
public class LeaderboardEligibility {

    public static final String MIN_PERCENT_VARIABLE = "GAMES_LEADERBOARD_MIN_PERCENT";
    public static final String REMOVED_MIN_PLAYED_VARIABLE = "GAMES_LEADERBOARD_MIN_PLAYED";
    public static final BigDecimal DEFAULT_MIN_PERCENT = new BigDecimal("35");
    public static final Stats.EligibilityRule DEFAULT = new Stats.EligibilityRule(DEFAULT_MIN_PERCENT.movePointLeft(2));

    private static final Pattern PERCENT = Pattern.compile("\\d{1,3}(\\.\\d{1,2})?");

    @Bean
    public Stats.EligibilityRule eligibilityRule(@Value("${" + MIN_PERCENT_VARIABLE + ":}") String minPercent,
                                                 @Value("${" + REMOVED_MIN_PLAYED_VARIABLE + ":}") String minPlayed) {
        if (minPlayed != null && !minPlayed.isBlank()) {
            throw new IllegalStateException(REMOVED_MIN_PLAYED_VARIABLE + " is no longer supported (D84): eligibility is "
                    + MIN_PERCENT_VARIABLE + " of the available puzzles alone; remove the setting");
        }
        return parse(minPercent);
    }

    /** The rule from the setting; blank means the default. Throws {@link IllegalStateException}. */
    public static Stats.EligibilityRule parse(String minPercent) {
        BigDecimal percent = DEFAULT_MIN_PERCENT;
        if (minPercent != null && !minPercent.isBlank()) {
            String value = minPercent.strip();
            if (!PERCENT.matcher(value).matches() || new BigDecimal(value).compareTo(BigDecimal.valueOf(100)) > 0) {
                throw new IllegalStateException(MIN_PERCENT_VARIABLE + " must be a percentage from 0 to 100 with at "
                        + "most two decimal places and no % sign (default " + DEFAULT_MIN_PERCENT + ")");
            }
            percent = new BigDecimal(value);
        }
        return new Stats.EligibilityRule(percent.movePointLeft(2));
    }
}
