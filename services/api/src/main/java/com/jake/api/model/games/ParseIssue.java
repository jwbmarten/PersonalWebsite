package com.jake.api.model.games;

import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One entry of {@code game_messages.parse_issues} (D23): exactly {@code {game, position,
 * severity, reason}}. A typed record has no room for Memorycard's local-only {@code detail} or
 * any other text. Whether {@code reason} is a known code is checked by the Phase 4a.2
 * validators, not here.
 */
public record ParseIssue(String game, int position, Severity severity, String reason) {

    public ParseIssue {
        Objects.requireNonNull(game, "game");
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(reason, "reason");
        if (position < 0) {
            throw new IllegalArgumentException("An issue position must not be negative");
        }
    }

    public enum Severity {
        /** A block that produced no result, or a result the server rejected. */
        @JsonProperty("error") ERROR,
        /** A warning about an accepted result, at that result's position. */
        @JsonProperty("warning") WARNING
    }
}
