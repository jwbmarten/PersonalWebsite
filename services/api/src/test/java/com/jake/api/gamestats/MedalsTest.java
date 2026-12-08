package com.jake.api.gamestats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The medal rules of D120 as the server computes them (D121), from the D122 eligibility date,
 * without a database. The rule tests start on {@link Medals#ELIGIBLE_FROM}, the first day that
 * counts; the eligibility tests reach back before it. Wins are given
 * directly here; that they are exactly the boards' winner flags is tested in
 * {@code StatsCalculatorTest} and, end to end, in {@code MedalsDatabaseTest}.
 */
class MedalsTest {

    static final LocalDate D1 = Medals.ELIGIBLE_FROM;
    static final LocalDate DEC_8 = LocalDate.of(2026, 12, 8);
    static final long ALICE = 1;
    static final long BOB = 2;

    static Medals.Win<String> win(long player, LocalDate date, String game) {
        return new Medals.Win<>(game, date, player, "p" + player);
    }

    /** One MapTap win a day for {@code days} days from {@code from}. */
    static List<Medals.Win<String>> run(long player, LocalDate from, int days) {
        List<Medals.Win<String>> wins = new ArrayList<>();
        for (int i = 0; i < days; i++) {
            wins.add(win(player, from.plusDays(i), "maptap"));
        }
        return wins;
    }

    static List<String> keys(List<Medals.Award> awards) {
        return awards.stream().map(a -> a.medal().key()).toList();
    }

    // --- Definitions ---------------------------------------------------------------------------

    @Test
    void theMedalsAreThoseOfTheRecapInDisplayOrder() {
        assertThat(Medals.ALL).extracting(Medals.Medal::key, Medals.Medal::kind, Medals.Medal::threshold)
                .containsExactly(
                        tuple("killing_spree", Medals.Kind.STREAK, 3),
                        tuple("killing_frenzy", Medals.Kind.STREAK, 5),
                        tuple("running_riot", Medals.Kind.STREAK, 7),
                        tuple("rampage", Medals.Kind.STREAK, 10),
                        tuple("untouchable", Medals.Kind.STREAK, 15),
                        tuple("invincible", Medals.Kind.STREAK, 20),
                        tuple("double_kill", Medals.Kind.MULTIKILL, 2),
                        tuple("triple_kill", Medals.Kind.MULTIKILL, 3),
                        tuple("overkill", Medals.Kind.MULTIKILL, 4));
        assertThat(Medals.ALL).extracting(Medals.Medal::name).containsExactly("Killing Spree", "Killing Frenzy",
                "Running Riot", "Rampage", "Untouchable", "Invincible", "Double Kill", "Triple Kill", "Overkill");
    }

    @Test
    void overkillIsAchievableOnlyWithAFourthGame() {
        assertThat(Medals.ALL.stream().filter(m -> !m.achievable(3))).extracting(Medals.Medal::key)
                .containsExactly("overkill");
        assertThat(Medals.ALL).allMatch(m -> m.achievable(4));
        assertThat(Medals.ALL.stream().filter(m -> m.achievable(1))).extracting(Medals.Medal::key)
                .containsExactly("killing_spree", "killing_frenzy", "running_riot", "rampage", "untouchable",
                        "invincible");
    }

    // --- Multikills ----------------------------------------------------------------------------

    @Test
    void onlyTheHighestMultikillIsAwardedEachDay() {
        List<Medals.Win<String>> wins = List.of(
                win(ALICE, D1, "maptap"),
                win(BOB, D1, "maptap"), win(BOB, D1, "geohistory"),
                win(ALICE, D1.plusDays(2), "maptap"), win(ALICE, D1.plusDays(2), "geohistory"),
                win(ALICE, D1.plusDays(2), "tradle"),
                win(BOB, D1.plusDays(4), "a"), win(BOB, D1.plusDays(4), "b"), win(BOB, D1.plusDays(4), "c"),
                win(BOB, D1.plusDays(4), "d"), win(BOB, D1.plusDays(4), "e"));
        assertThat(Medals.awards(wins)).extracting(Medals.Award::date, Medals.Award::playerId,
                a -> a.medal().key(), Medals.Award::value).containsExactly(
                        tuple(D1, BOB, "double_kill", 2),
                        tuple(D1.plusDays(2), ALICE, "triple_kill", 3),
                        tuple(D1.plusDays(4), BOB, "overkill", 5));
    }

    @Test
    void aGameWonTwiceOnOneDayAndARepeatedWinCountOnce() {
        List<Medals.Win<String>> wins = List.of(win(ALICE, D1, "maptap"), win(ALICE, D1, "maptap"));
        assertThat(Medals.awards(wins)).isEmpty();
    }

    // --- Killing sprees ------------------------------------------------------------------------

    @Test
    void aSpreeMedalIsAwardedOnlyOnItsExactMilestone() {
        assertThat(Medals.awards(run(ALICE, D1, 2))).isEmpty();
        assertThat(Medals.awards(run(ALICE, D1, 3))).extracting(Medals.Award::date, a -> a.medal().key(),
                Medals.Award::value).containsExactly(tuple(D1.plusDays(2), "killing_spree", 3));
        // Day 4 earns nothing more; day 5 is the next milestone.
        assertThat(keys(Medals.awards(run(ALICE, D1, 4)))).containsExactly("killing_spree");
        assertThat(Medals.awards(run(ALICE, D1, 5))).extracting(Medals.Award::date, a -> a.medal().key())
                .containsExactly(tuple(D1.plusDays(2), "killing_spree"), tuple(D1.plusDays(4), "killing_frenzy"));
    }

    @ParameterizedTest
    @ValueSource(ints = {3, 5, 7, 10, 15, 20})
    void everyMilestoneIsReachedOnItsDayAndNotTheDayBefore(int milestone) {
        List<Medals.Award> before = Medals.awards(run(ALICE, D1, milestone - 1));
        List<Medals.Award> on = Medals.awards(run(ALICE, D1, milestone));
        assertThat(on).hasSize(before.size() + 1);
        Medals.Award last = on.get(on.size() - 1);
        assertThat(last.date()).isEqualTo(D1.plusDays(milestone - 1));
        assertThat(last.value()).isEqualTo(milestone);
        assertThat(last.medal().threshold()).isEqualTo(milestone);
    }

    @Test
    void aLongStreakEarnsEachSpreeMedalOnceAndNothingAfterTwentyDays() {
        assertThat(keys(Medals.awards(run(ALICE, D1, 45)))).containsExactly("killing_spree", "killing_frenzy",
                "running_riot", "rampage", "untouchable", "invincible");
    }

    @Test
    void theStreakGoesOnPastInvincibleWithoutResettingOrMoreMedals() {
        // 60 days in a row: each medal once on its milestone, then nothing for days 21–60 (no
        // second Killing Spree on day 23, as a reset would give). A day off, then three more days:
        // a new streak earns Killing Spree again.
        List<Medals.Win<String>> wins = new ArrayList<>(run(ALICE, D1, 60));
        wins.addAll(run(ALICE, D1.plusDays(61), 3));
        assertThat(Medals.awards(wins)).extracting(a -> a.date().toEpochDay() - D1.toEpochDay() + 1,
                a -> a.medal().key(), Medals.Award::value).containsExactly(
                        tuple(3L, "killing_spree", 3), tuple(5L, "killing_frenzy", 5),
                        tuple(7L, "running_riot", 7), tuple(10L, "rampage", 10),
                        tuple(15L, "untouchable", 15), tuple(20L, "invincible", 20),
                        tuple(64L, "killing_spree", 3));
    }

    @Test
    void aDayWithoutAWinBreaksTheStreak() {
        List<Medals.Win<String>> wins = new ArrayList<>(run(ALICE, D1, 2));
        // D1+2 has no win (a loss, a solo result or no result at all look the same here).
        wins.addAll(run(ALICE, D1.plusDays(3), 2));
        assertThat(Medals.awards(wins)).isEmpty();
        wins.add(win(ALICE, D1.plusDays(5), "tradle"));
        assertThat(Medals.awards(wins)).extracting(Medals.Award::date, a -> a.medal().key())
                .containsExactly(tuple(D1.plusDays(5), "killing_spree"));
    }

    @Test
    void severalWinsOnOneDayAdvanceTheStreakByOneDay() {
        List<Medals.Win<String>> wins = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            wins.add(win(ALICE, D1.plusDays(i), "maptap"));
            wins.add(win(ALICE, D1.plusDays(i), "geohistory"));
        }
        // Two days with two wins each: two Double Kills, but a streak of only 2 (no Killing Spree).
        assertThat(keys(Medals.awards(wins))).containsExactly("double_kill", "double_kill");
    }

    @Test
    void aMultikillAndASpreeOnTheSameDayAreBothAwardedMultikillFirst() {
        List<Medals.Win<String>> wins = new ArrayList<>(run(ALICE, D1, 3));
        wins.add(win(ALICE, D1.plusDays(2), "geohistory"));
        wins.add(win(ALICE, D1.plusDays(2), "tradle"));
        assertThat(Medals.awards(wins)).extracting(Medals.Award::date, a -> a.medal().key(), Medals.Award::value)
                .containsExactly(tuple(D1.plusDays(2), "triple_kill", 3), tuple(D1.plusDays(2), "killing_spree", 3));
    }

    @Test
    void medalsAreEarnedAgainAfterANewStreak() {
        List<Medals.Win<String>> wins = new ArrayList<>(run(ALICE, D1, 6));
        wins.addAll(run(ALICE, D1.plusDays(8), 5));
        wins.addAll(run(ALICE, D1.plusDays(20), 12));
        assertThat(Medals.awards(wins)).extracting(Medals.Award::date, a -> a.medal().key()).containsExactly(
                tuple(D1.plusDays(2), "killing_spree"), tuple(D1.plusDays(4), "killing_frenzy"),
                tuple(D1.plusDays(10), "killing_spree"), tuple(D1.plusDays(12), "killing_frenzy"),
                tuple(D1.plusDays(22), "killing_spree"), tuple(D1.plusDays(24), "killing_frenzy"),
                tuple(D1.plusDays(26), "running_riot"), tuple(D1.plusDays(29), "rampage"));
    }

    @Test
    void playersAreIndependentAndTheOrderIsDateThenPlayer() {
        List<Medals.Win<String>> wins = new ArrayList<>();
        wins.addAll(run(BOB, D1, 3));
        wins.addAll(run(ALICE, D1, 3));
        wins.add(win(BOB, D1.plusDays(2), "geohistory"));
        Collections.reverse(wins);
        assertThat(Medals.awards(wins)).extracting(Medals.Award::playerId, a -> a.medal().key()).containsExactly(
                tuple(ALICE, "killing_spree"), tuple(BOB, "double_kill"), tuple(BOB, "killing_spree"));
    }

    @Test
    void streaksCrossMonthAndYearEnds() {
        assertThat(Medals.awards(run(ALICE, LocalDate.of(2026, 12, 30), 3))).extracting(Medals.Award::date)
                .containsExactly(LocalDate.of(2027, 1, 1));
        assertThat(Medals.awards(run(ALICE, LocalDate.of(2028, 2, 28), 3))).extracting(Medals.Award::date)
                .containsExactly(LocalDate.of(2028, 3, 1)); // 2028 is a leap year: Feb 29 is a day
    }

    // --- Eligibility (D122) --------------------------------------------------------------------

    @Test
    void medalsCountFromDecemberEighthTwentyTwentySixInclusive() {
        assertThat(Medals.ELIGIBLE_FROM).isEqualTo(DEC_8);
    }

    @Test
    void multikillsBeforeTheCutoffAreIgnoredAndOnItAreAwarded() {
        LocalDate dec7 = DEC_8.minusDays(1);
        List<Medals.Win<String>> wins = List.of(
                win(ALICE, LocalDate.of(2026, 3, 1), "maptap"), win(ALICE, LocalDate.of(2026, 3, 1), "geohistory"),
                win(ALICE, dec7, "maptap"), win(ALICE, dec7, "geohistory"), win(ALICE, dec7, "tradle"),
                win(BOB, DEC_8, "maptap"), win(BOB, DEC_8, "geohistory"));
        assertThat(Medals.awards(wins)).extracting(Medals.Award::date, Medals.Award::playerId,
                a -> a.medal().key(), Medals.Award::value).containsExactly(tuple(DEC_8, BOB, "double_kill", 2));
    }

    @Test
    void theCutoffDayCountsTowardBothAMultikillAndAStreak() {
        List<Medals.Win<String>> wins = new ArrayList<>(run(ALICE, DEC_8, 3));
        wins.add(win(ALICE, DEC_8, "geohistory"));
        assertThat(Medals.awards(wins)).extracting(Medals.Award::date, a -> a.medal().key(), Medals.Award::value)
                .containsExactly(tuple(DEC_8, "double_kill", 2), tuple(DEC_8.plusDays(2), "killing_spree", 3));
    }

    @Test
    void aStreakSpanningTheCutoffCountsOnlyItsDaysFromTheCutoff() {
        // Won every day from November 20 to December 20: 31 days, 11 of them before the cutoff.
        List<Medals.Win<String>> wins = run(ALICE, LocalDate.of(2026, 11, 20), 31);
        assertThat(Medals.awards(wins)).extracting(Medals.Award::date, a -> a.medal().key(), Medals.Award::value)
                .containsExactly(tuple(LocalDate.of(2026, 12, 10), "killing_spree", 3),
                        tuple(LocalDate.of(2026, 12, 12), "killing_frenzy", 5),
                        tuple(LocalDate.of(2026, 12, 14), "running_riot", 7),
                        tuple(LocalDate.of(2026, 12, 17), "rampage", 10));
        // Counted from its real start it would have earned medals before the cutoff and
        // Invincible (day 20) just after it.
        assertThat(Medals.awards(wins, LocalDate.of(2026, 11, 20))).extracting(Medals.Award::date,
                a -> a.medal().key()).startsWith(tuple(LocalDate.of(2026, 11, 22), "killing_spree"))
                .contains(tuple(DEC_8.plusDays(1), "invincible"));
    }

    @Test
    void aStreakThatEndedJustBeforeTheCutoffDoesNotCarryOver() {
        List<Medals.Win<String>> wins = new ArrayList<>(run(ALICE, DEC_8.minusDays(4), 4)); // Dec 4–7
        wins.addAll(run(ALICE, DEC_8, 2)); // Dec 8–9: two eligible days
        assertThat(Medals.awards(wins)).isEmpty();
        wins.add(win(ALICE, DEC_8.plusDays(2), "maptap"));
        assertThat(Medals.awards(wins)).extracting(Medals.Award::date, a -> a.medal().key())
                .containsExactly(tuple(LocalDate.of(2026, 12, 10), "killing_spree"));
    }

    /** The earliest day each spree can be earned, for someone who never stops winning. */
    @ParameterizedTest
    @CsvSource({"3, killing_spree, 2026-12-10", "5, killing_frenzy, 2026-12-12", "7, running_riot, 2026-12-14",
            "10, rampage, 2026-12-17", "15, untouchable, 2026-12-22", "20, invincible, 2026-12-27"})
    void eachStreakMilestoneIsFirstPossibleOnItsDay(int milestone, String key, LocalDate first) {
        List<Medals.Win<String>> wins = run(ALICE, LocalDate.of(2026, 10, 1), 120);
        assertThat(Medals.awards(wins).stream().filter(a -> a.medal().key().equals(key)))
                .extracting(Medals.Award::date, Medals.Award::value).containsExactly(tuple(first, milestone));
        assertThat(first).isEqualTo(DEC_8.plusDays(milestone - 1L));
    }

    @Test
    void anEarlierEligibilityDateIsOnlyAnExplicitChoice() {
        List<Medals.Win<String>> wins = run(ALICE, LocalDate.of(2026, 9, 20), 3);
        assertThat(Medals.awards(wins)).isEmpty();
        assertThat(keys(Medals.awards(wins, LocalDate.of(2026, 9, 20)))).containsExactly("killing_spree");
    }

    // --- Lifetime counts -----------------------------------------------------------------------

    @Test
    void lifetimeCountsListEveryMedalForEveryPlayerInTheGivenOrder() {
        List<Medals.Win<String>> wins = new ArrayList<>(run(ALICE, D1, 5));
        wins.add(win(ALICE, D1, "geohistory"));
        wins.add(win(ALICE, D1.plusDays(1), "geohistory"));
        Map<Long, String> players = new LinkedHashMap<>();
        players.put(BOB, "Bob");
        players.put(ALICE, "Alice");
        List<Stats.PlayerMedals<String>> counts = Medals.counts(players, Medals.awards(wins));
        assertThat(counts).extracting(Stats.PlayerMedals::player).containsExactly("Bob", "Alice");
        assertThat(counts.get(0).counts()).containsOnlyKeys(Medals.ALL.stream().map(Medals.Medal::key).toList())
                .allSatisfy((key, count) -> assertThat(count).isZero());
        assertThat(counts.get(1).counts().keySet()).containsExactlyElementsOf(
                Medals.ALL.stream().map(Medals.Medal::key).toList());
        assertThat(counts.get(1).counts()).containsEntry("killing_spree", 1).containsEntry("double_kill", 2)
                .containsEntry("triple_kill", 0).containsEntry("invincible", 0);
    }

    // --- The bot's D120 rule with the D122 cutoff, for every day ------------------------------

    /**
     * The deployed bot's algorithm (Memorycard {@code recaps/medals.py}, D120, with its D122
     * cutoff patch), restated: nothing for a recap date before the cutoff; otherwise each winner's
     * multikill, and a spree medal when walking back over at most {@link #LOOKBACK} earlier days,
     * never past the cutoff, gives a streak equal to a milestone (one more for anyone still
     * winning that far back).
     */
    /** The bot's lookback: the highest milestone (Invincible, 20 days since D123). */
    static final int LOOKBACK = 20;

    static List<String> botMedals(Map<LocalDate, Map<Long, Set<String>>> wins, LocalDate date) {
        List<String> medals = new ArrayList<>();
        if (date.isBefore(Medals.ELIGIBLE_FROM)) {
            return medals;
        }
        Map<Long, Set<String>> today = wins.getOrDefault(date, Map.of());
        for (Map.Entry<Long, Set<String>> player : new java.util.TreeMap<>(today).entrySet()) {
            int count = player.getValue().size();
            String multikill = count >= 4 ? "overkill" : count == 3 ? "triple_kill" : count == 2 ? "double_kill" : null;
            if (multikill != null) {
                medals.add(player.getKey() + ":" + multikill);
            }
            int streak = LOOKBACK + 1;
            for (int back = 1; back <= LOOKBACK; back++) {
                LocalDate earlier = date.minusDays(back);
                if (earlier.isBefore(Medals.ELIGIBLE_FROM)
                        || !wins.getOrDefault(earlier, Map.of()).containsKey(player.getKey())) {
                    streak = back;
                    break;
                }
            }
            int days = streak;
            Medals.ALL.stream().filter(m -> m.kind() == Medals.Kind.STREAK && m.threshold() == days).findFirst()
                    .ifPresent(m -> medals.add(player.getKey() + ":" + m.key()));
        }
        return medals;
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 4, 5, 6, 7, 8})
    void everyDayMatchesTheBotsLookBackRule(long seed) {
        Random random = new Random(seed);
        double winRate = 0.55 + random.nextDouble() * 0.4; // long streaks as well as short ones
        List<Medals.Win<String>> wins = new ArrayList<>();
        Map<LocalDate, Map<Long, Set<String>>> byDate = new HashMap<>();
        List<String> games = List.of("maptap", "geohistory", "tradle", "fourth");
        LocalDate first = D1.minusDays(60); // streaks of every length are running at the cutoff
        LocalDate last = D1.plusDays(200);
        for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
            for (long player = 1; player <= 3; player++) {
                for (String game : games) {
                    if (random.nextDouble() < winRate * (game.equals("fourth") ? 0.3 : 1)) {
                        wins.add(win(player, day, game));
                        byDate.computeIfAbsent(day, d -> new HashMap<>())
                                .computeIfAbsent(player, p -> new HashSet<>()).add(game);
                    }
                }
            }
        }
        List<Medals.Award> awards = Medals.awards(wins);
        Set<String> seen = new TreeSet<>();
        for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
            LocalDate date = day;
            List<String> server = awards.stream().filter(a -> a.date().equals(date))
                    .map(a -> a.playerId() + ":" + a.medal().key()).toList();
            assertThat(server).as(date.toString()).isEqualTo(botMedals(byDate, date));
            server.forEach(m -> seen.add(m.substring(m.indexOf(':') + 1)));
        }
        assertThat(seen).as("the sample reaches several tiers").contains("killing_spree", "double_kill",
                "triple_kill");
    }
}
