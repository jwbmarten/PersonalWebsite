package com.jake.api.gamestats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** The configurable eligibility rule (D39, D84): default, validation, and binding from the environment. No database. */
class LeaderboardEligibilityTest {

    private final ApplicationContextRunner context =
            new ApplicationContextRunner().withUserConfiguration(LeaderboardEligibility.class);

    @Test
    void anUnsetOrBlankSettingUsesTheDefault() {
        Stats.EligibilityRule expected = new Stats.EligibilityRule(new BigDecimal("0.35"));
        assertThat(LeaderboardEligibility.parse(null)).isEqualTo(expected);
        assertThat(LeaderboardEligibility.parse(" ")).isEqualTo(expected);
        assertThat(LeaderboardEligibility.DEFAULT).isEqualTo(expected);
    }

    @Test
    void validSettingsAreUsed() {
        assertThat(LeaderboardEligibility.parse("33.33").fraction()).isEqualByComparingTo("0.3333");
        assertThat(LeaderboardEligibility.parse(" 0 ").fraction()).isEqualByComparingTo("0");
        assertThat(LeaderboardEligibility.parse("100").fraction()).isEqualByComparingTo("1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"35%", "-5", "100.01", "101", "0.25.1", "12.345", "abc", "1e2"})
    void anInvalidPercentageIsRefused(String value) {
        assertThatThrownBy(() -> LeaderboardEligibility.parse(value))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("GAMES_LEADERBOARD_MIN_PERCENT must be a percentage from 0 to 100");
    }

    @Test
    void theRuleItselfRejectsImpossibleValues() {
        assertThatThrownBy(() -> new Stats.EligibilityRule(new BigDecimal("1.01")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Stats.EligibilityRule(new BigDecimal("-0.01")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Stats.EligibilityRule(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theBeanUsesTheDefaultWithoutConfiguration() {
        context.run(ctx -> assertThat(ctx.getBean(Stats.EligibilityRule.class))
                .isEqualTo(LeaderboardEligibility.DEFAULT));
        context.withPropertyValues("GAMES_LEADERBOARD_MIN_PLAYED=").run(ctx -> assertThat(ctx).hasNotFailed());
    }

    @Test
    void theBeanReadsTheEnvironmentVariable() {
        context.withPropertyValues("GAMES_LEADERBOARD_MIN_PERCENT=50")
                .run(ctx -> assertThat(ctx.getBean(Stats.EligibilityRule.class))
                        .isEqualTo(new Stats.EligibilityRule(new BigDecimal("0.50"))));
    }

    @Test
    void anInvalidSettingStopsStartup() {
        context.withPropertyValues("GAMES_LEADERBOARD_MIN_PERCENT=35%").run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(ctx.getStartupFailure()).rootCause()
                    .hasMessageStartingWith("GAMES_LEADERBOARD_MIN_PERCENT must be a percentage");
        });
    }

    @Test
    void theRemovedFloorStopsStartupRatherThanBeingIgnored() {
        context.withPropertyValues("GAMES_LEADERBOARD_MIN_PLAYED=3").run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(ctx.getStartupFailure()).rootCause()
                    .hasMessageStartingWith("GAMES_LEADERBOARD_MIN_PLAYED is no longer supported (D84)");
        });
    }
}
