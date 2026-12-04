package com.jake.api.gamestats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** The configurable eligibility rule (D39): defaults, validation, and binding from the environment. No database. */
class LeaderboardEligibilityTest {

    private final ApplicationContextRunner context =
            new ApplicationContextRunner().withUserConfiguration(LeaderboardEligibility.class);

    @Test
    void unsetOrBlankSettingsUseTheDefaults() {
        Stats.EligibilityRule expected = new Stats.EligibilityRule(3, new BigDecimal("0.25"));
        assertThat(LeaderboardEligibility.parse(null, null)).isEqualTo(expected);
        assertThat(LeaderboardEligibility.parse("", " ")).isEqualTo(expected);
        assertThat(LeaderboardEligibility.DEFAULT).isEqualTo(expected);
    }

    @Test
    void validSettingsAreUsed() {
        Stats.EligibilityRule rule = LeaderboardEligibility.parse("5", "33.33");
        assertThat(rule.minimum()).isEqualTo(5);
        assertThat(rule.fraction()).isEqualByComparingTo("0.3333");
        assertThat(LeaderboardEligibility.parse(" 1 ", "0").fraction()).isEqualByComparingTo("0");
        assertThat(LeaderboardEligibility.parse("366", "100").fraction()).isEqualByComparingTo("1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "367", "1000", "3.5", "abc", "3 puzzles", "+3"})
    void anInvalidFloorIsRefused(String value) {
        assertThatThrownBy(() -> LeaderboardEligibility.parse(value, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("GAMES_LEADERBOARD_MIN_PLAYED must be a whole number of puzzles from 1 to 366");
    }

    @ParameterizedTest
    @ValueSource(strings = {"25%", "-5", "100.01", "101", "0.25.1", "12.345", "abc", "1e2"})
    void anInvalidPercentageIsRefused(String value) {
        assertThatThrownBy(() -> LeaderboardEligibility.parse(null, value))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("GAMES_LEADERBOARD_MIN_PERCENT must be a percentage from 0 to 100");
    }

    @Test
    void theRuleItselfRejectsImpossibleValues() {
        assertThatThrownBy(() -> new Stats.EligibilityRule(0, new BigDecimal("0.25")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Stats.EligibilityRule(3, new BigDecimal("1.01")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Stats.EligibilityRule(3, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theBeanUsesTheDefaultsWithoutConfiguration() {
        context.run(ctx -> assertThat(ctx.getBean(Stats.EligibilityRule.class))
                .isEqualTo(LeaderboardEligibility.DEFAULT));
    }

    @Test
    void theBeanReadsTheEnvironmentVariables() {
        context.withPropertyValues("GAMES_LEADERBOARD_MIN_PLAYED=4", "GAMES_LEADERBOARD_MIN_PERCENT=50")
                .run(ctx -> assertThat(ctx.getBean(Stats.EligibilityRule.class))
                        .isEqualTo(new Stats.EligibilityRule(4, new BigDecimal("0.50"))));
    }

    @Test
    void anInvalidSettingStopsStartup() {
        context.withPropertyValues("GAMES_LEADERBOARD_MIN_PERCENT=25%").run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(ctx.getStartupFailure()).rootCause()
                    .hasMessageStartingWith("GAMES_LEADERBOARD_MIN_PERCENT must be a percentage");
        });
    }
}
