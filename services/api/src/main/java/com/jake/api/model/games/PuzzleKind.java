package com.jake.api.model.games;

/**
 * {@code games.puzzle_kind}. {@link #CHALLENGE} exists only so that every valid catalog row
 * maps; results of challenge games are not supported in Java yet (D21), so {@link PuzzleId} has
 * no challenge variant.
 */
public enum PuzzleKind {
    DATE,
    NUMBER,
    CHALLENGE
}
