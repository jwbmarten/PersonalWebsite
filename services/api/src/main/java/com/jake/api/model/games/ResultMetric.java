package com.jake.api.model.games;

/**
 * A result's metric: a score, or a count of attempts. A result is exactly one of the two, so a
 * mixture cannot be represented, and "absent" never needs a null: a score of 0 is
 * {@code Score(0, 1000)} and an X/6 failure is {@code Attempts(false, 6, 6)}.
 *
 * <p>Ranges are checked by the database (V4's {@code game_results_metric}) and, with reason
 * codes, by the Phase 4a.2 validators.
 */
public sealed interface ResultMetric permits ResultMetric.Score, ResultMetric.Attempts {

    record Score(int score, int maxScore) implements ResultMetric {
    }

    /** A failure ({@code solved = false}) records every attempt: {@code attempts == maxAttempts}. */
    record Attempts(boolean solved, int attempts, int maxAttempts) implements ResultMetric {
    }
}
