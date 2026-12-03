package com.jake.api.model.games;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A {@code game_recaps} row (V5): the posting state of one daily recap. {@code firstClaimedAt}
 * survives takeovers, {@code sendStartedAt} is never cleared once set, and {@code messageId} is
 * the posted recap's Discord message ID. Never log it wholesale.
 */
public record GameRecap(
        LocalDate recapDate,
        long channelId,
        Status status,
        UUID claimToken,
        Instant firstClaimedAt,
        Instant claimedAt,
        Instant leasedUntil,
        int claimCount,
        Instant sendStartedAt,
        Long messageId,
        Instant completedAt) {

    public enum Status {
        CLAIMED,
        SENDING,
        POSTED,
        SKIPPED_EMPTY,
        MISSED;

        public boolean finished() {
            return this == POSTED || this == SKIPPED_EMPTY || this == MISSED;
        }
    }
}
