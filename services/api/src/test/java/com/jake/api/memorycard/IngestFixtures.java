package com.jake.api.memorycard;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Synthetic internal-API inputs. Every ID, score and time here is invented; the details match
 * the design's synthetic examples (memorycard-design.md §3, §8).
 */
final class IngestFixtures {

    static final long LEGACY_CHANNEL = 11;
    static final long SCORES_CHANNEL = 12;
    static final long ALICE = 1001;
    static final long BOB = 1002;

    /** A fixed UTC instant; tests offset from it so nothing depends on the clock. */
    static final Instant T0 = Instant.parse("2026-03-03T14:00:00Z");
    static final LocalDate DAY = LocalDate.of(2026, 3, 3);

    static final String MAPTAP_DETAILS = """
            {"rounds": [{"score": 90, "emoji": "🔥"}, {"score": 75, "emoji": "👏"},
                        {"score": 100, "emoji": "🎯"}, {"score": 88, "emoji": "🎓"},
                        {"score": 64, "emoji": "🤨"}]}""";
    static final String GEOHISTORY_DETAILS = """
            {"rounds": [{"symbol": "🟢", "tier": "great"}, {"symbol": "🟡", "tier": "ballpark"},
                        {"symbol": "📜", "tier": "perfect"}, {"symbol": "🟡", "tier": "ballpark"},
                        {"symbol": "🔴", "tier": "off"}]}""";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private IngestFixtures() {
    }

    static JsonNode json(String text) {
        try {
            return MAPPER.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }

    static IngestApi.Result mapTap(long position, LocalDate date, long score, String... warnings) {
        return new IngestApi.Result("maptap", position, new IngestApi.Puzzle(date, null), score, 1000L, null, null, null,
                json(MAPTAP_DETAILS), "maptap/1", List.of(warnings));
    }

    static IngestApi.Result geoHistory(long position, LocalDate date, long score) {
        return new IngestApi.Result("geohistory", position, new IngestApi.Puzzle(date, null), score, 1000L, null, null,
                null, json(GEOHISTORY_DETAILS), "geohistory/1", List.of());
    }

    /** A Tradle result out of 6; a failure records all 6 attempts. */
    static IngestApi.Result tradle(long position, long number, boolean solved, long attempts) {
        StringBuilder grid = new StringBuilder();
        for (int row = 1; row <= attempts; row++) {
            grid.append(row > 1 ? ", " : "").append(solved && row == attempts ? "\"🟩🟩🟩🟩🟩\"" : "\"🟩🟨⬜⬜⬜\"");
        }
        return new IngestApi.Result("tradle", position, new IngestApi.Puzzle(null, number), null, null, solved, attempts,
                6L, json("{\"grid\": [" + grid + "]}"), "tradle/1", List.of());
    }

    static IngestApi.Issue error(String game, long position, String reason) {
        return new IngestApi.Issue(game, position, "error", reason);
    }

    static IngestService.MessageInput message(long messageId, long authorId, Instant postedAt, Instant editedAt,
                                              List<IngestApi.Result> results, List<IngestApi.Issue> issues) {
        return new IngestService.MessageInput(messageId, SCORES_CHANNEL, authorId, postedAt, editedAt, results, issues);
    }

    static IngestService.MessageInput message(long messageId, long authorId, Instant postedAt,
                                              IngestApi.Result... results) {
        return message(messageId, authorId, postedAt, null, List.of(results), List.of());
    }
}
