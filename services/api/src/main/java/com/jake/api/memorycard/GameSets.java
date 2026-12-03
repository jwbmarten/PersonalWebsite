package com.jake.api.memorycard;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import com.jake.api.model.games.GameResult;
import com.jake.api.model.games.ParseIssue;

/**
 * A message's three game sets (R8, amendment A1), from its stored results and current issues:
 * <ul>
 *   <li><b>active:</b> games with an active result (not removed, not excluded; the caller
 *       handles tombstones);</li>
 *   <li><b>confirmed:</b> games with an active result from the current revision
 *       ({@code retained_at} NULL) and no error issue. Reactions follow this set;</li>
 *   <li><b>retained:</b> games with an active result kept from an earlier revision because of an
 *       error issue: needs review.</li>
 * </ul>
 * Each set is listed in catalog order.
 */
record GameSets(List<String> active, List<String> confirmed, List<String> retained) {

    static final GameSets EMPTY = new GameSets(List.of(), List.of(), List.of());

    static GameSets of(List<GameResult> results, List<ParseIssue> issues, Comparator<String> gameOrder) {
        Set<String> errorGames = issues.stream()
                .filter(issue -> issue.severity() == ParseIssue.Severity.ERROR)
                .map(ParseIssue::game)
                .collect(Collectors.toSet());
        List<GameResult> active = results.stream()
                .filter(result -> result.removedAt() == null && result.excludedAt() == null)
                .toList();
        return new GameSets(
                games(active.stream().map(GameResult::game).toList(), gameOrder),
                games(active.stream()
                        .filter(result -> result.retainedAt() == null && !errorGames.contains(result.game()))
                        .map(GameResult::game).toList(), gameOrder),
                games(active.stream().filter(result -> result.retainedAt() != null)
                        .map(GameResult::game).toList(), gameOrder));
    }

    /** Whether the owner should look at the message: an error issue, or a retained result. */
    static boolean needsReview(GameSets sets, List<ParseIssue> issues) {
        return !sets.retained().isEmpty()
                || issues.stream().anyMatch(issue -> issue.severity() == ParseIssue.Severity.ERROR);
    }

    private static List<String> games(List<String> games, Comparator<String> gameOrder) {
        TreeSet<String> ordered = new TreeSet<>(gameOrder);
        ordered.addAll(games);
        return List.copyOf(ordered);
    }
}
