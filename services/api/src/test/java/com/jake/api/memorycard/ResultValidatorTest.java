package com.jake.api.memorycard;

import static com.jake.api.memorycard.IngestFixtures.geoHistory;
import static com.jake.api.memorycard.IngestFixtures.json;
import static com.jake.api.memorycard.IngestFixtures.mapTap;
import static com.jake.api.memorycard.IngestFixtures.tradle;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.jake.api.model.games.Game;
import com.jake.api.model.games.PuzzleId;
import com.jake.api.model.games.PuzzleKind;
import com.jake.api.model.games.ResultMetric;

/** Per-game validation: every problem is a reason code, never an exception. Synthetic values only. */
class ResultValidatorTest {

    static final Game MAPTAP = new Game("maptap", "MapTap", PuzzleKind.DATE, Game.PrimaryMetric.SCORE, true, 1000,
            null, null, null, 1, 1, true);
    static final Game GEOHISTORY = new Game("geohistory", "GeoHistory", PuzzleKind.DATE, Game.PrimaryMetric.SCORE,
            true, 1000, null, null, null, 1, 2, true);
    static final Game TRADLE = new Game("tradle", "Tradle", PuzzleKind.NUMBER, Game.PrimaryMetric.ATTEMPTS, false,
            null, 6, LocalDate.of(2022, 3, 7), Game.EpochStatus.OBSERVED, 1, 3, true);

    static final Instant POSTED = Instant.parse("2026-03-03T23:30:00Z");
    static final LocalDate DAY = LocalDate.of(2026, 3, 3);

    private static String verdict(IngestApi.Result result, Game game) {
        return switch (ResultValidator.validate(result, game, POSTED)) {
            case ResultValidator.Accepted accepted -> "accepted";
            case ResultValidator.Rejected(String reason) -> reason;
        };
    }

    @Test
    void validResultsOfEachGameAreAcceptedWithTypedIdentityAndMetric() {
        var accepted = (ResultValidator.Accepted) ResultValidator.validate(mapTap(0, DAY, 821), MAPTAP, POSTED);
        assertThat(accepted.result().puzzle()).isEqualTo(PuzzleId.ofDate(DAY));
        assertThat(accepted.result().metric()).isEqualTo(new ResultMetric.Score(821, 1000));

        assertThat(verdict(geoHistory(1, DAY, 742), GEOHISTORY)).isEqualTo("accepted");

        var failed = (ResultValidator.Accepted) ResultValidator.validate(tradle(2, 1727, false, 6), TRADLE, POSTED);
        assertThat(failed.result().metric()).isEqualTo(new ResultMetric.Attempts(false, 6, 6));
        assertThat(verdict(tradle(2, 1727, true, 1), TRADLE)).isEqualTo("accepted");
    }

    @Test
    void catalogAndIdentityProblemsAreReasonCodes() {
        assertThat(verdict(mapTap(0, DAY, 821), null)).isEqualTo("unknown_game");
        Game inactive = new Game("maptap", "MapTap", PuzzleKind.DATE, Game.PrimaryMetric.SCORE, true, 1000, null,
                null, null, 1, 1, false);
        assertThat(verdict(mapTap(0, DAY, 821), inactive)).isEqualTo("game_inactive");

        // A Tradle #0 (the parser contract is > 0) and a number past V4's six digits.
        assertThat(verdict(tradle(0, 0, true, 3), TRADLE)).isEqualTo("puzzle_number_out_of_range");
        assertThat(verdict(tradle(0, 1_000_000, true, 3), TRADLE)).isEqualTo("puzzle_number_out_of_range");
        // The wrong kind of identity for the game, or both kinds at once.
        assertThat(verdict(mapTap(0, DAY, 821), TRADLE)).isEqualTo("invalid_puzzle");
        assertThat(verdict(withPuzzle(mapTap(0, DAY, 821), new IngestApi.Puzzle(DAY, 5L)), MAPTAP))
                .isEqualTo("invalid_puzzle");

        // Up to utc_date(posted_at) + 1 is allowed (Berlin after midnight); later is the future.
        assertThat(verdict(mapTap(0, DAY.plusDays(1), 821), MAPTAP)).isEqualTo("accepted");
        assertThat(verdict(mapTap(0, DAY.plusDays(2), 821), MAPTAP)).isEqualTo("puzzle_date_in_future");
    }

    @Test
    void metricsFollowTheCatalogAndV4Ranges() {
        IngestApi.Result mapTap = mapTap(0, DAY, 821);
        assertThat(verdict(withMetric(mapTap, 1001L, 1000L, null, null, null), MAPTAP)).isEqualTo("score_out_of_range");
        assertThat(verdict(withMetric(mapTap, -1L, 1000L, null, null, null), MAPTAP)).isEqualTo("score_out_of_range");
        assertThat(verdict(withMetric(mapTap, 5L, 0L, null, null, null), MAPTAP)).isEqualTo("score_out_of_range");
        // Larger than INTEGER: a reason code, not a database error.
        assertThat(verdict(withMetric(mapTap, 5L, 3_000_000_000L, null, null, null), MAPTAP)).isEqualTo("score_out_of_range");
        assertThat(verdict(withMetric(mapTap, 821L, 1000L, true, 1L, 6L), MAPTAP)).isEqualTo("metric_mismatch");
        assertThat(verdict(withMetric(mapTap, null, null, true, 3L, 6L), MAPTAP)).isEqualTo("metric_mismatch");

        IngestApi.Result tradle = tradle(0, 1727, true, 3);
        assertThat(verdict(withMetric(tradle, 3L, 6L, null, null, null), TRADLE)).isEqualTo("metric_mismatch");
        assertThat(verdict(withMetric(tradle, null, null, true, 3L, 10L), TRADLE)).isEqualTo("attempts_out_of_range");
        assertThat(verdict(withMetric(tradle, null, null, true, 7L, 6L), TRADLE)).isEqualTo("attempts_out_of_range");
        // A failure records every attempt.
        assertThat(verdict(withMetric(tradle, null, null, false, 3L, 6L), TRADLE)).isEqualTo("attempts_out_of_range");
    }

    @Test
    void theParserVersionMustBelongToTheGame() {
        assertThat(verdict(withVersion(mapTap(0, DAY, 821), "tradle/1"), MAPTAP)).isEqualTo("invalid_parser_version");
        assertThat(verdict(withVersion(mapTap(0, DAY, 821), "maptap"), MAPTAP)).isEqualTo("invalid_parser_version");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // wrong round count, extra keys, out-of-range or fractional scores, text where an emoji goes
            "{\"rounds\": [{\"score\": 90, \"emoji\": \"🔥\"}]}",
            "{\"rounds\": [R, R, R, R, R], \"comment\": \"nice\"}",
            "{\"rounds\": [R, R, R, R, {\"score\": 90, \"emoji\": \"🔥\", \"detail\": \"x\"}]}",
            "{\"rounds\": [R, R, R, R, {\"score\": 101, \"emoji\": \"🔥\"}]}",
            "{\"rounds\": [R, R, R, R, {\"score\": 9.5, \"emoji\": \"🔥\"}]}",
            "{\"rounds\": [R, R, R, R, {\"score\": \"90\", \"emoji\": \"🔥\"}]}",
            "{\"rounds\": [R, R, R, R, {\"score\": 90, \"emoji\": \"great job\"}]}",
            "{\"rounds\": [R, R, R, R, {\"score\": 90, \"emoji\": \"🔥a\"}]}",
            "{\"rounds\": [R, R, R, R, {\"score\": 90, \"emoji\": \"\"}]}",
            "{\"rounds\": [R, R, R, R, {\"score\": 90, \"emoji\": \"🔥 🔥\"}]}",
            "{\"rounds\": [R, R, R, R, {\"score\": 90, \"emoji\": \"️\"}]}",
            "{\"rounds\": [R, R, R, R, {\"score\": 90, \"emoji\": \"🔥🔥🔥🔥🔥🔥🔥🔥🔥🔥🔥🔥🔥🔥🔥🔥🔥\"}]}",
            "[]"})
    void malformedMapTapDetailsAreRejected(String details) {
        String round = "{\"score\": 90, \"emoji\": \"🔥\"}";
        assertThat(verdict(withDetails(mapTap(0, DAY, 821), details.replace("R", round)), MAPTAP))
                .isEqualTo("invalid_details");
    }

    @Test
    void mapTapEmojiMayBeAnySingleEmojiIncludingSequencesAndKeycaps() {
        for (String emoji : List.of("🔥", "🗺️", "👍🏽", "👨‍👩‍👧", "🇩🇪", "1️⃣", "#⃣", "‼️")) {
            String details = "{\"rounds\": [" + ("{\"score\": 90, \"emoji\": \"" + emoji + "\"}, ").repeat(4)
                    + "{\"score\": 90, \"emoji\": \"" + emoji + "\"}]}";
            assertThat(verdict(withDetails(mapTap(0, DAY, 450), details), MAPTAP)).as(emoji).isEqualTo("accepted");
        }
        assertThat(ResultValidator.isEmojiToken("1")).isFalse();
        assertThat(ResultValidator.isEmojiToken("12⃣")).isFalse();
        assertThat(ResultValidator.isEmojiToken("é")).isFalse();
    }

    @Test
    void geoHistoryTiersAreKnownOrNull() {
        String unknownSymbol = "{\"rounds\": [{\"symbol\": \"🟣\", \"tier\": null}, {\"symbol\": \"🟢\", \"tier\": \"great\"},"
                + " {\"symbol\": \"📜\", \"tier\": \"perfect\"}, {\"symbol\": \"⚫\", \"tier\": \"zero\"},"
                + " {\"symbol\": \"🔴\", \"tier\": \"off\"}]}";
        assertThat(verdict(withDetails(geoHistory(0, DAY, 500), unknownSymbol), GEOHISTORY)).isEqualTo("accepted");
        String badTier = unknownSymbol.replace("\"tier\": null", "\"tier\": \"amazing\"");
        assertThat(verdict(withDetails(geoHistory(0, DAY, 500), badTier), GEOHISTORY)).isEqualTo("invalid_details");
        String missingTier = unknownSymbol.replace(", \"tier\": null", "");
        assertThat(verdict(withDetails(geoHistory(0, DAY, 500), missingTier), GEOHISTORY)).isEqualTo("invalid_details");
    }

    @Test
    void tradleGridsHaveOneRowPerAttemptOfFiveSquares() {
        assertThat(verdict(withDetails(tradle(0, 1727, true, 2), "{\"grid\": [\"🟩🟨⬜⬜⬜\"]}"), TRADLE))
                .isEqualTo("invalid_details");
        assertThat(verdict(withDetails(tradle(0, 1727, true, 1), "{\"grid\": [\"🟩🟩🟩🟩\"]}"), TRADLE))
                .isEqualTo("invalid_details");
        assertThat(verdict(withDetails(tradle(0, 1727, true, 1), "{\"grid\": [\"🟩🟩🟩🟩🟦\"]}"), TRADLE))
                .isEqualTo("invalid_details");
        assertThat(verdict(withDetails(tradle(0, 1727, true, 1), "{\"grid\": [\"🟩🟩 yes\"]}"), TRADLE))
                .isEqualTo("invalid_details");
        // U+FE0F after a square is how some clients send ⬜; it is ignored when counting.
        assertThat(verdict(withDetails(tradle(0, 1727, true, 1), "{\"grid\": [\"🟩️🟩🟩⬛️⬜️\"]}"), TRADLE))
                .isEqualTo("accepted");
    }

    @Test
    void oversizedDetailsAreRejected() {
        String big = "{\"rounds\": [" + "{\"score\": 90, \"emoji\": \"🔥\"}, ".repeat(4)
                + "{\"score\": 90, \"emoji\": \"🔥\", \"pad\": \"" + "x".repeat(4000) + "\"}]}";
        assertThat(verdict(withDetails(mapTap(0, DAY, 450), big), MAPTAP)).isEqualTo("invalid_details");
    }

    // --- builders ----------------------------------------------------------------------------

    private static IngestApi.Result withPuzzle(IngestApi.Result r, IngestApi.Puzzle puzzle) {
        return new IngestApi.Result(r.game(), r.position(), puzzle, r.score(), r.maxScore(), r.solved(), r.attempts(),
                r.maxAttempts(), r.details(), r.parserVersion(), r.warnings());
    }

    private static IngestApi.Result withMetric(IngestApi.Result r, Long score, Long maxScore, Boolean solved,
                                               Long attempts, Long maxAttempts) {
        return new IngestApi.Result(r.game(), r.position(), r.puzzle(), score, maxScore, solved, attempts, maxAttempts,
                r.details(), r.parserVersion(), r.warnings());
    }

    private static IngestApi.Result withVersion(IngestApi.Result r, String version) {
        return new IngestApi.Result(r.game(), r.position(), r.puzzle(), r.score(), r.maxScore(), r.solved(),
                r.attempts(), r.maxAttempts(), r.details(), version, r.warnings());
    }

    private static IngestApi.Result withDetails(IngestApi.Result r, String details) {
        return new IngestApi.Result(r.game(), r.position(), r.puzzle(), r.score(), r.maxScore(), r.solved(),
                r.attempts(), r.maxAttempts(), json(details), r.parserVersion(), r.warnings());
    }
}
