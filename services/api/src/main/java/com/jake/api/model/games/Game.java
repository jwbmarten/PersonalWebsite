package com.jake.api.model.games;

import java.time.LocalDate;

/**
 * A {@code games} catalog row. {@code maxScore} and {@code maxAttempts} are nominal (display
 * only); {@code puzzleEpoch} and {@code epochStatus} are set together, for number games only.
 */
public record Game(
        String slug,
        String displayName,
        PuzzleKind puzzleKind,
        PrimaryMetric primaryMetric,
        boolean higherIsBetter,
        Integer maxScore,
        Integer maxAttempts,
        LocalDate puzzleEpoch,
        EpochStatus epochStatus,
        int detailsVersion,
        int sortOrder,
        boolean active) {

    public enum PrimaryMetric {
        SCORE,
        ATTEMPTS
    }

    public enum EpochStatus {
        ASSUMED,
        OBSERVED,
        CONFIRMED
    }
}
