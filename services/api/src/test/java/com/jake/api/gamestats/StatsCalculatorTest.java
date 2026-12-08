package com.jake.api.gamestats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jake.api.model.games.Game;
import com.jake.api.model.games.PuzzleId;
import com.jake.api.model.games.PuzzleKind;
import com.jake.api.model.games.ResultMetric;

/**
 * Every statistics definition of design §13 (D8, D10) on synthetic results, without a database.
 * Players are plain names here; the real views are tested in {@code GameStatsDatabaseTest}.
 */
class StatsCalculatorTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static final LocalDate EPOCH = LocalDate.of(2022, 3, 7);
    static final Game MAPTAP = new Game("maptap", "MapTap", PuzzleKind.DATE, Game.PrimaryMetric.SCORE, true, 1000,
            null, null, null, 1, 1, true);
    static final Game GEOHISTORY = new Game("geohistory", "GeoHistory", PuzzleKind.DATE, Game.PrimaryMetric.SCORE, true,
            1000, null, null, null, 1, 2, true);
    static final Game TRADLE = new Game("tradle", "Tradle", PuzzleKind.NUMBER, Game.PrimaryMetric.ATTEMPTS, false,
            null, 6, EPOCH, Game.EpochStatus.OBSERVED, 1, 3, true);
    static final LocalDate D1 = LocalDate.of(2026, 11, 1);

    static StatsCalculator<String> calculator(Game game) {
        return calculator(game, LeaderboardEligibility.DEFAULT);
    }

    static StatsCalculator<String> calculator(Game game, Stats.EligibilityRule eligibility) {
        return new StatsCalculator<>(game, Comparator.<String>naturalOrder(), eligibility);
    }

    static Stats.EligibilityRule rule(String fraction) {
        return new Stats.EligibilityRule(new BigDecimal(fraction));
    }

    static long id(String name) {
        return name.charAt(0);
    }

    static StatsRow<String> score(String player, LocalDate date, int score) {
        return new StatsRow<>(id(player), player, PuzzleId.ofDate(date), date, new ResultMetric.Score(score, 1000),
                JSON.createObjectNode());
    }

    static StatsRow<String> maptap(String player, LocalDate date, int... rounds) {
        ObjectNode details = JSON.createObjectNode();
        ArrayNode array = details.putArray("rounds");
        int total = 0;
        int[] weights = StatsCalculator.MAPTAP_WEIGHTS;
        for (int i = 0; i < rounds.length; i++) {
            array.addObject().put("score", rounds[i]).put("emoji", "🎯");
            total += rounds[i] * weights[i];
        }
        return new StatsRow<>(id(player), player, PuzzleId.ofDate(date), date, new ResultMetric.Score(total, 1000),
                details);
    }

    static StatsRow<String> geohistory(String player, LocalDate date, String... symbolsAndTiers) {
        ObjectNode details = JSON.createObjectNode();
        ArrayNode array = details.putArray("rounds");
        for (int i = 0; i < symbolsAndTiers.length; i += 2) {
            ObjectNode round = array.addObject().put("symbol", symbolsAndTiers[i]);
            if (symbolsAndTiers[i + 1] == null) {
                round.putNull("tier");
            } else {
                round.put("tier", symbolsAndTiers[i + 1]);
            }
        }
        return new StatsRow<>(id(player), player, PuzzleId.ofDate(date), date, new ResultMetric.Score(500, 1000),
                details);
    }

    static StatsRow<String> tradle(String player, int number, Integer attempts, int max) {
        boolean solved = attempts != null;
        return new StatsRow<>(id(player), player, PuzzleId.ofNumber(number), EPOCH.plusDays(number - 1L),
                new ResultMetric.Attempts(solved, solved ? attempts : max, max), JSON.createObjectNode());
    }

    // --- Wins (the medals' input, D121) -------------------------------------------------------

    @Nested
    class Wins {

        @Test
        void theWinsAreExactlyTheBoardsWinnerFlags() {
            List<StatsRow<String>> rows = List.of(
                    score("Al", D1, 900), score("Bo", D1, 900), score("Cy", D1, 800), // a tie: both win
                    score("Al", D1.plusDays(1), 990), // solo: no winner
                    score("Bo", D1.plusDays(2), 700), score("Cy", D1.plusDays(2), 750));
            StatsCalculator<String> calculator = calculator(MAPTAP);
            List<String> fromBoards = calculator.boards(rows).stream().flatMap(b -> b.entries().stream()
                    .filter(Stats.BoardEntry::winner).map(e -> b.puzzleDate() + " " + e.player())).toList();
            assertThat(calculator.wins(rows)).extracting(w -> w.date() + " " + w.player())
                    .containsExactlyElementsOf(fromBoards)
                    .containsExactly(D1 + " Al", D1 + " Bo", D1.plusDays(2) + " Cy");
            assertThat(calculator.wins(rows)).extracting(Medals.Win::game, Medals.Win::playerId)
                    .contains(tuple("maptap", id("Al")));
        }

        @Test
        void aTradleWinIsOnItsEpochDateAndAnUnsolvedPuzzleHasNoWinner() {
            List<StatsRow<String>> rows = List.of(
                    tradle("Al", 100, 3, 6), tradle("Bo", 100, null, 6),
                    tradle("Al", 101, null, 6), tradle("Bo", 101, null, 6), // nobody solved it
                    tradle("Al", 102, 2, 6), tradle("Bo", 102, 2, 6)); // tied solves: both win
            assertThat(calculator(TRADLE).wins(rows)).extracting(Medals.Win::date, Medals.Win::player)
                    .containsExactly(tuple(EPOCH.plusDays(99), "Al"), tuple(EPOCH.plusDays(101), "Al"),
                            tuple(EPOCH.plusDays(101), "Bo"));
        }

        @Test
        void aPuzzleWithoutADateEarnsNoMedalDay() {
            StatsRow<String> a = new StatsRow<>(id("Al"), "Al", PuzzleId.ofNumber(7), null,
                    new ResultMetric.Attempts(true, 2, 6), JSON.createObjectNode());
            StatsRow<String> b = new StatsRow<>(id("Bo"), "Bo", PuzzleId.ofNumber(7), null,
                    new ResultMetric.Attempts(true, 4, 6), JSON.createObjectNode());
            assertThat(calculator(TRADLE).wins(List.of(a, b))).isEmpty();
        }
    }

    // --- Boards ------------------------------------------------------------------------------

    @Nested
    class Boards {

        @Test
        void tiesShareARankAndTheNextIsSkipped() {
            Stats.Board<String> board = calculator(MAPTAP).board(List.of(
                    score("Cy", D1, 800), score("Al", D1, 900), score("Bo", D1, 900), score("Di", D1, 700)));
            assertThat(board.entries()).extracting(Stats.BoardEntry::player, Stats.BoardEntry::rank,
                    Stats.BoardEntry::winner).containsExactly(
                    tuple("Al", 1, true), tuple("Bo", 1, true), tuple("Cy", 3, false), tuple("Di", 4, false));
            assertThat(board.competitive()).isTrue();
            assertThat(board.winningMargin()).isZero();
            assertThat(board.participants()).isEqualTo(4);
        }

        @Test
        void aSingleWinnerHasAMarginOverTheBestNonWinner() {
            Stats.Board<String> board = calculator(MAPTAP).board(List.of(
                    score("Al", D1, 833), score("Bo", D1, 821), score("Cy", D1, 821)));
            assertThat(board.winningMargin()).isEqualTo(12);
            assertThat(board.entries()).extracting(Stats.BoardEntry::rank).containsExactly(1, 2, 2);
        }

        @Test
        void aSingleParticipantHasAResultButNoWin() {
            Stats.Board<String> board = calculator(MAPTAP).board(List.of(score("Al", D1, 990)));
            assertThat(board.competitive()).isFalse();
            assertThat(board.winningMargin()).isNull();
            assertThat(board.entries()).extracting(Stats.BoardEntry::rank, Stats.BoardEntry::winner)
                    .containsExactly(tuple(1, false));
        }

        @Test
        void aTradleEveryoneFailedHasNoWinnerAndIsNotCompetitive() {
            Stats.Board<String> board = calculator(TRADLE).board(List.of(
                    tradle("Al", 1700, null, 6), tradle("Bo", 1700, null, 6), tradle("Cy", 1700, null, 6)));
            assertThat(board.competitive()).isFalse();
            assertThat(board.winningMargin()).isNull();
            assertThat(board.entries()).extracting(Stats.BoardEntry::rank, Stats.BoardEntry::winner)
                    .containsOnly(tuple(1, false));
            assertThat(board.group().solveRate()).isEqualByComparingTo("0");
            assertThat(board.group().solvedAverage()).isNull();
            assertThat(board.group().adjustedAverage()).isEqualByComparingTo("7.0");
        }

        @Test
        void solvesRankAboveFailuresWhichAllTieForLast() {
            Stats.Board<String> board = calculator(TRADLE).board(List.of(
                    tradle("Cy", 1700, null, 6), tradle("Al", 1700, 4, 6), tradle("Bo", 1700, null, 6)));
            assertThat(board.entries()).extracting(Stats.BoardEntry::player, Stats.BoardEntry::rank,
                    Stats.BoardEntry::winner, Stats.BoardEntry::solved).containsExactly(
                    tuple("Al", 1, true, true), tuple("Bo", 2, false, false), tuple("Cy", 2, false, false));
            assertThat(board.winningMargin()).isEqualTo(3); // X counts as 7: 7 - 4
            assertThat(board.group().solveRate()).isEqualByComparingTo("33.3");
            assertThat(board.group().solvedAverage()).isEqualByComparingTo("4.0");
            assertThat(board.group().adjustedAverage()).isEqualByComparingTo("6.0");
        }

        @Test
        void anyValidMaximumOfAttemptsIsHandled() {
            // 7/9 solved still beats an X/6 failure, and each failure counts as its own maximum + 1.
            Stats.Board<String> board = calculator(TRADLE).board(List.of(
                    tradle("Al", 1700, null, 6), tradle("Bo", 1700, 7, 9), tradle("Cy", 1700, null, 9)));
            assertThat(board.entries()).extracting(Stats.BoardEntry::player, Stats.BoardEntry::rank)
                    .containsExactly(tuple("Bo", 1), tuple("Al", 2), tuple("Cy", 2));
            assertThat(board.winningMargin()).isZero(); // 7 guesses against X/6 counted as 7
            assertThat(board.group().adjustedAverage()).isEqualByComparingTo("8.0"); // (7 + 7 + 10) / 3
        }

        @Test
        void groupAverageAndMedianRoundHalfUp() {
            Stats.Board<String> board = calculator(MAPTAP).board(List.of(
                    score("Al", D1, 803), score("Bo", D1, 804), score("Cy", D1, 800), score("Di", D1, 810)));
            assertThat(board.group().average()).isEqualByComparingTo("804.3"); // 804.25 half-up
            assertThat(board.group().median()).isEqualByComparingTo("803.5");
            assertThat(board.group().average().scale()).isEqualTo(1);
        }

        @Test
        void theResultIsTheSameWhateverTheInputOrder() {
            List<StatsRow<String>> rows = new ArrayList<>(List.of(score("Al", D1, 900), score("Bo", D1, 900),
                    score("Cy", D1, 850), score("Di", D1, 700), score("Ed", D1, 850)));
            Stats.Board<String> expected = calculator(MAPTAP).board(rows);
            Random random = new Random(7);
            for (int i = 0; i < 10; i++) {
                Collections.shuffle(rows, random);
                assertThat(calculator(MAPTAP).board(rows)).isEqualTo(expected);
            }
            assertThat(expected.entries()).extracting(Stats.BoardEntry::player)
                    .containsExactly("Al", "Bo", "Cy", "Ed", "Di");
        }
    }

    // --- Leaderboards ------------------------------------------------------------------------

    @Nested
    class Leaderboards {

        @Test
        void eligibilityFollowsTheDefaultRule() {
            // D84: ceil(35% x available), with no floor of puzzles.
            Stats.EligibilityRule rule = LeaderboardEligibility.DEFAULT;
            assertThat(StatsCalculator.minPlayed(0, rule)).isZero(); // an empty range
            assertThat(StatsCalculator.minPlayed(1, rule)).isEqualTo(1); // ceil(0.35)
            assertThat(StatsCalculator.minPlayed(2, rule)).isEqualTo(1); // ceil(0.7): no three-game floor
            assertThat(StatsCalculator.minPlayed(3, rule)).isEqualTo(2); // ceil(1.05)
            assertThat(StatsCalculator.minPlayed(5, rule)).isEqualTo(2); // ceil(1.75)
            assertThat(StatsCalculator.minPlayed(7, rule)).isEqualTo(3); // ceil(2.45)
            assertThat(StatsCalculator.minPlayed(12, rule)).isEqualTo(5); // ceil(4.2)
            assertThat(StatsCalculator.minPlayed(20, rule)).isEqualTo(7); // exactly 7.0: not rounded up further
            assertThat(StatsCalculator.minPlayed(21, rule)).isEqualTo(8); // ceil(7.35)
            assertThat(StatsCalculator.minPlayed(40, rule)).isEqualTo(14);
            assertThat(StatsCalculator.minPlayed(44, rule)).isEqualTo(16); // ceil(15.4): the rehearsal's all-time MapTap
            assertThat(StatsCalculator.minPlayed(100, rule)).isEqualTo(35);
            assertThat(StatsCalculator.minPlayed(366, rule)).isEqualTo(129); // ceil(128.1)
        }

        @Test
        void eligibilityFollowsAConfiguredShare() {
            assertThat(StatsCalculator.minPlayed(20, rule("0.25"))).isEqualTo(5);
            assertThat(StatsCalculator.minPlayed(100, rule("0"))).isZero(); // everyone with a result qualifies
            assertThat(StatsCalculator.minPlayed(9, rule("0.5"))).isEqualTo(5); // ceil(4.5)
            assertThat(StatsCalculator.minPlayed(30, rule("0.333"))).isEqualTo(10); // ceil(9.99)
            assertThat(StatsCalculator.minPlayed(30, rule("1"))).isEqualTo(30); // never more than available
        }

        @Test
        void theThresholdIsInclusiveAtTheBoundary() {
            // 20 puzzles: 7 played qualifies (exactly 35%), 6 does not.
            List<StatsRow<String>> rows = new ArrayList<>();
            for (int day = 0; day < 20; day++) {
                rows.add(score("Al", D1.plusDays(day), 800));
                if (day < 7) {
                    rows.add(score("Bo", D1.plusDays(day), 700));
                }
                if (day < 6) {
                    rows.add(score("Cy", D1.plusDays(day), 990));
                }
            }
            Stats.Leaderboard<String> board = calculator(MAPTAP).leaderboard(rows, rows, D1.plusDays(19), null, null);
            assertThat(board.minPlayed()).isEqualTo(7);
            assertThat(entry(board, "Bo").eligible()).isTrue();
            assertThat(entry(board, "Cy").eligible()).isFalse();
            assertThat(entry(board, "Cy").rank()).isNull();
            assertThat(board.players()).extracting(Stats.LeaderboardEntry::player).containsExactly("Al", "Bo", "Cy");
        }

        @Test
        void aShortRangeNeedsNoThreeGameMinimum() {
            // Two puzzles: one played is enough (ceil(0.7) = 1), where the old floor of three ranked nobody.
            List<StatsRow<String>> rows = List.of(score("Al", D1, 800), score("Bo", D1.plusDays(1), 900));
            Stats.Leaderboard<String> board = calculator(MAPTAP).leaderboard(rows, rows, D1.plusDays(1), D1, D1.plusDays(1));
            assertThat(board.available()).isEqualTo(2);
            assertThat(board.minPlayed()).isEqualTo(1);
            assertThat(board.players()).extracting(Stats.LeaderboardEntry::rank).containsExactly(1, 2);
        }

        @Test
        void aWeeklyBoardRanksRegularPlayersAndListsTheRestSeparately() {
            // Seven puzzles: minPlayed 3. Al plays all 7, Bo 4, Cy 3, Di 2.
            List<StatsRow<String>> rows = new ArrayList<>();
            for (int day = 0; day < 7; day++) {
                rows.add(score("Al", D1.plusDays(day), 800));
                if (day < 4) {
                    rows.add(score("Bo", D1.plusDays(day), 900));
                }
                if (day < 3) {
                    rows.add(score("Cy", D1.plusDays(day), 850));
                }
                if (day < 2) {
                    rows.add(score("Di", D1.plusDays(day), 990));
                }
            }
            Stats.Leaderboard<String> board = calculator(MAPTAP).leaderboard(rows, rows, D1.plusDays(6),
                    D1, D1.plusDays(6));

            assertThat(board.available()).isEqualTo(7);
            assertThat(board.minPlayed()).isEqualTo(3);
            assertThat(board.rule()).isEqualTo(LeaderboardEligibility.DEFAULT);
            // Ranked eligible players first, then the ineligible: listed, unranked, best average not ranked.
            assertThat(board.players()).extracting(Stats.LeaderboardEntry::player)
                    .containsExactly("Bo", "Cy", "Al", "Di");
            assertThat(board.players()).extracting(Stats.LeaderboardEntry::rank).containsExactly(1, 2, 3, null);
            assertThat(board.players()).extracting(Stats.LeaderboardEntry::eligible)
                    .containsExactly(true, true, true, false);
            assertThat(entry(board, "Di").played()).isEqualTo(2);
            assertThat(entry(board, "Di").average()).isEqualByComparingTo("990.0");

            // The same rows under a 70% share (5 of 7): only Al is ranked.
            Stats.Leaderboard<String> strict = calculator(MAPTAP, rule("0.7")).leaderboard(rows, rows,
                    D1.plusDays(6), D1, D1.plusDays(6));
            assertThat(strict.minPlayed()).isEqualTo(5);
            assertThat(strict.players()).extracting(Stats.LeaderboardEntry::rank).containsExactly(1, null, null, null);
            assertThat(strict.players()).extracting(Stats.LeaderboardEntry::player)
                    .containsExactly("Al", "Bo", "Cy", "Di");
        }

        @Test
        void winsCountOnlyCompetitivePuzzlesAndMissedPuzzlesNeverCountAgainst() {
            List<StatsRow<String>> rows = new ArrayList<>();
            // Day 1: Al beats Bo. Day 2: Al and Bo tie. Day 3: Al alone (not competitive).
            // Day 4: Bo beats Cy (Al missed it). Days 5-6: Bo alone.
            rows.add(score("Al", D1, 900));
            rows.add(score("Bo", D1, 800));
            rows.add(score("Al", D1.plusDays(1), 850));
            rows.add(score("Bo", D1.plusDays(1), 850));
            rows.add(score("Al", D1.plusDays(2), 999));
            rows.add(score("Bo", D1.plusDays(3), 700));
            rows.add(score("Cy", D1.plusDays(3), 600));
            rows.add(score("Bo", D1.plusDays(4), 700));
            rows.add(score("Bo", D1.plusDays(5), 700));
            // A 70% share (5 of 6) keeps Al (3 played) ineligible; this test is about wins, not the threshold.
            Stats.Leaderboard<String> board = calculator(MAPTAP, rule("0.7")).leaderboard(rows, rows,
                    D1.plusDays(5), null, null);

            assertThat(board.available()).isEqualTo(6);
            assertThat(board.minPlayed()).isEqualTo(5);
            Stats.LeaderboardEntry<String> al = entry(board, "Al");
            assertThat(al.played()).isEqualTo(3);
            assertThat(al.wins()).isEqualTo(2);
            assertThat(al.competitivePlayed()).isEqualTo(2);
            assertThat(al.winPercent()).isEqualByComparingTo("100.0");
            assertThat(al.eligible()).isFalse();
            assertThat(al.rank()).isNull();
            Stats.LeaderboardEntry<String> bo = entry(board, "Bo");
            assertThat(bo.wins()).isEqualTo(2); // the tie and day 4
            assertThat(bo.competitivePlayed()).isEqualTo(3);
            assertThat(bo.winPercent()).isEqualByComparingTo("66.7");
            assertThat(bo.eligible()).isTrue();
            assertThat(bo.rank()).isEqualTo(1);
            Stats.LeaderboardEntry<String> cy = entry(board, "Cy");
            assertThat(cy.winPercent()).isEqualByComparingTo("0.0");
            // Eligible first, then the ineligible by games played.
            assertThat(board.players()).extracting(Stats.LeaderboardEntry::player).containsExactly("Bo", "Al", "Cy");
        }

        @Test
        void eligiblePlayersWithTheSameAverageShareARank() {
            List<StatsRow<String>> rows = new ArrayList<>();
            for (int day = 0; day < 5; day++) {
                rows.add(score("Al", D1.plusDays(day), 800));
                rows.add(score("Bo", D1.plusDays(day), 800));
                rows.add(score("Cy", D1.plusDays(day), 700));
            }
            // Equal on both metrics (the same average, and both win every puzzle, tied): a shared
            // rank under either method (D125).
            for (Ranking ranking : Ranking.values()) {
                Stats.Leaderboard<String> board = calculator(MAPTAP).leaderboard(rows, rows, D1, null, null, ranking);
                assertThat(board.players()).as(ranking.code())
                        .extracting(Stats.LeaderboardEntry::player, Stats.LeaderboardEntry::rank)
                        .containsExactly(tuple("Al", 1), tuple("Bo", 1), tuple("Cy", 3));
                assertThat(entry(board, "Al").winPercent()).isEqualByComparingTo("100.0");
            }
        }

        @Test
        void tradleAveragesAreFailureAdjustedAndLowerIsBetter() {
            List<StatsRow<String>> rows = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                rows.add(tradle("Al", 1700 + i, 3, 6));
                rows.add(tradle("Bo", 1700 + i, i == 0 ? null : 2, 6));
            }
            Stats.Leaderboard<String> board = calculator(TRADLE).leaderboard(rows, rows, EPOCH.plusDays(1704), null, null);
            Stats.LeaderboardEntry<String> al = entry(board, "Al");
            Stats.LeaderboardEntry<String> bo = entry(board, "Bo");
            assertThat(al.average()).isEqualByComparingTo("3.0");
            assertThat(bo.average()).isEqualByComparingTo("3.0"); // (7 + 2 × 4) / 5
            // Equal averages: the win percentage breaks the tie (D125; Bo 4 of 5, Al 1 of 5).
            assertThat(board.ranking()).isEqualTo(Ranking.AVERAGE);
            assertThat(board.players()).extracting(Stats.LeaderboardEntry::player, Stats.LeaderboardEntry::rank)
                    .containsExactly(tuple("Bo", 1), tuple("Al", 2));
            assertThat(bo.best()).isEqualTo(new Stats.Best(2, 4));
            assertThat(bo.attempts().failed()).isEqualTo(1);
            assertThat(bo.attempts().solveRate()).isEqualByComparingTo("80.0");
            assertThat(bo.attempts().solvedAverage()).isEqualByComparingTo("2.0");
            assertThat(bo.attempts().distribution()).extracting(Stats.Count::key, Stats.Count::count).containsExactly(
                    tuple("1", 0), tuple("2", 4), tuple("3", 0), tuple("4", 0), tuple("5", 0), tuple("6", 0),
                    tuple("X", 1));
            assertThat(bo.wins()).isEqualTo(4);
            assertThat(al.wins()).isEqualTo(1); // the puzzle Bo failed
        }

        @Test
        void aPlayerWhoNeverSolvedHasNoPersonalBest() {
            List<StatsRow<String>> rows = List.of(tradle("Al", 1700, null, 6));
            assertThat(entry(calculator(TRADLE).leaderboard(rows, rows, EPOCH, null, null), "Al").best()).isNull();
        }

        @Test
        void recentFormIsTheLastTenResultsAgainstTheOverallMean() {
            List<StatsRow<String>> rows = new ArrayList<>();
            for (int day = 0; day < 12; day++) {
                rows.add(score("Al", D1.plusDays(day), day < 2 ? 0 : 900));
            }
            Stats.Form form = entry(calculator(MAPTAP).leaderboard(rows, rows, D1, null, null), "Al").form();
            assertThat(form.results()).isEqualTo(10);
            assertThat(form.recent()).isEqualByComparingTo("900.0");
            assertThat(form.overall()).isEqualByComparingTo("750.0");
        }

        @Test
        void personalBestCountsHowOftenItWasReached() {
            List<StatsRow<String>> rows = List.of(score("Al", D1, 950), score("Al", D1.plusDays(1), 950),
                    score("Al", D1.plusDays(2), 900));
            assertThat(entry(calculator(MAPTAP).leaderboard(rows, rows, D1, null, null), "Al").best())
                    .isEqualTo(new Stats.Best(950, 2));
        }
    }

    // --- Ranking methods (D125) --------------------------------------------------------------

    @Nested
    class Rankings {

        static Stats.Leaderboard<String> board(Game game, List<StatsRow<String>> rows, Ranking ranking) {
            return calculator(game).leaderboard(rows, rows, D1, null, null, ranking);
        }

        static List<org.assertj.core.groups.Tuple> standings(Stats.Leaderboard<String> board) {
            return board.players().stream().map(e -> tuple(e.player(), e.rank())).toList();
        }

        @Test
        void winRateAndAverageCanDisagreeForScoredGames() {
            for (Game game : List.of(MAPTAP, GEOHISTORY)) {
                // Al wins two of three narrowly; Bo wins one by a lot. Cy played once: unranked.
                List<StatsRow<String>> rows = List.of(
                        score("Al", D1, 700), score("Bo", D1, 600), score("Cy", D1, 100),
                        score("Al", D1.plusDays(1), 500), score("Bo", D1.plusDays(1), 490),
                        score("Al", D1.plusDays(2), 100), score("Bo", D1.plusDays(2), 900));
                Stats.Leaderboard<String> winRate = board(game, rows, Ranking.WIN_RATE);
                Stats.Leaderboard<String> average = board(game, rows, Ranking.AVERAGE);
                assertThat(entry(winRate, "Al").winPercent()).isEqualByComparingTo("66.7");
                assertThat(entry(winRate, "Al").average()).isEqualByComparingTo("433.3");
                assertThat(entry(winRate, "Bo").winPercent()).isEqualByComparingTo("33.3");
                assertThat(entry(winRate, "Bo").average()).isEqualByComparingTo("663.3");

                assertThat(winRate.ranking()).isEqualTo(Ranking.WIN_RATE);
                assertThat(standings(winRate)).as(game.slug())
                        .containsExactly(tuple("Al", 1), tuple("Bo", 2), tuple("Cy", null));
                assertThat(average.ranking()).isEqualTo(Ranking.AVERAGE);
                assertThat(standings(average)).as(game.slug())
                        .containsExactly(tuple("Bo", 1), tuple("Al", 2), tuple("Cy", null));
                // Eligibility is the same rule under both methods.
                assertThat(winRate.minPlayed()).isEqualTo(average.minPlayed()).isEqualTo(2);
                // Without a method, the API's default: average, as before D125.
                assertThat(calculator(game).leaderboard(rows, rows, D1, null, null)).isEqualTo(average);
            }
        }

        @Test
        void winRateAndAverageCanDisagreeForTradleWhereFewerGuessesAreBetter() {
            // Al always solves in 3; Bo wins three of four in 2 but fails one (counted as 7).
            List<StatsRow<String>> rows = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                rows.add(tradle("Al", 1700 + i, 3, 6));
                rows.add(tradle("Bo", 1700 + i, i == 1 ? null : 2, 6));
            }
            Stats.Leaderboard<String> winRate = board(TRADLE, rows, Ranking.WIN_RATE);
            Stats.Leaderboard<String> average = board(TRADLE, rows, Ranking.AVERAGE);
            assertThat(entry(average, "Al").average()).isEqualByComparingTo("3.0");
            assertThat(entry(average, "Bo").average()).isEqualByComparingTo("3.3"); // 13 / 4 = 3.25
            assertThat(entry(average, "Bo").winPercent()).isEqualByComparingTo("75.0");
            assertThat(standings(winRate)).containsExactly(tuple("Bo", 1), tuple("Al", 2));
            assertThat(standings(average)).containsExactly(tuple("Al", 1), tuple("Bo", 2));
        }

        @Test
        void anEqualWinRateIsBrokenByTheBetterAverageInTheGamesDirection() {
            // Scores: each wins one of two; Al's average is higher (750 against 725).
            List<StatsRow<String>> scores = List.of(score("Al", D1, 900), score("Bo", D1, 800),
                    score("Al", D1.plusDays(1), 600), score("Bo", D1.plusDays(1), 650));
            assertThat(standings(board(MAPTAP, scores, Ranking.WIN_RATE)))
                    .containsExactly(tuple("Al", 1), tuple("Bo", 2));
            // Tradle: each wins one of two; Al averages fewer guesses (3.5 against 4.0).
            List<StatsRow<String>> guesses = List.of(tradle("Bo", 1700, 4, 6), tradle("Al", 1700, 2, 6),
                    tradle("Al", 1701, 5, 6), tradle("Bo", 1701, 4, 6));
            Stats.Leaderboard<String> tradle = board(TRADLE, guesses, Ranking.WIN_RATE);
            assertThat(entry(tradle, "Al").winPercent()).isEqualByComparingTo(entry(tradle, "Bo").winPercent());
            assertThat(standings(tradle)).containsExactly(tuple("Al", 1), tuple("Bo", 2));
        }

        @Test
        void anEqualAverageIsBrokenByTheHigherWinRate() {
            // Both average 700; Bo is listed first by name only if nothing else separates them.
            List<StatsRow<String>> rows = List.of(score("Al", D1, 900), score("Bo", D1, 800),
                    score("Al", D1.plusDays(1), 700), score("Bo", D1.plusDays(1), 600),
                    score("Al", D1.plusDays(2), 500), score("Bo", D1.plusDays(2), 700));
            Stats.Leaderboard<String> average = board(MAPTAP, rows, Ranking.AVERAGE);
            assertThat(entry(average, "Al").average()).isEqualByComparingTo(entry(average, "Bo").average());
            assertThat(standings(average)).containsExactly(tuple("Al", 1), tuple("Bo", 2));
        }

        @Test
        void averagesAreComparedUnrounded() {
            // Al 4,802 / 6 = 800.33; Bo 8,003 / 10 = 800.3: both read 800.3, but Al is ahead.
            List<StatsRow<String>> rows = new ArrayList<>();
            for (int day = 0; day < 10; day++) {
                if (day < 6) {
                    rows.add(score("Al", D1.plusDays(day), day < 4 ? 800 : 801));
                }
                rows.add(score("Bo", D1.plusDays(day), day < 7 ? 800 : 801));
            }
            Stats.Leaderboard<String> average = board(MAPTAP, rows, Ranking.AVERAGE);
            assertThat(entry(average, "Al").average()).isEqualByComparingTo("800.3");
            assertThat(entry(average, "Bo").average()).isEqualByComparingTo("800.3");
            assertThat(standings(average)).containsExactly(tuple("Al", 1), tuple("Bo", 2));
        }

        @Test
        void winRatesAreComparedUnrounded() {
            // 39 puzzles, all with Bo and Cy, the first 28 with Al. Al wins 5 of 28 (17.86%), Bo 7
            // of 39 (17.95%): both read 17.9%, Bo is ahead although Al's average is far higher.
            List<StatsRow<String>> rows = new ArrayList<>();
            for (int day = 0; day < 39; day++) {
                LocalDate date = D1.plusDays(day);
                boolean alWins = day < 5;
                boolean boWins = day >= 5 && day < 12;
                if (day < 28) {
                    rows.add(score("Al", date, alWins ? 900 : boWins ? 500 : 800));
                }
                rows.add(score("Bo", date, boWins ? 900 : 500));
                rows.add(score("Cy", date, alWins || boWins ? 600 : 900));
            }
            Stats.Leaderboard<String> winRate = board(MAPTAP, rows, Ranking.WIN_RATE);
            assertThat(entry(winRate, "Al").winPercent()).isEqualByComparingTo("17.9");
            assertThat(entry(winRate, "Bo").winPercent()).isEqualByComparingTo("17.9");
            assertThat(standings(winRate)).containsExactly(tuple("Cy", 1), tuple("Bo", 2), tuple("Al", 3));
            assertThat(standings(board(MAPTAP, rows, Ranking.AVERAGE)))
                    .containsExactly(tuple("Cy", 1), tuple("Al", 2), tuple("Bo", 3));
        }

        @Test
        void zeroWinsRankAboveNoContestedPuzzlesAndTheUnqualifiedAreNeverRanked() {
            // Day 0: Di wins once, then never plays again (1 of 8: unqualified, whatever the rate).
            // Days 1-3: Bo beats Al. Days 4-7: Cy plays alone (eligible, no win rate).
            List<StatsRow<String>> rows = new ArrayList<>();
            for (int day = 0; day < 4; day++) {
                rows.add(score("Al", D1.plusDays(day), 500));
                rows.add(score("Bo", D1.plusDays(day), 600));
            }
            rows.add(score("Di", D1, 1000));
            for (int day = 4; day < 8; day++) {
                rows.add(score("Cy", D1.plusDays(day), 999));
            }
            Stats.Leaderboard<String> winRate = board(MAPTAP, rows, Ranking.WIN_RATE);
            assertThat(winRate.minPlayed()).isEqualTo(3);
            assertThat(entry(winRate, "Al").winPercent()).isEqualByComparingTo("0.0");
            assertThat(entry(winRate, "Cy").winPercent()).isNull();
            assertThat(entry(winRate, "Di").winPercent()).isEqualByComparingTo("100.0");
            assertThat(standings(winRate))
                    .containsExactly(tuple("Bo", 1), tuple("Al", 2), tuple("Cy", 3), tuple("Di", null));
            assertThat(standings(board(MAPTAP, rows, Ranking.AVERAGE)))
                    .containsExactly(tuple("Cy", 1), tuple("Bo", 2), tuple("Al", 3), tuple("Di", null));
        }

        @Test
        void winRateKeepsItsDefinitionForSoloUnsolvedAndTiedPuzzles() {
            // 1700: Al and Bo tie in 2 (both win). 1701: both fail (not competitive). 1702: Al
            // alone (not competitive). 1703: Bo beats Al.
            List<StatsRow<String>> rows = List.of(tradle("Al", 1700, 2, 6), tradle("Bo", 1700, 2, 6),
                    tradle("Al", 1701, null, 6), tradle("Bo", 1701, null, 6), tradle("Al", 1702, 1, 6),
                    tradle("Al", 1703, 4, 6), tradle("Bo", 1703, 3, 6));
            Stats.Leaderboard<String> winRate = board(TRADLE, rows, Ranking.WIN_RATE);
            Stats.LeaderboardEntry<String> al = entry(winRate, "Al");
            Stats.LeaderboardEntry<String> bo = entry(winRate, "Bo");
            assertThat(al.wins()).isEqualTo(1);
            assertThat(al.competitivePlayed()).isEqualTo(2);
            assertThat(al.winPercent()).isEqualByComparingTo("50.0");
            assertThat(bo.wins()).isEqualTo(2);
            assertThat(bo.competitivePlayed()).isEqualTo(2);
            assertThat(bo.winPercent()).isEqualByComparingTo("100.0");
            assertThat(standings(winRate)).containsExactly(tuple("Bo", 1), tuple("Al", 2));
            // Averages: Al (2 + 7 + 1 + 4) / 4 = 3.5, Bo (2 + 7 + 3) / 3 = 4.0.
            assertThat(standings(board(TRADLE, rows, Ranking.AVERAGE))).containsExactly(tuple("Al", 1), tuple("Bo", 2));
        }

        @Test
        void theRankingParameterIsParsedStrictly() {
            assertThat(Ranking.parse(null)).isEqualTo(Ranking.AVERAGE);
            assertThat(Ranking.parse("win-rate")).isEqualTo(Ranking.WIN_RATE);
            assertThat(Ranking.parse("average")).isEqualTo(Ranking.AVERAGE);
            for (String bad : List.of("", "WIN_RATE", "Win-Rate", "winrate", " average")) {
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> Ranking.parse(bad))
                        .isInstanceOf(StatsException.class).hasMessage("The request is not valid.");
            }
        }

        @Test
        void theRankingIsWrittenAsItsCode() throws Exception {
            assertThat(JSON.writeValueAsString(Ranking.WIN_RATE)).isEqualTo("\"win-rate\"");
            assertThat(JSON.writeValueAsString(Ranking.AVERAGE)).isEqualTo("\"average\"");
        }
    }

    // --- Streaks -----------------------------------------------------------------------------

    @Nested
    class Streaks {

        @Test
        void aMissedPuzzleBreaksTheParticipationStreak() {
            List<StatsRow<String>> rows = List.of(score("Al", D1, 1), score("Al", D1.plusDays(1), 1),
                    score("Al", D1.plusDays(2), 1), score("Al", D1.plusDays(4), 1), score("Al", D1.plusDays(5), 1));
            assertThat(StatsCalculator.longestRun(rows, false)).isEqualTo(3);
            assertThat(StatsCalculator.currentRun(rows, false, D1.plusDays(5))).isEqualTo(2);
            assertThat(StatsCalculator.currentRun(rows, false, D1.plusDays(6))).isEqualTo(2); // yesterday's still counts
            assertThat(StatsCalculator.currentRun(rows, false, D1.plusDays(7))).isZero();
        }

        @Test
        void aPuzzleDatedTomorrowInNewYorkKeepsTheStreakCurrent() {
            // A Berlin MapTap, or a UTC Tradle day, can already be the next New York date.
            List<StatsRow<String>> rows = List.of(score("Al", D1, 1), score("Al", D1.plusDays(1), 1));
            assertThat(StatsCalculator.currentRun(rows, false, D1)).isEqualTo(2);
        }

        @Test
        void aFailureBreaksTheSolveStreakButNotParticipation() {
            List<StatsRow<String>> rows = List.of(tradle("Al", 1700, 3, 6), tradle("Al", 1701, 4, 6),
                    tradle("Al", 1702, null, 6), tradle("Al", 1703, 2, 6));
            LocalDate today = EPOCH.plusDays(1702);
            assertThat(StatsCalculator.longestRun(rows, false)).isEqualTo(4);
            assertThat(StatsCalculator.longestRun(rows, true)).isEqualTo(2);
            assertThat(StatsCalculator.currentRun(rows, true, today)).isEqualTo(1);
            assertThat(StatsCalculator.currentRun(rows.subList(0, 3), true, today)).isZero();
        }

        @Test
        void aNumberGameWithoutAnEpochHasNoCurrentStreak() {
            StatsRow<String> undated = new StatsRow<>(1, "Al", PuzzleId.ofNumber(5), null,
                    new ResultMetric.Attempts(true, 2, 6), JSON.createObjectNode());
            assertThat(StatsCalculator.currentRun(List.of(undated), false, D1)).isNull();
            assertThat(StatsCalculator.longestRun(List.of(undated), false)).isEqualTo(1);
        }

        @Test
        void currentStreaksUseTheWholeHistoryAndLongestUsesTheRange() {
            List<StatsRow<String>> all = new ArrayList<>();
            for (int day = 0; day < 6; day++) {
                all.add(score("Al", D1.plusDays(day), 500));
            }
            List<StatsRow<String>> range = all.subList(4, 6);
            Stats.Streak streak = entry(calculator(MAPTAP).leaderboard(range, all, D1.plusDays(5), D1.plusDays(4),
                    D1.plusDays(5)), "Al").streak();
            assertThat(streak.current()).isEqualTo(6);
            assertThat(streak.longest()).isEqualTo(2);
        }
    }

    // --- Lists, history and breakdowns -------------------------------------------------------

    @Nested
    class Breakdowns {

        @Test
        void difficultyRatesOnlyPuzzlesWithAtLeastThreeParticipants() {
            List<StatsRow<String>> rows = new ArrayList<>();
            rows.addAll(List.of(score("Al", D1, 900), score("Bo", D1, 900), score("Cy", D1, 900)));
            LocalDate hard = D1.plusDays(1);
            rows.addAll(List.of(score("Al", hard, 300), score("Bo", hard, 400), score("Cy", hard, 500)));
            LocalDate pair = D1.plusDays(2);
            rows.addAll(List.of(score("Al", pair, 100), score("Bo", pair, 100)));
            Stats.PuzzleList<String> list = calculator(MAPTAP).puzzles(rows, null, null);
            assertThat(list.puzzles()).extracting(Stats.PuzzleSummary::puzzleKey, Stats.PuzzleSummary::difficultyRated)
                    .containsExactly(tuple("2026-11-01", true), tuple("2026-11-02", true), tuple("2026-11-03", false));
            assertThat(list.hardest()).containsExactly("2026-11-02", "2026-11-01");
            assertThat(list.easiest()).containsExactly("2026-11-01", "2026-11-02");
            assertThat(list.puzzles().get(0).winners()).containsExactly("Al", "Bo", "Cy");
        }

        @Test
        void tradleDifficultyUsesTheSolveRate() {
            List<StatsRow<String>> rows = List.of(
                    tradle("Al", 1700, 2, 6), tradle("Bo", 1700, 3, 6), tradle("Cy", 1700, null, 6),
                    tradle("Al", 1701, 5, 6), tradle("Bo", 1701, null, 6), tradle("Cy", 1701, null, 6));
            Stats.PuzzleList<String> list = calculator(TRADLE).puzzles(rows, null, null);
            assertThat(list.hardest()).containsExactly("1701", "1700");
            assertThat(list.puzzles().get(0).solveRate()).isEqualByComparingTo("66.7");
        }

        @Test
        void historyHasRanksAndARollingAverage() {
            List<StatsRow<String>> rows = new ArrayList<>();
            for (int day = 0; day < 9; day++) {
                rows.add(score("Al", D1.plusDays(day), 100 * (day + 1)));
                rows.add(score("Bo", D1.plusDays(day), 450));
            }
            Stats.History<String> history = calculator(MAPTAP).history(rows, id("Al"), "Al", null, null);
            assertThat(history.points()).hasSize(9);
            assertThat(history.points().get(0)).extracting(Stats.HistoryPoint::rank, Stats.HistoryPoint::winner,
                    Stats.HistoryPoint::participants).containsExactly(2, false, 2);
            assertThat(history.points().get(8).winner()).isTrue();
            assertThat(history.points().get(1).rollingAverage()).isEqualByComparingTo("150.0");
            assertThat(history.points().get(8).rollingAverage()).isEqualByComparingTo("600.0"); // days 3-9
        }

        @Test
        void mapTapRoundsUseTheRoundScoresAndWeights() {
            List<StatsRow<String>> rows = List.of(maptap("Al", D1, 100, 90, 80, 70, 100),
                    maptap("Bo", D1, 100, 50, 60, 100, 0));
            Stats.MapTapRounds<String> rounds = calculator(MAPTAP).breakdown(rows, null, null).maptap();
            assertThat(rounds.rounds()).extracting(Stats.MapTapRound::round, Stats.MapTapRound::weight,
                    Stats.MapTapRound::perfect).containsExactly(tuple(1, 1, 2), tuple(2, 1, 0), tuple(3, 2, 0),
                    tuple(4, 3, 1), tuple(5, 3, 1));
            assertThat(rounds.rounds().get(1).average()).isEqualByComparingTo("70.0");
            assertThat(rounds.rounds().get(4).averageWeightedLoss()).isEqualByComparingTo("150.0"); // (0 + 300) / 2
            assertThat(rounds.players()).extracting(Stats.PlayerRounds::player).containsExactly("Al", "Bo");
            assertThat(rounds.players().get(1).averages().get(3)).isEqualByComparingTo("100.0");
            // Per player: perfect rounds and the average weighted loss, (100 - score) x weight.
            assertThat(rounds.players().get(0).perfect()).containsExactly(1, 0, 0, 0, 1);
            assertThat(rounds.players().get(1).perfect()).containsExactly(1, 0, 0, 1, 0);
            assertThat(rounds.players().get(0).averageWeightedLoss()).extracting(BigDecimal::toPlainString)
                    .containsExactly("0.0", "10.0", "40.0", "90.0", "0.0");
            assertThat(rounds.players().get(1).averageWeightedLoss().get(4)).isEqualByComparingTo("300.0");
        }

        @Test
        void geoHistoryCountsSymbolsAndTiersWithoutInventingValues() {
            List<StatsRow<String>> rows = List.of(
                    geohistory("Al", D1, "🟢", "great", "📜", "perfect", "🟡", "ballpark", "🔴", "off", "❓", null),
                    geohistory("Bo", D1, "🟢", "great", "🟢", "great", "🟡", "ballpark", "🔴", "off", "🔴", "off"));
            Stats.GeoHistorySymbols<String> symbols = calculator(GEOHISTORY).breakdown(rows, null, null).geohistory();
            assertThat(symbols.symbols()).extracting(Stats.Count::key, Stats.Count::count).containsExactly(
                    // Most frequent first, then by code point (U+1F534 before U+1F7E2).
                    tuple("🔴", 3), tuple("🟢", 3), tuple("🟡", 2), tuple("❓", 1), tuple("📜", 1));
            assertThat(symbols.tiers()).extracting(Stats.Count::key, Stats.Count::count).containsExactly(
                    tuple("perfect", 1), tuple("great", 3), tuple("ballpark", 2), tuple("off", 3), tuple("zero", 0),
                    tuple("unknown", 1));
            assertThat(symbols.rounds()).hasSize(5);
            assertThat(symbols.rounds().get(4).tiers()).extracting(Stats.Count::key, Stats.Count::count)
                    .contains(tuple("unknown", 1), tuple("off", 1));
        }

        @Test
        void geoHistoryCountsTiersPerPlayerPerRound() {
            List<StatsRow<String>> rows = List.of(
                    geohistory("Bo", D1, "🟢", "great", "🟢", "great", "🟡", "ballpark", "🔴", "off", "⚫", "zero"),
                    geohistory("Al", D1, "📜", "perfect", "🟢", "great", "🟡", "ballpark", "🔴", "off", "❓", null),
                    geohistory("Al", D1.plusDays(1), "🟢", "great", "🔴", "off", "🟡", "ballpark", "🔴", "off",
                            "🟢", "great"));
            Stats.GeoHistorySymbols<String> symbols = calculator(GEOHISTORY).breakdown(rows, null, null).geohistory();
            assertThat(symbols.players()).extracting(Stats.PlayerRoundSymbols::player,
                    Stats.PlayerRoundSymbols::results).containsExactly(tuple("Al", 2), tuple("Bo", 1));
            Stats.PlayerRoundSymbols<String> al = symbols.players().get(0);
            assertThat(al.rounds()).hasSize(5);
            assertThat(al.rounds().get(0).tiers()).extracting(Stats.Count::key, Stats.Count::count).containsExactly(
                    tuple("perfect", 1), tuple("great", 1), tuple("ballpark", 0), tuple("off", 0), tuple("zero", 0),
                    tuple("unknown", 0));
            assertThat(al.rounds().get(4).tiers()).extracting(Stats.Count::key, Stats.Count::count)
                    .contains(tuple("great", 1), tuple("unknown", 1));
            assertThat(al.rounds().get(4).symbols()).extracting(Stats.Count::key).containsExactly("❓", "🟢");
            // Each player's rounds sum to their results; the overall counts are unchanged.
            assertThat(symbols.players().get(1).rounds()).allSatisfy(round ->
                    assertThat(round.tiers().stream().mapToInt(Stats.Count::count).sum()).isEqualTo(1));
            assertThat(symbols.rounds().get(0).tiers()).extracting(Stats.Count::key, Stats.Count::count)
                    .contains(tuple("perfect", 1), tuple("great", 2));
        }

        @Test
        void tradleDistributionCoversTheLargestMaximumSeen() {
            List<StatsRow<String>> rows = List.of(tradle("Al", 1700, 1, 6), tradle("Bo", 1700, 8, 8),
                    tradle("Cy", 1700, null, 6));
            Stats.AttemptsStats attempts = calculator(TRADLE).breakdown(rows, null, null).attempts();
            assertThat(attempts.distribution()).extracting(Stats.Count::key).containsExactly(
                    "1", "2", "3", "4", "5", "6", "7", "8", "X");
            assertThat(attempts.firstGuessSolves()).isEqualTo(1);
            assertThat(attempts.failed()).isEqualTo(1);
            assertThat(attempts.solveStreak()).isNull();
        }

        @Test
        void anEmptyRangeHasAnEmptyBreakdown() {
            Stats.Breakdown<String> breakdown = calculator(MAPTAP).breakdown(List.of(), D1, D1);
            assertThat(breakdown.results()).isZero();
            assertThat(breakdown.maptap()).isNull();
        }
    }

    // --- Records -----------------------------------------------------------------------------

    @Nested
    class Records {

        @Test
        void bestResultsAreOrderedByValueThenMostRecent() {
            List<StatsRow<String>> rows = List.of(score("Al", D1, 900), score("Bo", D1, 950),
                    score("Al", D1.plusDays(1), 950), score("Cy", D1.plusDays(1), 700),
                    score("Bo", D1.plusDays(2), 600));
            Stats.Records<String> records = calculator(MAPTAP).records(rows, null, null, null, null);
            assertThat(records.topResults()).extracting(Stats.RecordResult::player, Stats.RecordResult::puzzleDate,
                    Stats.RecordResult::score, Stats.RecordResult::rank, Stats.RecordResult::participants,
                    Stats.RecordResult::winner).containsExactly(
                    tuple("Al", D1.plusDays(1), 950, 1, 2, true), // equal value: the more recent first
                    tuple("Bo", D1, 950, 1, 2, true),
                    tuple("Al", D1, 900, 2, 2, false),
                    tuple("Cy", D1.plusDays(1), 700, 2, 2, false),
                    tuple("Bo", D1.plusDays(2), 600, 1, 1, false)); // alone: no win
            assertThat(records.player()).isNull();
        }

        @Test
        void marginsAreOutrightWinsOnly() {
            List<StatsRow<String>> rows = List.of(score("Al", D1, 900), score("Bo", D1, 900), // tied: no margin
                    score("Al", D1.plusDays(1), 950), score("Bo", D1.plusDays(1), 700),
                    score("Bo", D1.plusDays(2), 800), score("Cy", D1.plusDays(2), 790),
                    score("Cy", D1.plusDays(3), 999)); // one participant: not competitive
            Stats.Records<String> records = calculator(MAPTAP).records(rows, null, null, null, null);
            assertThat(records.biggestMargins()).extracting(Stats.RecordMargin::winner, Stats.RecordMargin::margin,
                    Stats.RecordMargin::participants).containsExactly(tuple("Al", 250, 2), tuple("Bo", 10, 2));
        }

        @Test
        void aPlayersRecordsAreRankedAmongEveryoneFirst() {
            List<StatsRow<String>> rows = List.of(score("Al", D1, 900), score("Bo", D1, 950),
                    score("Al", D1.plusDays(1), 800), score("Bo", D1.plusDays(1), 500),
                    score("Al", D1.plusDays(2), 850), score("Cy", D1.plusDays(2), 849));
            Stats.Records<String> mine = calculator(MAPTAP).records(rows, id("Al"), "Al", D1, D1.plusDays(2));
            assertThat(mine.player()).isEqualTo("Al");
            // Al's 900 is second on its puzzle; the rank is among everyone, not among Al's results.
            assertThat(mine.topResults()).extracting(Stats.RecordResult::score, Stats.RecordResult::rank,
                    Stats.RecordResult::winner).containsExactly(tuple(900, 2, false), tuple(850, 1, true),
                    tuple(800, 1, true));
            // Only Al's outright wins, with margins against the whole field.
            assertThat(mine.biggestMargins()).extracting(Stats.RecordMargin::puzzleDate, Stats.RecordMargin::margin)
                    .containsExactly(tuple(D1.plusDays(1), 300), tuple(D1.plusDays(2), 1));
        }

        @Test
        void tradleRecordsAreSolvesAndFailuresCountAsMaxPlusOneInMargins() {
            List<StatsRow<String>> rows = List.of(tradle("Al", 1700, 2, 6), tradle("Bo", 1700, null, 6),
                    tradle("Al", 1701, null, 6), tradle("Bo", 1701, null, 6),
                    tradle("Cy", 1702, 1, 6), tradle("Al", 1702, 3, 6));
            Stats.Records<String> records = calculator(TRADLE).records(rows, null, null, null, null);
            assertThat(records.topResults()).extracting(Stats.RecordResult::player, Stats.RecordResult::attempts,
                    Stats.RecordResult::solved).containsExactly(tuple("Cy", 1, true), tuple("Al", 2, true),
                    tuple("Al", 3, true));
            assertThat(records.biggestMargins()).extracting(Stats.RecordMargin::winner, Stats.RecordMargin::margin)
                    .containsExactly(tuple("Al", 5), tuple("Cy", 2)); // 7 - 2; 3 - 1. Everyone failed #1701.
            Stats.Records<String> bo = calculator(TRADLE).records(rows, id("Bo"), "Bo", null, null);
            assertThat(bo.topResults()).isEmpty();
            assertThat(bo.biggestMargins()).isEmpty();
        }

        @Test
        void listsAreCappedAndAnEmptyRangeHasNoRecords() {
            List<StatsRow<String>> rows = new ArrayList<>();
            for (int day = 0; day < 8; day++) {
                rows.add(score("Al", D1.plusDays(day), 900 - day));
                rows.add(score("Bo", D1.plusDays(day), 800));
            }
            Stats.Records<String> records = calculator(MAPTAP).records(rows, null, null, null, null);
            assertThat(records.topResults()).hasSize(StatsCalculator.EXTREMES);
            assertThat(records.biggestMargins()).hasSize(StatsCalculator.EXTREMES);
            Stats.Records<String> empty = calculator(MAPTAP).records(List.of(), null, null, D1, D1);
            assertThat(empty.topResults()).isEmpty();
            assertThat(empty.biggestMargins()).isEmpty();
        }
    }

    // --- Participation -----------------------------------------------------------------------

    @Test
    void participationCountsResultsAndFirstAndLastDates() {
        List<StatsRow<String>> rows = List.of(score("Bo", D1.plusDays(4), 1), score("Al", D1.plusDays(2), 1),
                score("Al", D1, 1), score("Al", D1.plusDays(7), 1));
        List<StatsCalculator.Participation<String>> players = calculator(MAPTAP).participation(rows);
        assertThat(players).extracting(p -> p.game().played(), p -> p.game().firstPuzzleDate(),
                p -> p.game().lastPuzzleDate()).containsExactly(tuple(3, D1, D1.plusDays(7)),
                tuple(1, D1.plusDays(4), D1.plusDays(4)));
        assertThat(players.get(0).player()).isEqualTo("Al");
        assertThat(players.get(0).game().game()).isEqualTo("maptap");
    }

    static Stats.LeaderboardEntry<String> entry(Stats.Leaderboard<String> board, String player) {
        return board.players().stream().filter(e -> e.player().equals(player)).findFirst().orElseThrow();
    }
}
