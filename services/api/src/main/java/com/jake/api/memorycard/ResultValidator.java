package com.jake.api.memorycard;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.jake.api.model.games.Game;
import com.jake.api.model.games.PuzzleId;
import com.jake.api.model.games.PuzzleKind;
import com.jake.api.model.games.ResultMetric;

/**
 * Validates one incoming result against the catalog and its game's {@code details} shape
 * (D24: V4's checks are basic safeguards only). Every problem is a rejection with a reason code
 * from {@link ReasonCodes#REJECTIONS}, never an exception or a database error. A rejection is an
 * error issue for its game, so R4 keeps the message's earlier results for that game.
 *
 * <p>Pure: no database, no clock. The caller has already checked the message-level contract
 * (positions, warning codes, slug format).
 */
public final class ResultValidator {

    /** A result that may be stored, with its typed identity and metric. */
    public record ValidResult(String game, PuzzleId puzzle, int position, ResultMetric metric, JsonNode details,
                              String parserVersion, List<String> warnings) {
    }

    public sealed interface Verdict permits Accepted, Rejected {
    }

    public record Accepted(ValidResult result) implements Verdict {
    }

    public record Rejected(String reason) implements Verdict {
    }

    static final int MAX_ATTEMPTS_LIMIT = 9;
    static final int ROUNDS = 5;
    static final int MAX_ROUND_SCORE = 100;
    static final int TRADLE_ROW_WIDTH = 5;
    static final int MAX_SYMBOL_CODE_POINTS = 16;
    /** Compact JSON; V4 allows 4,096 bytes of PostgreSQL's more spacious jsonb text, so keep a margin. */
    static final int MAX_DETAILS_BYTES = 3_072;

    static final Set<String> GEOHISTORY_TIERS = Set.of("perfect", "great", "ballpark", "off", "zero");
    /** 🟩 🟨 ⬜ ⬛, compared without U+FE0F. */
    static final Set<Integer> TRADLE_SQUARES = Set.of(0x1F7E9, 0x1F7E8, 0x2B1C, 0x2B1B);

    private static final Pattern PARSER_VERSION = Pattern.compile("([a-z][a-z0-9_]{0,31})/[0-9]{1,6}");

    private ResultValidator() {
    }

    /**
     * @param game the catalog entry for {@code result.game()}, or null if there is none
     * @param postedAt the message's posting time, the reference for "not in the future"
     */
    public static Verdict validate(IngestApi.Result result, Game game, Instant postedAt) {
        if (game == null) {
            return new Rejected("unknown_game");
        }
        if (!game.active()) {
            return new Rejected("game_inactive");
        }
        IngestApi.Puzzle puzzle = result.puzzle();
        PuzzleId puzzleId;
        if (game.puzzleKind() == PuzzleKind.DATE && puzzle.date() != null && puzzle.number() == null) {
            LocalDate date = puzzle.date();
            if (date.getYear() < 1 || date.getYear() > 9999) {
                return new Rejected("invalid_puzzle");
            }
            if (date.isAfter(LocalDate.ofInstant(postedAt, ZoneOffset.UTC).plusDays(1))) {
                return new Rejected("puzzle_date_in_future");
            }
            puzzleId = PuzzleId.ofDate(date);
        } else if (game.puzzleKind() == PuzzleKind.NUMBER && puzzle.number() != null && puzzle.date() == null) {
            if (puzzle.number() < 1 || puzzle.number() > PuzzleId.MAX_NUMBER) {
                return new Rejected("puzzle_number_out_of_range");
            }
            puzzleId = PuzzleId.ofNumber(puzzle.number().intValue());
        } else {
            return new Rejected("invalid_puzzle");
        }

        ResultMetric metric;
        if (game.primaryMetric() == Game.PrimaryMetric.SCORE) {
            if (result.score() == null || result.maxScore() == null
                    || result.solved() != null || result.attempts() != null || result.maxAttempts() != null) {
                return new Rejected("metric_mismatch");
            }
            if (result.maxScore() < 1 || result.maxScore() > Integer.MAX_VALUE
                    || result.score() < 0 || result.score() > result.maxScore()) {
                return new Rejected("score_out_of_range");
            }
            metric = new ResultMetric.Score(result.score().intValue(), result.maxScore().intValue());
        } else {
            if (result.solved() == null || result.attempts() == null || result.maxAttempts() == null
                    || result.score() != null || result.maxScore() != null) {
                return new Rejected("metric_mismatch");
            }
            long maxAttempts = result.maxAttempts();
            long attempts = result.attempts();
            if (maxAttempts < 1 || maxAttempts > MAX_ATTEMPTS_LIMIT || attempts < 1 || attempts > maxAttempts
                    || (!result.solved() && attempts != maxAttempts)) {
                return new Rejected("attempts_out_of_range");
            }
            metric = new ResultMetric.Attempts(result.solved(), (int) attempts, (int) maxAttempts);
        }

        var version = PARSER_VERSION.matcher(result.parserVersion());
        if (!version.matches() || !version.group(1).equals(game.slug())) {
            return new Rejected("invalid_parser_version");
        }

        if (!validDetails(game.slug(), result.details(), metric)) {
            return new Rejected("invalid_details");
        }
        return new Accepted(new ValidResult(game.slug(), puzzleId, result.position().intValue(), metric,
                result.details(), result.parserVersion(), List.copyOf(result.warnings())));
    }

    // --- details (v1 shapes, memorycard-design.md §6) ----------------------------------------

    static boolean validDetails(String slug, JsonNode details, ResultMetric metric) {
        if (details == null || !details.isObject()
                || details.toString().getBytes(StandardCharsets.UTF_8).length > MAX_DETAILS_BYTES) {
            return false;
        }
        return switch (slug) {
            case "maptap" -> rounds(details, round -> hasExactly(round, "score", "emoji")
                    && round.get("score").isIntegralNumber() && round.get("score").canConvertToInt()
                    && round.get("score").intValue() >= 0 && round.get("score").intValue() <= MAX_ROUND_SCORE
                    && round.get("emoji").isTextual() && isEmojiToken(round.get("emoji").textValue()));
            case "geohistory" -> rounds(details, round -> hasExactly(round, "symbol", "tier")
                    && round.get("symbol").isTextual() && isEmojiToken(round.get("symbol").textValue())
                    && (round.get("tier").isNull()
                        || (round.get("tier").isTextual() && GEOHISTORY_TIERS.contains(round.get("tier").textValue()))));
            case "tradle" -> metric instanceof ResultMetric.Attempts attempts && tradleGrid(details, attempts.attempts());
            default -> false; // a catalog game without a validator is never stored unchecked
        };
    }

    private interface RoundCheck {
        boolean valid(JsonNode round);
    }

    /** {@code {"rounds": [five objects]}} and nothing else. */
    private static boolean rounds(JsonNode details, RoundCheck check) {
        if (!hasExactly(details, "rounds") || !details.get("rounds").isArray() || details.get("rounds").size() != ROUNDS) {
            return false;
        }
        for (JsonNode round : details.get("rounds")) {
            if (!round.isObject() || !check.valid(round)) {
                return false;
            }
        }
        return true;
    }

    /** {@code {"grid": [one row per attempt]}}, each row exactly five squares. */
    private static boolean tradleGrid(JsonNode details, int attempts) {
        if (!hasExactly(details, "grid") || !details.get("grid").isArray() || details.get("grid").size() != attempts) {
            return false;
        }
        for (JsonNode row : details.get("grid")) {
            if (!row.isTextual()) {
                return false;
            }
            int[] squares = row.textValue().codePoints().filter(cp -> cp != 0xFE0F).toArray();
            if (squares.length != TRADLE_ROW_WIDTH) {
                return false;
            }
            for (int square : squares) {
                if (!TRADLE_SQUARES.contains(square)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean hasExactly(JsonNode node, String... names) {
        if (node.size() != names.length) {
            return false;
        }
        for (String name : names) {
            if (!node.has(name)) {
                return false;
            }
        }
        return true;
    }

    /**
     * One emoji as the parsers store it, and nothing that could carry text: at most
     * {@value #MAX_SYMBOL_CODE_POINTS} code points, no letters, digits, whitespace or control
     * characters, and no ASCII except a keycap's base ({@code 1️⃣}). It must contain at least one
     * code point that is not merely a modifier, joiner or variation selector. Code points this
     * JVM doesn't know yet (newer emoji) are allowed; they can't be letters it recognizes.
     */
    static boolean isEmojiToken(String text) {
        int[] cps = text.codePoints().toArray();
        if (cps.length < 1 || cps.length > MAX_SYMBOL_CODE_POINTS) {
            return false;
        }
        boolean visible = false;
        for (int i = 0; i < cps.length; i++) {
            int cp = cps[i];
            if (cp < 0x80) {
                if (!isKeycap(cps, i)) {
                    return false;
                }
                visible = true;
                continue;
            }
            int type = Character.getType(cp);
            if (Character.isLetterOrDigit(cp) || Character.isWhitespace(cp) || Character.isSpaceChar(cp)
                    || type == Character.CONTROL || type == Character.PRIVATE_USE || type == Character.SURROGATE) {
                return false;
            }
            if (type != Character.NON_SPACING_MARK && type != Character.ENCLOSING_MARK
                    && type != Character.FORMAT && type != Character.MODIFIER_SYMBOL) {
                visible = true;
            }
        }
        return visible;
    }

    /** {@code [0-9#*]}, an optional U+FE0F, then U+20E3 COMBINING ENCLOSING KEYCAP. */
    private static boolean isKeycap(int[] cps, int i) {
        int base = cps[i];
        if (!((base >= '0' && base <= '9') || base == '#' || base == '*')) {
            return false;
        }
        int next = i + 1;
        if (next < cps.length && cps[next] == 0xFE0F) {
            next++;
        }
        return next < cps.length && cps[next] == 0x20E3;
    }
}
