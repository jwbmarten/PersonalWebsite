package com.jake.api.gamestats;

/**
 * Whose results a statistic is computed from (D7). {@link #PUBLIC} is the website: only players
 * who approved public display, removed before any calculation, so hidden players affect no rank,
 * count, average or eligibility. {@link #ALL} is Discord recaps and the owner's internal views.
 */
public enum Population {
    PUBLIC,
    ALL
}
