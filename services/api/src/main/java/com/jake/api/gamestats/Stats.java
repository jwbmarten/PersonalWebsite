package com.jake.api.gamestats;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * What {@link StatsCalculator} produces, and the JSON shape of the statistics endpoints. Each
 * record is generic in the player view {@code P}: the public API uses {@code {slug, name}} and
 * never anything else; internal endpoints use a view with internal identifiers. Fields that do
 * not apply to a game's metric are null and left out of the JSON.
 *
 * <p>Calendar dates are puzzle dates ({@code YYYY-MM-DD}), never shifted by a time zone.
 * Averages and percentages are rounded half-up to one decimal place.
 */
public final class Stats {

    private Stats() {
    }

    // --- One puzzle --------------------------------------------------------------------------

    /**
     * A puzzle's board. {@code competitive}: at least two participants and at least one winner
     * (a Tradle everyone failed has none). {@code winningMargin}: null unless competitive; 0
     * when first place is tied; for attempts games, guesses, with a failure counted as
     * {@code maxAttempts + 1}.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Board<P>(String game, String puzzleKey, LocalDate puzzleDate, int participants, boolean competitive,
                           Integer winningMargin, GroupStats group, List<BoardEntry<P>> entries) {
    }

    /** Competition rank (1, 1, 3); every failure ties for last. {@code details} is the validated share detail. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BoardEntry<P>(int rank, P player, boolean winner, Integer score, Integer maxScore, Boolean solved,
                                Integer attempts, Integer maxAttempts, JsonNode details) {
    }

    /**
     * Scored games: {@code average} and {@code median}. Attempts games: {@code solveRate} (a
     * percentage), {@code solvedAverage} (guesses of solvers only) and {@code adjustedAverage}
     * (failures counted as {@code maxAttempts + 1}).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GroupStats(BigDecimal average, BigDecimal median, Integer solved, Integer failed,
                             BigDecimal solveRate, BigDecimal solvedAverage, BigDecimal adjustedAverage) {
    }

    // --- Puzzle lists ------------------------------------------------------------------------

    /** {@code difficultyRated}: at least {@link StatsCalculator#DIFFICULTY_MIN_PARTICIPANTS} participants. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PuzzleSummary<P>(String puzzleKey, LocalDate puzzleDate, int participants, boolean competitive,
                                   BigDecimal average, BigDecimal solveRate, BigDecimal adjustedAverage,
                                   List<P> winners, boolean difficultyRated) {
    }

    /** {@code hardest} and {@code easiest}: puzzle keys of rated puzzles, at most five each. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PuzzleList<P>(String game, LocalDate from, LocalDate to, List<PuzzleSummary<P>> puzzles,
                                List<String> hardest, List<String> easiest) {
    }

    // --- Leaderboards ------------------------------------------------------------------------

    /**
     * The eligibility rule (D10, amendment A4; configurable since D39; a share alone since D84):
     * {@code ceil(fraction × available)} puzzles played. Built by {@link LeaderboardEligibility}.
     */
    public record EligibilityRule(BigDecimal fraction) {
        public EligibilityRule {
            if (fraction == null || fraction.signum() < 0 || fraction.compareTo(BigDecimal.ONE) > 0) {
                throw new IllegalArgumentException("eligibility needs 0 <= fraction <= 1");
            }
        }
    }

    /**
     * {@code available}: distinct puzzles in the range with at least one result of the
     * population. Eligible players are ranked first, by {@code ranking} (D125); ineligible ones
     * stay listed, unranked.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Leaderboard<P>(String game, LocalDate from, LocalDate to, int available, int minPlayed,
                                 EligibilityRule rule, Ranking ranking, List<LeaderboardEntry<P>> players) {
    }

    /**
     * {@code average}: the score, or the failure-adjusted guesses. {@code winPercent}: wins over
     * competitive puzzles played; null if none. A missed puzzle never counts against a player.
     * Both are rounded for display; ranks compare the exact values (D125).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LeaderboardEntry<P>(Integer rank, P player, boolean eligible, int played, BigDecimal average,
                                      Best best, int wins, int competitivePlayed, BigDecimal winPercent, Form form,
                                      Streak streak, AttemptsStats attempts) {
    }

    /** The personal best value (highest score, or fewest guesses when solved) and how often it was reached. */
    public record Best(int value, int count) {
    }

    /** Recent form: the mean of the last {@link StatsCalculator#FORM_RESULTS} results against the overall mean. */
    public record Form(int results, BigDecimal recent, BigDecimal overall) {
    }

    /**
     * Consecutive puzzles (dates, or numbers). {@code longest} is within the range; {@code current}
     * uses the player's whole history and is 0 unless the last puzzle is dated New York yesterday
     * or later; it is null when a number game has no epoch to date it.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Streak(Integer current, int longest) {
    }

    /** Attempts games only. {@code distribution} keys are "1" to the largest maximum seen, then "X". */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AttemptsStats(int solved, int failed, BigDecimal solveRate, BigDecimal solvedAverage,
                                int firstGuessSolves, List<Count> distribution, Streak solveStreak) {
    }

    public record Count(String key, int count) {
    }

    // --- Player history ----------------------------------------------------------------------

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record History<P>(String game, P player, LocalDate from, LocalDate to, int rollingWindow,
                             List<HistoryPoint> points) {
    }

    /** {@code rollingAverage}: the mean of this and up to six earlier results (failure-adjusted). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record HistoryPoint(String puzzleKey, LocalDate puzzleDate, Integer score, Integer maxScore, Boolean solved,
                               Integer attempts, Integer maxAttempts, int rank, int participants, boolean winner,
                               BigDecimal rollingAverage) {
    }

    // --- Round and symbol breakdowns ---------------------------------------------------------

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Breakdown<P>(String game, LocalDate from, LocalDate to, int results, MapTapRounds<P> maptap,
                               GeoHistorySymbols<P> geohistory, AttemptsStats attempts) {
    }

    /** Per-round statistics and a players × rounds heatmap of averages. */
    public record MapTapRounds<P>(List<MapTapRound> rounds, List<PlayerRounds<P>> players) {
    }

    /** {@code perfect}: rounds scored exactly 100 (never inferred from the emoji). */
    public record MapTapRound(int round, int weight, BigDecimal average, int perfect, BigDecimal averageWeightedLoss) {
    }

    /**
     * One player's rounds (1–5): the average score, rounds scored exactly 100, and the average
     * weighted points lost ({@code (100 − score) × weight}).
     */
    public record PlayerRounds<P>(P player, int results, List<BigDecimal> averages, List<Integer> perfect,
                                  List<BigDecimal> averageWeightedLoss) {
    }

    /**
     * Symbol and tier counts, overall, per round and per player per round. An unknown symbol's
     * tier is "unknown". No values are invented: the symbols carry tiers, not scores.
     */
    public record GeoHistorySymbols<P>(List<Count> symbols, List<Count> tiers, List<RoundSymbols> rounds,
                                       List<PlayerRoundSymbols<P>> players) {
    }

    /** One player's symbol and tier counts per round (1–5), over their {@code results} in the range. */
    public record PlayerRoundSymbols<P>(P player, int results, List<RoundSymbols> rounds) {
    }

    public record RoundSymbols(int round, List<Count> symbols, List<Count> tiers) {
    }

    // --- Records -----------------------------------------------------------------------------

    /**
     * The best single results and the biggest winning margins in a range. Each puzzle is ranked
     * among the whole population first; with {@code player}, the lists are then restricted to
     * that player's results (personal bests) and outright wins.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Records<P>(String game, LocalDate from, LocalDate to, P player, List<RecordResult<P>> topResults,
                             List<RecordMargin<P>> biggestMargins) {
    }

    /**
     * One result: the highest score, or the fewest guesses of a solve (failures are never
     * records). {@code rank} and {@code participants} are on that puzzle, among the population.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RecordResult<P>(P player, String puzzleKey, LocalDate puzzleDate, Integer score, Integer maxScore,
                                  Boolean solved, Integer attempts, Integer maxAttempts, int rank, int participants,
                                  boolean winner) {
    }

    /** An outright win (margin above 0) and its margin: points, or guesses with a failure as {@code max + 1}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RecordMargin<P>(String puzzleKey, LocalDate puzzleDate, P winner, int margin, int participants) {
    }

    // --- Players -----------------------------------------------------------------------------

    /** The players of the population with at least one counted result, in player order. */
    public record PlayerDirectory<P>(List<DirectoryPlayer<P>> players) {
    }

    /** A player and the games they have played, in catalog order. */
    public record DirectoryPlayer<P>(P player, List<PlayerGame> games) {
    }

    /** Dates are puzzle dates; null for a number game without an epoch. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PlayerGame(String game, int played, LocalDate firstPuzzleDate, LocalDate lastPuzzleDate) {
    }

    // --- Medals (D121) -----------------------------------------------------------------------

    /**
     * Lifetime medal counts. {@code medals}: every medal in display order ({@link Medals#ALL});
     * {@code players}: every player of the population with at least one counted result, in
     * player order, each with a count for every medal (zero included).
     */
    public record MedalTable<P>(List<MedalInfo> medals, List<PlayerMedals<P>> players) {
    }

    /**
     * A medal: {@code kind} is {@code streak} (consecutive winning days, {@code threshold} days)
     * or {@code multikill} ({@code threshold} different games won on one day). {@code achievable}
     * is false for a multikill that needs more games than there are (Overkill until a fourth game).
     */
    public record MedalInfo(String key, String name, String kind, int threshold, boolean achievable) {
    }

    /** {@code counts}: medal key to the number of times it was earned, in {@code medals} order. */
    public record PlayerMedals<P>(P player, java.util.Map<String, Integer> counts) {
    }
}
