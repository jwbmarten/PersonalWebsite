package com.jake.api.model.games;

import java.util.Objects;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * One result to upsert. {@code puzzle_key} and {@code puzzle_kind} are derived from
 * {@link #puzzle()}, so they cannot disagree with it. {@code position} is the block position
 * from this parse; it is never part of the identity. {@code details} is the game-specific JSON
 * object; its shape is validated by Phase 4a.2, not here. Treat it as read-only.
 */
public record NewGameResult(
        long messageId,
        long playerId,
        String game,
        PuzzleId puzzle,
        int position,
        ResultMetric metric,
        JsonNode details,
        String parserVersion) {

    public NewGameResult {
        Objects.requireNonNull(game, "game");
        Objects.requireNonNull(puzzle, "puzzle");
        Objects.requireNonNull(metric, "metric");
        Objects.requireNonNull(details, "details");
        Objects.requireNonNull(parserVersion, "parserVersion");
    }
}
