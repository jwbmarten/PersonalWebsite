package com.jake.api.model.games;

/**
 * A row of {@code geohistory_rounds}: one round of a counted GeoHistory result. {@code tier} is
 * null for a symbol Memorycard does not know; it is JSON content, so it stays a string.
 */
public record GeoHistoryRound(long resultId, int roundNumber, String symbol, String tier) {
}
