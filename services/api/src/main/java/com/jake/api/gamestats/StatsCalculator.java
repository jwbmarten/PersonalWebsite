package com.jake.api.gamestats;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.ToLongFunction;

import com.fasterxml.jackson.databind.JsonNode;
import com.jake.api.model.games.Game;
import com.jake.api.model.games.PuzzleId;
import com.jake.api.model.games.ResultMetric;

/**
 * Every competition statistic of design §13 (decisions D8, D10), computed from the counted
 * results of one game for an already-chosen population. Pure and deterministic: no database,
 * no clock ("today" is a parameter), explicit ordering everywhere, and half-up rounding to one
 * decimal place. The website and the Discord recaps share it, so their rules cannot drift apart.
 *
 * <p>Rules:
 * <ul>
 *   <li><b>Ranking:</b> scores by the game's direction; attempts by solved first, then fewer
 *       guesses. Every failure ties for last, whatever its maximum. Standard competition ranking
 *       (1, 1, 3). Equal entries are listed in {@code playerOrder}, then by internal player ID.</li>
 *   <li><b>Competitive puzzle:</b> at least 2 participants and a rank-1 entry that succeeded.
 *       Every rank-1 entry of a competitive puzzle is a winner.</li>
 *   <li><b>Only submitted results exist:</b> a missing result is never a failure or a loss.</li>
 *   <li><b>Leaderboards</b> rank eligible players by win rate or by average (D125, {@link Ranking}),
 *       each with the other as the tiebreaker, on exact values; equal on both share a rank.</li>
 *   <li><b>Failure-adjusted values:</b> a failure counts as that result's {@code maxAttempts + 1}
 *       (7 for X/6), so any valid maximum (1–9) is handled.</li>
 * </ul>
 *
 * @param <P> the player view returned in results (public or internal)
 */
public final class StatsCalculator<P> {

    public static final int DIFFICULTY_MIN_PARTICIPANTS = 3;
    public static final int FORM_RESULTS = 10;
    public static final int ROLLING_WINDOW = 7;
    public static final int EXTREMES = 5;

    /** MapTap's published round weights (design §3). */
    static final int[] MAPTAP_WEIGHTS = {1, 1, 2, 3, 3};
    static final int MAPTAP_ROUND_MAX = 100;
    /** GeoHistory tiers in display order; a null tier (unknown symbol) is counted as "unknown". */
    static final List<String> TIER_ORDER = List.of("perfect", "great", "ballpark", "off", "zero", "unknown");

    private static final long FAILED_KEY = 1_000;

    private final Game game;
    private final Comparator<StatsRow<P>> entryOrder;
    private final Comparator<P> playerOrder;
    private final Stats.EligibilityRule eligibility;

    /** {@code eligibility}: the configured leaderboard rule ({@link LeaderboardEligibility}). */
    public StatsCalculator(Game game, Comparator<P> playerOrder, Stats.EligibilityRule eligibility) {
        this.game = game;
        this.playerOrder = playerOrder;
        this.eligibility = eligibility;
        this.entryOrder = Comparator.<StatsRow<P>>comparingLong(this::rankKey)
                .thenComparing(StatsRow::player, playerOrder)
                .thenComparingLong(StatsRow::playerId);
    }

    // --- Ranking -----------------------------------------------------------------------------

    /** Lower is better. */
    long rankKey(StatsRow<P> row) {
        return switch (row.metric()) {
            case ResultMetric.Score s -> game.higherIsBetter() ? -s.score() : s.score();
            case ResultMetric.Attempts a -> a.solved() ? a.attempts() : FAILED_KEY;
        };
    }

    private record Ranked<P>(StatsRow<P> row, int rank, boolean winner) {
    }

    private record RankedPuzzle<P>(PuzzleId puzzle, LocalDate puzzleDate, List<Ranked<P>> entries,
                                   boolean competitive, Integer margin) {
        int participants() {
            return entries.size();
        }
    }

    private RankedPuzzle<P> rank(List<StatsRow<P>> rows) {
        List<StatsRow<P>> sorted = rows.stream().sorted(entryOrder).toList();
        int[] ranks = competitionRanks(sorted, this::rankKey);
        boolean competitive = sorted.size() >= 2 && sorted.get(0).succeeded();
        List<Ranked<P>> entries = new ArrayList<>(sorted.size());
        int firstPlace = 0;
        for (int i = 0; i < sorted.size(); i++) {
            entries.add(new Ranked<>(sorted.get(i), ranks[i], competitive && ranks[i] == 1));
            if (ranks[i] == 1) {
                firstPlace++;
            }
        }
        Integer margin = null;
        if (competitive) {
            margin = firstPlace >= 2 ? 0
                    : Math.abs(sorted.get(0).adjustedValue() - sorted.get(1).adjustedValue());
        }
        StatsRow<P> first = sorted.get(0);
        return new RankedPuzzle<>(first.puzzle(), first.puzzleDate(), entries, competitive, margin);
    }

    static <T> int[] competitionRanks(List<T> sorted, ToLongFunction<T> key) {
        int[] ranks = new int[sorted.size()];
        for (int i = 0; i < sorted.size(); i++) {
            ranks[i] = i > 0 && key.applyAsLong(sorted.get(i)) == key.applyAsLong(sorted.get(i - 1)) ? ranks[i - 1] : i + 1;
        }
        return ranks;
    }

    /** Standard competition ranks of an already sorted list: neighbours the order finds equal share a rank. */
    static <T> int[] competitionRanks(List<T> sorted, Comparator<? super T> order) {
        int[] ranks = new int[sorted.size()];
        for (int i = 0; i < sorted.size(); i++) {
            ranks[i] = i > 0 && order.compare(sorted.get(i), sorted.get(i - 1)) == 0 ? ranks[i - 1] : i + 1;
        }
        return ranks;
    }

    /** The rows grouped by puzzle, in puzzle order (date or number). */
    private List<List<StatsRow<P>>> byPuzzle(List<StatsRow<P>> rows) {
        Map<PuzzleId, List<StatsRow<P>>> groups = new LinkedHashMap<>();
        rows.stream().sorted(Comparator.comparingLong(StatsRow<P>::ordinal))
                .forEach(row -> groups.computeIfAbsent(row.puzzle(), p -> new ArrayList<>()).add(row));
        return new ArrayList<>(groups.values());
    }

    // --- Boards ------------------------------------------------------------------------------

    /** The board of one puzzle; {@code rows} must all belong to it and be non-empty. */
    public Stats.Board<P> board(List<StatsRow<P>> rows) {
        RankedPuzzle<P> ranked = rank(rows);
        List<Stats.BoardEntry<P>> entries = ranked.entries().stream().map(entry -> {
            StatsRow<P> row = entry.row();
            return switch (row.metric()) {
                case ResultMetric.Score s -> new Stats.BoardEntry<>(entry.rank(), row.player(), entry.winner(),
                        s.score(), s.maxScore(), null, null, null, row.details());
                case ResultMetric.Attempts a -> new Stats.BoardEntry<>(entry.rank(), row.player(), entry.winner(),
                        null, null, a.solved(), a.attempts(), a.maxAttempts(), row.details());
            };
        }).toList();
        return new Stats.Board<>(game.slug(), ranked.puzzle().key(), ranked.puzzleDate(), ranked.participants(),
                ranked.competitive(), ranked.margin(), groupStats(rows), entries);
    }

    /** One board per puzzle, in puzzle order. */
    public List<Stats.Board<P>> boards(List<StatsRow<P>> rows) {
        return byPuzzle(rows).stream().map(this::board).toList();
    }

    /**
     * Every win in the rows: each winner of each competitive puzzle (the boards' {@code winner}
     * flag, ties included), in puzzle order. The medals' input (D121). A puzzle without a date (a
     * number game without an epoch) has no reporting day, so its wins are left out.
     */
    public List<Medals.Win<P>> wins(List<StatsRow<P>> rows) {
        List<Medals.Win<P>> wins = new ArrayList<>();
        for (List<StatsRow<P>> puzzleRows : byPuzzle(rows)) {
            RankedPuzzle<P> ranked = rank(puzzleRows);
            if (ranked.puzzleDate() == null) {
                continue;
            }
            for (Ranked<P> entry : ranked.entries()) {
                if (entry.winner()) {
                    wins.add(new Medals.Win<>(game.slug(), ranked.puzzleDate(), entry.row().playerId(),
                            entry.row().player()));
                }
            }
        }
        return wins;
    }

    Stats.GroupStats groupStats(List<StatsRow<P>> rows) {
        if (rows.get(0).isAttempts()) {
            int solved = (int) rows.stream().filter(StatsRow::succeeded).count();
            return new Stats.GroupStats(null, null, solved, rows.size() - solved, percent(solved, rows.size()),
                    mean(rows.stream().filter(StatsRow::succeeded).mapToLong(StatsRow::adjustedValue).sum(), solved),
                    mean(sum(rows), rows.size()));
        }
        return new Stats.GroupStats(mean(sum(rows), rows.size()), median(rows), null, null, null, null, null);
    }

    // --- Puzzle lists and difficulty ---------------------------------------------------------

    public Stats.PuzzleList<P> puzzles(List<StatsRow<P>> rows, LocalDate from, LocalDate to) {
        List<Stats.PuzzleSummary<P>> summaries = new ArrayList<>();
        Map<String, Long> ordinals = new HashMap<>();
        for (List<StatsRow<P>> puzzleRows : byPuzzle(rows)) {
            RankedPuzzle<P> ranked = rank(puzzleRows);
            Stats.GroupStats group = groupStats(puzzleRows);
            List<P> winners = ranked.entries().stream().filter(Ranked::winner).map(e -> e.row().player()).toList();
            summaries.add(new Stats.PuzzleSummary<>(ranked.puzzle().key(), ranked.puzzleDate(), ranked.participants(),
                    ranked.competitive(), group.average(), group.solveRate(), group.adjustedAverage(), winners,
                    ranked.participants() >= DIFFICULTY_MIN_PARTICIPANTS));
            ordinals.put(ranked.puzzle().key(), puzzleRows.get(0).ordinal());
        }
        List<Stats.PuzzleSummary<P>> rated = summaries.stream().filter(Stats.PuzzleSummary::difficultyRated).toList();
        Comparator<Stats.PuzzleSummary<P>> byOrdinal = Comparator.comparingLong(s -> ordinals.get(s.puzzleKey()));
        Comparator<Stats.PuzzleSummary<P>> harder = harderFirst();
        List<String> hardest = rated.stream().sorted(harder.thenComparing(byOrdinal))
                .limit(EXTREMES).map(Stats.PuzzleSummary::puzzleKey).toList();
        List<String> easiest = rated.stream().sorted(harder.reversed().thenComparing(byOrdinal))
                .limit(EXTREMES).map(Stats.PuzzleSummary::puzzleKey).toList();
        return new Stats.PuzzleList<>(game.slug(), from, to, summaries, hardest, easiest);
    }

    /** Hardest first: a lower group average (scored, higher is better) or a lower solve rate, then more guesses. */
    private Comparator<Stats.PuzzleSummary<P>> harderFirst() {
        if (game.primaryMetric() == Game.PrimaryMetric.ATTEMPTS) {
            return Comparator.<Stats.PuzzleSummary<P>, BigDecimal>comparing(Stats.PuzzleSummary::solveRate)
                    .thenComparing(Stats.PuzzleSummary::adjustedAverage, Comparator.reverseOrder());
        }
        Comparator<Stats.PuzzleSummary<P>> byAverage = Comparator.comparing(Stats.PuzzleSummary::average);
        return game.higherIsBetter() ? byAverage : byAverage.reversed();
    }

    // --- Leaderboards ------------------------------------------------------------------------

    /** {@link #leaderboard(List, List, LocalDate, LocalDate, LocalDate, Ranking)} by {@link Ranking#API_DEFAULT}. */
    public Stats.Leaderboard<P> leaderboard(List<StatsRow<P>> rangeRows, List<StatsRow<P>> allRows, LocalDate today,
                                            LocalDate from, LocalDate to) {
        return leaderboard(rangeRows, allRows, today, from, to, Ranking.API_DEFAULT);
    }

    /** A leaderboard entry and the exact values behind its rounded figures, for ranking (D125). */
    private record Standing<P>(Stats.LeaderboardEntry<P> entry, long playerId, long sum) {
    }

    /**
     * Best average first, compared exactly: {@code sum / played} as a cross-multiplication, never
     * the rounded figure. Higher is better for scores, lower for Tradle's guesses.
     */
    private Comparator<Standing<P>> byAverage() {
        Comparator<Standing<P>> lowerFirst = (a, b) ->
                Long.compare(a.sum() * b.entry().played(), b.sum() * a.entry().played());
        return game.higherIsBetter() ? lowerFirst.reversed() : lowerFirst;
    }

    /**
     * Highest win percentage first, compared exactly ({@code wins / competitivePlayed}); a player
     * without a competitive puzzle has no win percentage and comes after everyone with one.
     */
    private static <P> Comparator<Standing<P>> byWinRate() {
        return (a, b) -> {
            int aPlayed = a.entry().competitivePlayed();
            int bPlayed = b.entry().competitivePlayed();
            if (aPlayed == 0 || bPlayed == 0) {
                return Boolean.compare(aPlayed == 0, bPlayed == 0);
            }
            return Long.compare((long) b.entry().wins() * aPlayed, (long) a.entry().wins() * bPlayed);
        };
    }

    /** The official order of a ranking method: its metric, then the other as the tiebreaker. */
    private Comparator<Standing<P>> official(Ranking ranking) {
        return switch (ranking) {
            case WIN_RATE -> StatsCalculator.<P>byWinRate().thenComparing(byAverage());
            case AVERAGE -> byAverage().thenComparing(byWinRate());
        };
    }

    /**
     * @param rangeRows the population's results in the range
     * @param allRows   the population's results of all time, for current streaks
     * @param today     today in the reporting zone
     * @param ranking   how eligible players are ranked (D125); eligibility is the same for both
     */
    public Stats.Leaderboard<P> leaderboard(List<StatsRow<P>> rangeRows, List<StatsRow<P>> allRows, LocalDate today,
                                            LocalDate from, LocalDate to, Ranking ranking) {
        Map<Long, Integer> wins = new HashMap<>();
        Map<Long, Integer> competitivePlayed = new HashMap<>();
        List<List<StatsRow<P>>> puzzles = byPuzzle(rangeRows);
        for (List<StatsRow<P>> puzzleRows : puzzles) {
            RankedPuzzle<P> ranked = rank(puzzleRows);
            if (ranked.competitive()) {
                for (Ranked<P> entry : ranked.entries()) {
                    competitivePlayed.merge(entry.row().playerId(), 1, Integer::sum);
                    if (entry.winner()) {
                        wins.merge(entry.row().playerId(), 1, Integer::sum);
                    }
                }
            }
        }
        int available = puzzles.size();
        int minPlayed = minPlayed(available, eligibility);
        Map<Long, List<StatsRow<P>>> allByPlayer = byPlayer(allRows);

        List<Standing<P>> eligible = new ArrayList<>();
        List<Standing<P>> ineligible = new ArrayList<>();
        for (Map.Entry<Long, List<StatsRow<P>>> player : byPlayer(rangeRows).entrySet()) {
            List<StatsRow<P>> rows = player.getValue();
            long playerId = player.getKey();
            List<StatsRow<P>> history = allByPlayer.getOrDefault(playerId, rows);
            int played = rows.size();
            int competitive = competitivePlayed.getOrDefault(playerId, 0);
            int won = wins.getOrDefault(playerId, 0);
            List<StatsRow<P>> recent = rows.subList(Math.max(0, played - FORM_RESULTS), played);
            Stats.Streak streak = new Stats.Streak(currentRun(history, false, today), longestRun(rows, false));
            Stats.AttemptsStats attempts = rows.get(0).isAttempts()
                    ? attemptsStats(rows, new Stats.Streak(currentRun(history, true, today), longestRun(rows, true)))
                    : null;
            Stats.LeaderboardEntry<P> entry = new Stats.LeaderboardEntry<>(null, rows.get(0).player(),
                    played >= minPlayed, played, mean(sum(rows), played), best(rows), won, competitive,
                    competitive == 0 ? null : percent(won, competitive),
                    new Stats.Form(recent.size(), mean(sum(recent), recent.size()), mean(sum(rows), played)),
                    streak, attempts);
            (entry.eligible() ? eligible : ineligible).add(new Standing<>(entry, playerId, sum(rows)));
        }

        // The ranking method's order on exact values (D125): players equal on both metrics share a
        // rank (1, 1, 3) and are listed in player order, then by internal ID.
        Comparator<Standing<P>> official = official(ranking);
        Comparator<Standing<P>> byPlayer = Comparator.<Standing<P>, P>comparing(s -> s.entry().player(), playerOrder)
                .thenComparingLong(Standing::playerId);
        eligible.sort(official.thenComparing(byPlayer));
        int[] ranks = competitionRanks(eligible, official);
        // The unranked: most played first, then in the same method's order.
        ineligible.sort(Comparator.<Standing<P>>comparingInt(s -> s.entry().played()).reversed()
                .thenComparing(official).thenComparing(byPlayer));

        List<Stats.LeaderboardEntry<P>> players = new ArrayList<>(eligible.size() + ineligible.size());
        for (int i = 0; i < eligible.size(); i++) {
            Stats.LeaderboardEntry<P> e = eligible.get(i).entry();
            players.add(new Stats.LeaderboardEntry<>(ranks[i], e.player(), true, e.played(), e.average(), e.best(),
                    e.wins(), e.competitivePlayed(), e.winPercent(), e.form(), e.streak(), e.attempts()));
        }
        ineligible.forEach(s -> players.add(s.entry()));
        return new Stats.Leaderboard<>(game.slug(), from, to, available, minPlayed, eligibility, ranking, players);
    }

    /** {@code ceil(fraction × available)} (D10, D84); never more than {@code available}, since the fraction is at most 1. */
    static int minPlayed(int available, Stats.EligibilityRule rule) {
        return rule.fraction().multiply(BigDecimal.valueOf(available)).setScale(0, RoundingMode.CEILING).intValueExact();
    }

    /** Players' rows in puzzle order, grouped by internal player ID (ordered by ID for determinism). */
    private Map<Long, List<StatsRow<P>>> byPlayer(List<StatsRow<P>> rows) {
        Map<Long, List<StatsRow<P>>> players = new TreeMap<>();
        rows.stream().sorted(Comparator.comparingLong(StatsRow<P>::ordinal))
                .forEach(row -> players.computeIfAbsent(row.playerId(), id -> new ArrayList<>()).add(row));
        return players;
    }

    private static <P> Stats.Best best(List<StatsRow<P>> rows) {
        if (rows.get(0).isAttempts()) {
            int fewest = Integer.MAX_VALUE;
            int count = 0;
            for (StatsRow<P> row : rows) {
                if (row.succeeded()) {
                    int attempts = row.adjustedValue();
                    if (attempts < fewest) {
                        fewest = attempts;
                        count = 0;
                    }
                    if (attempts == fewest) {
                        count++;
                    }
                }
            }
            return count == 0 ? null : new Stats.Best(fewest, count);
        }
        int highest = rows.stream().mapToInt(StatsRow::adjustedValue).max().orElseThrow();
        return new Stats.Best(highest, (int) rows.stream().filter(r -> r.adjustedValue() == highest).count());
    }

    // --- Streaks -----------------------------------------------------------------------------

    /**
     * The longest run of consecutive puzzles in {@code rows} (puzzle order). With
     * {@code solvedOnly}, a failure breaks the run as a missed puzzle does.
     */
    static <P> int longestRun(List<StatsRow<P>> rows, boolean solvedOnly) {
        int best = 0;
        int run = 0;
        long previous = Long.MIN_VALUE;
        for (StatsRow<P> row : rows) {
            if (solvedOnly && !row.succeeded()) {
                run = 0;
            } else {
                run = run > 0 && row.ordinal() == previous + 1 ? run + 1 : 1;
                best = Math.max(best, run);
            }
            previous = row.ordinal();
        }
        return best;
    }

    /**
     * The run that ends at the player's last puzzle, if it is still current: the last puzzle is
     * dated New York yesterday or later (a Berlin MapTap or a UTC Tradle day can already be
     * "tomorrow"). Null when the last puzzle has no date (a number game without an epoch).
     */
    static <P> Integer currentRun(List<StatsRow<P>> rows, boolean solvedOnly, LocalDate today) {
        StatsRow<P> last = rows.get(rows.size() - 1);
        if (last.puzzleDate() == null) {
            return null;
        }
        if (last.puzzleDate().isBefore(today.minusDays(1))) {
            return 0;
        }
        int run = 0;
        long previous = Long.MIN_VALUE;
        for (StatsRow<P> row : rows) {
            if (solvedOnly && !row.succeeded()) {
                run = 0;
            } else {
                run = run > 0 && row.ordinal() == previous + 1 ? run + 1 : 1;
            }
            previous = row.ordinal();
        }
        return run;
    }

    // --- Attempts games ----------------------------------------------------------------------

    static <P> Stats.AttemptsStats attemptsStats(List<StatsRow<P>> rows, Stats.Streak solveStreak) {
        int maxSeen = 0;
        int solved = 0;
        int firstGuess = 0;
        long solvedGuesses = 0;
        Map<Integer, Integer> byAttempts = new HashMap<>();
        for (StatsRow<P> row : rows) {
            ResultMetric.Attempts a = (ResultMetric.Attempts) row.metric();
            maxSeen = Math.max(maxSeen, a.maxAttempts());
            if (a.solved()) {
                solved++;
                solvedGuesses += a.attempts();
                byAttempts.merge(a.attempts(), 1, Integer::sum);
                if (a.attempts() == 1) {
                    firstGuess++;
                }
            }
        }
        List<Stats.Count> distribution = new ArrayList<>(maxSeen + 1);
        for (int attempts = 1; attempts <= maxSeen; attempts++) {
            distribution.add(new Stats.Count(Integer.toString(attempts), byAttempts.getOrDefault(attempts, 0)));
        }
        int failed = rows.size() - solved;
        distribution.add(new Stats.Count("X", failed));
        return new Stats.AttemptsStats(solved, failed, percent(solved, rows.size()), mean(solvedGuesses, solved),
                firstGuess, distribution, solveStreak);
    }

    // --- Player history ----------------------------------------------------------------------

    /** One player's results in the range, with their rank on each puzzle among the population. */
    public Stats.History<P> history(List<StatsRow<P>> rangeRows, long playerId, P player, LocalDate from, LocalDate to) {
        List<Stats.HistoryPoint> points = new ArrayList<>();
        List<Integer> values = new ArrayList<>();
        for (List<StatsRow<P>> puzzleRows : byPuzzle(rangeRows)) {
            RankedPuzzle<P> ranked = rank(puzzleRows);
            for (Ranked<P> entry : ranked.entries()) {
                if (entry.row().playerId() != playerId) {
                    continue;
                }
                StatsRow<P> row = entry.row();
                values.add(row.adjustedValue());
                List<Integer> window = values.subList(Math.max(0, values.size() - ROLLING_WINDOW), values.size());
                BigDecimal rolling = mean(window.stream().mapToLong(Integer::longValue).sum(), window.size());
                points.add(switch (row.metric()) {
                    case ResultMetric.Score s -> new Stats.HistoryPoint(row.puzzle().key(), row.puzzleDate(), s.score(),
                            s.maxScore(), null, null, null, entry.rank(), ranked.participants(), entry.winner(), rolling);
                    case ResultMetric.Attempts a -> new Stats.HistoryPoint(row.puzzle().key(), row.puzzleDate(), null,
                            null, a.solved(), a.attempts(), a.maxAttempts(), entry.rank(), ranked.participants(),
                            entry.winner(), rolling);
                });
            }
        }
        return new Stats.History<>(game.slug(), player, from, to, ROLLING_WINDOW, points);
    }

    // --- Round and symbol breakdowns ---------------------------------------------------------

    public Stats.Breakdown<P> breakdown(List<StatsRow<P>> rows, LocalDate from, LocalDate to) {
        Stats.MapTapRounds<P> maptap = null;
        Stats.GeoHistorySymbols<P> geohistory = null;
        Stats.AttemptsStats attempts = null;
        if (!rows.isEmpty()) {
            if ("maptap".equals(game.slug())) {
                maptap = mapTapRounds(rows);
            } else if ("geohistory".equals(game.slug())) {
                geohistory = geoHistorySymbols(rows);
            }
            if (rows.get(0).isAttempts()) {
                attempts = attemptsStats(rows, null);
            }
        }
        return new Stats.Breakdown<>(game.slug(), from, to, rows.size(), maptap, geohistory, attempts);
    }

    private Stats.MapTapRounds<P> mapTapRounds(List<StatsRow<P>> rows) {
        int rounds = MAPTAP_WEIGHTS.length;
        long[] sums = new long[rounds];
        long[] losses = new long[rounds];
        int[] perfect = new int[rounds];
        int[] counts = new int[rounds];
        for (StatsRow<P> row : rows) {
            int[] scores = roundScores(row.details());
            for (int i = 0; i < rounds && i < scores.length; i++) {
                sums[i] += scores[i];
                losses[i] += (long) (MAPTAP_ROUND_MAX - scores[i]) * MAPTAP_WEIGHTS[i];
                counts[i]++;
                if (scores[i] == MAPTAP_ROUND_MAX) {
                    perfect[i]++;
                }
            }
        }
        List<Stats.MapTapRound> perRound = new ArrayList<>(rounds);
        for (int i = 0; i < rounds; i++) {
            perRound.add(new Stats.MapTapRound(i + 1, MAPTAP_WEIGHTS[i], mean(sums[i], counts[i]), perfect[i],
                    mean(losses[i], counts[i])));
        }
        List<Stats.PlayerRounds<P>> players = new ArrayList<>();
        for (List<StatsRow<P>> playerRows : byPlayer(rows).values()) {
            long[] playerSums = new long[rounds];
            long[] playerLosses = new long[rounds];
            int[] playerPerfect = new int[rounds];
            int[] playerCounts = new int[rounds];
            for (StatsRow<P> row : playerRows) {
                int[] scores = roundScores(row.details());
                for (int i = 0; i < rounds && i < scores.length; i++) {
                    playerSums[i] += scores[i];
                    playerLosses[i] += (long) (MAPTAP_ROUND_MAX - scores[i]) * MAPTAP_WEIGHTS[i];
                    playerCounts[i]++;
                    if (scores[i] == MAPTAP_ROUND_MAX) {
                        playerPerfect[i]++;
                    }
                }
            }
            List<BigDecimal> averages = new ArrayList<>(rounds);
            List<Integer> perfectRounds = new ArrayList<>(rounds);
            List<BigDecimal> weightedLoss = new ArrayList<>(rounds);
            for (int i = 0; i < rounds; i++) {
                averages.add(mean(playerSums[i], playerCounts[i]));
                perfectRounds.add(playerPerfect[i]);
                weightedLoss.add(mean(playerLosses[i], playerCounts[i]));
            }
            players.add(new Stats.PlayerRounds<>(playerRows.get(0).player(), playerRows.size(), averages,
                    perfectRounds, weightedLoss));
        }
        players.sort(Comparator.comparing(Stats.PlayerRounds::player, playerOrder));
        return new Stats.MapTapRounds<>(perRound, players);
    }

    private static int[] roundScores(JsonNode details) {
        JsonNode rounds = details.path("rounds");
        int[] scores = new int[rounds.size()];
        for (int i = 0; i < scores.length; i++) {
            scores[i] = rounds.get(i).path("score").asInt();
        }
        return scores;
    }

    private Stats.GeoHistorySymbols<P> geoHistorySymbols(List<StatsRow<P>> rows) {
        SymbolTally all = SymbolTally.of(rows);
        List<Stats.PlayerRoundSymbols<P>> players = new ArrayList<>();
        for (List<StatsRow<P>> playerRows : byPlayer(rows).values()) {
            players.add(new Stats.PlayerRoundSymbols<>(playerRows.get(0).player(), playerRows.size(),
                    SymbolTally.of(playerRows).perRound()));
        }
        players.sort(Comparator.comparing(Stats.PlayerRoundSymbols::player, playerOrder));
        return new Stats.GeoHistorySymbols<>(symbolCounts(all.symbols), tierCounts(all.tiers), all.perRound(),
                players);
    }

    /** GeoHistory symbol and tier counts, overall and per round, for some rows. */
    private record SymbolTally(Map<String, Integer> symbols, Map<String, Integer> tiers,
                               List<Map<String, Integer>> roundSymbols, List<Map<String, Integer>> roundTiers) {

        static SymbolTally of(List<? extends StatsRow<?>> rows) {
            SymbolTally tally = new SymbolTally(new HashMap<>(), new HashMap<>(), new ArrayList<>(), new ArrayList<>());
            for (StatsRow<?> row : rows) {
                JsonNode rounds = row.details().path("rounds");
                for (int i = 0; i < rounds.size(); i++) {
                    while (tally.roundSymbols.size() <= i) {
                        tally.roundSymbols.add(new HashMap<>());
                        tally.roundTiers.add(new HashMap<>());
                    }
                    JsonNode round = rounds.get(i);
                    String symbol = round.path("symbol").asText();
                    JsonNode tierNode = round.path("tier");
                    String tier = tierNode.isTextual() ? tierNode.asText() : "unknown";
                    tally.symbols.merge(symbol, 1, Integer::sum);
                    tally.tiers.merge(tier, 1, Integer::sum);
                    tally.roundSymbols.get(i).merge(symbol, 1, Integer::sum);
                    tally.roundTiers.get(i).merge(tier, 1, Integer::sum);
                }
            }
            return tally;
        }

        List<Stats.RoundSymbols> perRound() {
            List<Stats.RoundSymbols> perRound = new ArrayList<>();
            for (int i = 0; i < roundSymbols.size(); i++) {
                perRound.add(new Stats.RoundSymbols(i + 1, symbolCounts(roundSymbols.get(i)),
                        tierCounts(roundTiers.get(i))));
            }
            return perRound;
        }
    }

    /** Most frequent first, then by symbol. */
    private static List<Stats.Count> symbolCounts(Map<String, Integer> counts) {
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .map(e -> new Stats.Count(e.getKey(), e.getValue())).toList();
    }

    /** Every tier in display order, including zero counts, so the shape is stable. */
    private static List<Stats.Count> tierCounts(Map<String, Integer> counts) {
        return TIER_ORDER.stream().map(tier -> new Stats.Count(tier, counts.getOrDefault(tier, 0))).toList();
    }

    // --- Records -----------------------------------------------------------------------------

    /**
     * The best {@link #EXTREMES} single results and the {@link #EXTREMES} biggest outright winning
     * margins. Every puzzle is ranked among all of {@code rows} (the whole population) before
     * {@code playerId}, if given, restricts the lists to that player's results and wins, so a
     * player's records carry the same ranks and margins as the public boards.
     *
     * <p>Best results: the ranking value (highest score, or fewest guesses of a solve; failures
     * are never records), then the most recent puzzle, then player order. Margins: larger first,
     * then the most recent puzzle. A tied first place (margin 0) is not a margin record.
     */
    public Stats.Records<P> records(List<StatsRow<P>> rows, Long playerId, P player, LocalDate from, LocalDate to) {
        record Placed<P>(Ranked<P> entry, int participants) {
        }
        List<Placed<P>> results = new ArrayList<>();
        List<RankedPuzzle<P>> wins = new ArrayList<>();
        for (List<StatsRow<P>> puzzleRows : byPuzzle(rows)) {
            RankedPuzzle<P> ranked = rank(puzzleRows);
            for (Ranked<P> entry : ranked.entries()) {
                if (entry.row().succeeded() && (playerId == null || entry.row().playerId() == playerId)) {
                    results.add(new Placed<>(entry, ranked.participants()));
                }
            }
            if (ranked.competitive() && ranked.margin() > 0
                    && (playerId == null || ranked.entries().get(0).row().playerId() == playerId)) {
                wins.add(ranked);
            }
        }
        Comparator<Placed<P>> best = Comparator.<Placed<P>>comparingLong(p -> rankKey(p.entry().row()))
                .thenComparing(Comparator.<Placed<P>>comparingLong(p -> p.entry().row().ordinal()).reversed())
                .thenComparing(p -> p.entry().row().player(), playerOrder)
                .thenComparingLong(p -> p.entry().row().playerId());
        List<Stats.RecordResult<P>> topResults = results.stream().sorted(best).limit(EXTREMES).map(placed -> {
            Ranked<P> entry = placed.entry();
            StatsRow<P> row = entry.row();
            int count = placed.participants();
            return switch (row.metric()) {
                case ResultMetric.Score s -> new Stats.RecordResult<>(row.player(), row.puzzle().key(),
                        row.puzzleDate(), s.score(), s.maxScore(), null, null, null, entry.rank(), count, entry.winner());
                case ResultMetric.Attempts a -> new Stats.RecordResult<>(row.player(), row.puzzle().key(),
                        row.puzzleDate(), null, null, a.solved(), a.attempts(), a.maxAttempts(), entry.rank(), count,
                        entry.winner());
            };
        }).toList();
        List<Stats.RecordMargin<P>> biggestMargins = wins.stream()
                .sorted(Comparator.<RankedPuzzle<P>>comparingInt(RankedPuzzle::margin).reversed()
                        .thenComparing(Comparator.<RankedPuzzle<P>>comparingLong(
                                p -> p.entries().get(0).row().ordinal()).reversed()))
                .limit(EXTREMES)
                .map(p -> new Stats.RecordMargin<>(p.puzzle().key(), p.puzzleDate(), p.entries().get(0).row().player(),
                        p.margin(), p.participants()))
                .toList();
        return new Stats.Records<>(game.slug(), from, to, player, topResults, biggestMargins);
    }

    // --- Participation -----------------------------------------------------------------------

    /** One player's participation in this game (for the player directory). */
    public record Participation<P>(long playerId, P player, Stats.PlayerGame game) {
    }

    /** Per player (ordered by internal ID): results played and the first and last puzzle dates. */
    public List<Participation<P>> participation(List<StatsRow<P>> rows) {
        List<Participation<P>> players = new ArrayList<>();
        for (Map.Entry<Long, List<StatsRow<P>>> entry : byPlayer(rows).entrySet()) {
            List<StatsRow<P>> playerRows = entry.getValue();
            StatsRow<P> first = playerRows.get(0);
            StatsRow<P> last = playerRows.get(playerRows.size() - 1);
            players.add(new Participation<>(entry.getKey(), first.player(),
                    new Stats.PlayerGame(game.slug(), playerRows.size(), first.puzzleDate(), last.puzzleDate())));
        }
        return players;
    }

    // --- Arithmetic --------------------------------------------------------------------------

    private static <P> long sum(List<StatsRow<P>> rows) {
        return rows.stream().mapToLong(StatsRow::adjustedValue).sum();
    }

    /** The mean, half-up to one decimal; null for no values. */
    static BigDecimal mean(long sum, long count) {
        return count == 0 ? null
                : BigDecimal.valueOf(sum).divide(BigDecimal.valueOf(count), 1, RoundingMode.HALF_UP);
    }

    /** A percentage, half-up to one decimal; null for an empty whole. */
    static BigDecimal percent(long part, long whole) {
        return whole == 0 ? null
                : BigDecimal.valueOf(part * 100).divide(BigDecimal.valueOf(whole), 1, RoundingMode.HALF_UP);
    }

    private static <P> BigDecimal median(List<StatsRow<P>> rows) {
        int[] values = rows.stream().mapToInt(StatsRow::adjustedValue).sorted().toArray();
        int middle = values.length / 2;
        return values.length % 2 == 1 ? BigDecimal.valueOf(values[middle]).setScale(1)
                : mean((long) values[middle - 1] + values[middle], 2);
    }
}
