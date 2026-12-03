package com.jake.api.memorycard;

import java.util.Set;
import java.util.regex.Pattern;

/**
 * The reason codes the internal API accepts and produces (D23). Only codes ever cross the API:
 * never Memorycard's local-only {@code detail}, raw text or commentary.
 *
 * <p>The parser codes must match the codes Memorycard's parsers can emit. Both repositories
 * carry the same synthetic contract fixture ({@code reason-codes.json}), and each side's tests
 * compare their lists with it; Memorycard also checks {@code GET /internal/memorycard/games}
 * at startup.
 */
public final class ReasonCodes {

    /** A block with a header that produced no result: a malformed share, or a parser crash. */
    public static final Set<String> PARSER_ERRORS = Set.of(
            "round_count", "round_score_range", "missing_final_score", "final_score_range",
            "score_line", "score_exceeds_max", "attempts_exceed_max",
            "grid_row_count", "grid_row_width", "grid_symbol", "solved_row_not_green", "early_all_green_row",
            "invalid_date", "puzzle_date_out_of_window",
            "parser_exception");

    /** A remark about a result that was still accepted. */
    public static final Set<String> PARSER_WARNINGS = Set.of(
            "weighted_sum_mismatch", "tier_bounds_mismatch", "unknown_round_symbol",
            "puzzle_number_unexpected", "duplicate_in_message");

    /** A result the server refused. Stored as an error issue, so R4 keeps earlier results. */
    public static final Set<String> REJECTIONS = Set.of(
            "unknown_game", "game_inactive", "invalid_puzzle", "puzzle_number_out_of_range",
            "puzzle_date_in_future", "metric_mismatch", "score_out_of_range", "attempts_out_of_range",
            "invalid_parser_version", "invalid_details");

    /** The format of every code, including processing-failure codes (V4's check). */
    public static final Pattern CODE = Pattern.compile("[a-z][a-z0-9_]{0,63}");

    /** A game slug (V4's {@code games_slug_format}). */
    public static final Pattern SLUG = Pattern.compile("[a-z][a-z0-9_]{0,31}");

    private ReasonCodes() {
    }
}
