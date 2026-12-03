package com.jake.api.model.games;

/** A row of {@code maptap_rounds}: one round of a counted MapTap result. Rounds are numbered from 1. */
public record MapTapRound(long resultId, int roundNumber, int score, String emoji) {
}
