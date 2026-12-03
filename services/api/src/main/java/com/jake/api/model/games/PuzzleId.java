package com.jake.api.model.games;

import java.time.LocalDate;
import java.util.Objects;

/**
 * A puzzle's canonical identity: a date (MapTap, GeoHistory) or a number (Tradle).
 *
 * <p>{@link #key()} is the stored {@code puzzle_key}. It is always generated from the typed
 * value, never accepted as separate text, and matches Memorycard's {@code PuzzleRef.key}:
 * {@code YYYY-MM-DD} for dates, plain decimal for numbers. The bounds below are V4's, and they
 * are checked here because they are what keeps the key canonical.
 */
public sealed interface PuzzleId permits PuzzleId.DatePuzzle, PuzzleId.NumberPuzzle {

    int MAX_NUMBER = 999_999;

    PuzzleKind kind();

    String key();

    static PuzzleId ofDate(LocalDate date) {
        return new DatePuzzle(date);
    }

    static PuzzleId ofNumber(int number) {
        return new NumberPuzzle(number);
    }

    /** A puzzle identified by its own calendar date. Years 1-9999, so the key is always YYYY-MM-DD. */
    record DatePuzzle(LocalDate date) implements PuzzleId {
        public DatePuzzle {
            Objects.requireNonNull(date, "date");
            if (date.getYear() < 1 || date.getYear() > 9999) {
                throw new IllegalArgumentException("A puzzle date must be in the years 1-9999");
            }
        }

        @Override
        public PuzzleKind kind() {
            return PuzzleKind.DATE;
        }

        @Override
        public String key() {
            return date.toString();
        }
    }

    /** A numbered puzzle, 1-999,999. Its calendar date, if any, is derived at read time. */
    record NumberPuzzle(int number) implements PuzzleId {
        public NumberPuzzle {
            if (number < 1 || number > MAX_NUMBER) {
                throw new IllegalArgumentException("A puzzle number must be 1-" + MAX_NUMBER);
            }
        }

        @Override
        public PuzzleKind kind() {
            return PuzzleKind.NUMBER;
        }

        @Override
        public String key() {
            return Integer.toString(number);
        }
    }
}
