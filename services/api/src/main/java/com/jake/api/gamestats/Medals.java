package com.jake.api.gamestats;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Medals (D120, D121): the one implementation of the rules, shared by the Discord recap (population
 * ALL) and the website's Medal Chest (population PUBLIC). Pure and deterministic: no database and
 * no clock. Its input is {@link StatsCalculator#wins}, the same winner flags as every board, so no
 * ranking is done here.
 *
 * <ul>
 *   <li><b>Win:</b> a rank-1 entry of a competitive puzzle (two or more participants and a rank-1
 *       result that succeeded). Tied winners each get a full win; a solo result and a puzzle
 *       nobody solved have no winner.</li>
 *   <li><b>Day:</b> the puzzle date, the America/New_York reporting date that recaps and boards
 *       use (Tradle's comes from its epoch).</li>
 *   <li><b>Multikill:</b> the number of different games a player won on one day; only the highest
 *       tier reached is awarded (Double Kill 2, Triple Kill 3, Overkill 4 or more).</li>
 *   <li><b>Killing spree:</b> consecutive days with at least one win. Several wins on one day
 *       count once, and a day without a win ends the streak. A spree medal is awarded only on the
 *       day the streak reaches its exact milestone (3, 5, 7, 10, 15, 20 since D123), so a streak
 *       of 4 earns nothing new. The streak goes on past Invincible (20) without resetting: a
 *       streak of 40 has earned each of the six once, and only a new streak earns them again.</li>
 *   <li>A player can earn a multikill and a spree medal on the same day.</li>
 *   <li><b>Eligibility (D122):</b> only wins dated {@link #ELIGIBLE_FROM} or later count, so
 *       nothing is awarded retroactively and everyone starts level. A streak cannot reach back
 *       before that date: the earliest Killing Spree is its third day, 2026-12-10. Results before
 *       it still count everywhere else (boards, personal bests, game streaks).</li>
 * </ul>
 */
public final class Medals {

    private Medals() {
    }

    public enum Kind {
        STREAK,
        MULTIKILL;

        /** The JSON code: {@code streak} or {@code multikill}. */
        public String code() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * The first puzzle date (America/New_York, inclusive) whose wins earn medals (D122): the one
     * cutoff for the Discord recap and the public Medal Chest alike. Permanent; never move it.
     */
    public static final LocalDate ELIGIBLE_FROM = LocalDate.of(2026, 12, 8);

    /** A medal: its key (also the Discord emoji's name), display name, kind and threshold. */
    public record Medal(String key, String name, Kind kind, int threshold) {

        /**
         * Whether the medal can be earned with {@code games} games: every spree can; a multikill
         * needs at least as many games as its threshold (Overkill waits for a fourth game).
         */
        public boolean achievable(int games) {
            return kind == Kind.STREAK || threshold <= games;
        }
    }

    /** Every medal in display order: sprees by length, then multikills by size. */
    public static final List<Medal> ALL = List.of(
            new Medal("killing_spree", "Killing Spree", Kind.STREAK, 3),
            new Medal("killing_frenzy", "Killing Frenzy", Kind.STREAK, 5),
            new Medal("running_riot", "Running Riot", Kind.STREAK, 7),
            new Medal("rampage", "Rampage", Kind.STREAK, 10),
            new Medal("untouchable", "Untouchable", Kind.STREAK, 15),
            new Medal("invincible", "Invincible", Kind.STREAK, 20),
            new Medal("double_kill", "Double Kill", Kind.MULTIKILL, 2),
            new Medal("triple_kill", "Triple Kill", Kind.MULTIKILL, 3),
            new Medal("overkill", "Overkill", Kind.MULTIKILL, 4));

    /** One win: a player won {@code game}'s puzzle dated {@code date}. */
    public record Win<P>(String game, LocalDate date, long playerId, P player) {
    }

    /**
     * A medal earned on {@code date}. {@code value} is the number of games won that day
     * (multikill) or the streak's length in days (spree).
     */
    public record Award(LocalDate date, long playerId, Medal medal, int value) {
    }

    /** The highest multikill reached by winning {@code games} different games on one day. */
    static Optional<Medal> multikill(int games) {
        return ALL.stream().filter(m -> m.kind() == Kind.MULTIKILL && games >= m.threshold())
                .max(Comparator.comparingInt(Medal::threshold));
    }

    /** The spree medal whose exact milestone is {@code days}, if any. */
    static Optional<Medal> spree(int days) {
        return ALL.stream().filter(m -> m.kind() == Kind.STREAK && m.threshold() == days).findFirst();
    }

    /**
     * Every medal the wins earn from {@link #ELIGIBLE_FROM}: by date, then internal player ID, a
     * multikill before a spree. Wins in any order; the same win given twice counts once.
     */
    public static <P> List<Award> awards(List<Win<P>> wins) {
        return awards(wins, ELIGIBLE_FROM);
    }

    /**
     * {@link #awards(List)} as if medals counted from {@code eligibleFrom}: wins dated earlier are
     * ignored, so no streak reaches back past it. Production always uses {@link #ELIGIBLE_FROM};
     * another date is only for the synthetic dev preview, whose league predates the cutoff.
     */
    public static <P> List<Award> awards(List<Win<P>> wins, LocalDate eligibleFrom) {
        Map<Long, TreeMap<LocalDate, Set<String>>> days = new TreeMap<>();
        for (Win<P> win : wins) {
            if (win.date().isBefore(eligibleFrom)) {
                continue;
            }
            days.computeIfAbsent(win.playerId(), id -> new TreeMap<>())
                    .computeIfAbsent(win.date(), d -> new TreeSet<>()).add(win.game());
        }
        List<Award> awards = new ArrayList<>();
        days.forEach((playerId, byDate) -> {
            LocalDate previous = null;
            int streak = 0;
            for (Map.Entry<LocalDate, Set<String>> day : byDate.entrySet()) {
                LocalDate date = day.getKey();
                streak = previous != null && previous.plusDays(1).equals(date) ? streak + 1 : 1;
                previous = date;
                int games = day.getValue().size();
                multikill(games).ifPresent(m -> awards.add(new Award(date, playerId, m, games)));
                int length = streak;
                spree(length).ifPresent(m -> awards.add(new Award(date, playerId, m, length)));
            }
        });
        awards.sort(Comparator.comparing(Award::date).thenComparingLong(Award::playerId)
                .thenComparing(a -> a.medal().kind() == Kind.MULTIKILL ? 0 : 1));
        return awards;
    }

    /**
     * Lifetime counts: for each player of {@code players} (in that order), how many times each
     * medal of {@link #ALL} was earned, every medal present (zero included).
     */
    public static <P> List<Stats.PlayerMedals<P>> counts(Map<Long, P> players, List<Award> awards) {
        Map<Long, Map<String, Integer>> counts = new HashMap<>();
        for (Award award : awards) {
            counts.computeIfAbsent(award.playerId(), id -> new HashMap<>())
                    .merge(award.medal().key(), 1, Integer::sum);
        }
        List<Stats.PlayerMedals<P>> table = new ArrayList<>(players.size());
        players.forEach((playerId, player) -> {
            Map<String, Integer> mine = counts.getOrDefault(playerId, Map.of());
            Map<String, Integer> row = new LinkedHashMap<>();
            for (Medal medal : ALL) {
                row.put(medal.key(), mine.getOrDefault(medal.key(), 0));
            }
            table.add(new Stats.PlayerMedals<>(player, row));
        });
        return table;
    }
}
