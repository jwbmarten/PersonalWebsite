package com.jake.api.gamestats;

import java.time.LocalDate;

import com.fasterxml.jackson.databind.JsonNode;
import com.jake.api.model.games.PuzzleId;
import com.jake.api.model.games.ResultMetric;

/**
 * One counted result (from {@code counted_game_results}) of the chosen population, with the
 * player already mapped to the view {@code P} that will be returned. {@code playerId} is the
 * internal surrogate, used only for grouping. {@code puzzleDate} is null for a number game
 * without an epoch.
 */
public record StatsRow<P>(long playerId, P player, PuzzleId puzzle, LocalDate puzzleDate, ResultMetric metric,
                          JsonNode details) {

    public boolean isAttempts() {
        return metric instanceof ResultMetric.Attempts;
    }

    /** A scored result, or a solved attempts result. */
    public boolean succeeded() {
        return !(metric instanceof ResultMetric.Attempts a) || a.solved();
    }

    /**
     * The value used in averages: the score, or for attempts the attempts when solved and
     * {@code maxAttempts + 1} for a failure (D8: X/6 counts as 7).
     */
    public int adjustedValue() {
        return switch (metric) {
            case ResultMetric.Score s -> s.score();
            case ResultMetric.Attempts a -> a.solved() ? a.attempts() : a.maxAttempts() + 1;
        };
    }

    /** The puzzle's position in time: the date's epoch day, or the puzzle number. */
    public long ordinal() {
        return switch (puzzle) {
            case PuzzleId.DatePuzzle d -> d.date().toEpochDay();
            case PuzzleId.NumberPuzzle n -> n.number();
        };
    }
}
