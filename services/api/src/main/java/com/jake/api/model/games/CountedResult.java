package com.jake.api.model.games;

import java.time.LocalDate;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * A row of the internal {@code counted_game_results} view: the counted submission for one
 * (game, player, puzzle). Not a public API response, and not filtered by visibility.
 *
 * <p>{@code puzzleDate} is the puzzle's calendar date. For date games it is the identity's own
 * date; for number games it is derived from the catalog epoch, separate from the identity, and
 * null when the game has no epoch.
 */
public record CountedResult(
        long resultId,
        long messageId,
        long playerId,
        String game,
        PuzzleId puzzle,
        LocalDate puzzleDate,
        ResultMetric metric,
        JsonNode details) {
}
