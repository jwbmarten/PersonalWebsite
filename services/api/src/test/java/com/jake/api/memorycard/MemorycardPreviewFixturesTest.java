package com.jake.api.memorycard;

import static com.jake.api.memorycard.IngestFixtures.message;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The dashboard's development preview data (Milestone 3), recorded from the real public API.
 *
 * <p>A deterministic, entirely synthetic league (invented players, seeded random results that
 * follow each game's real rules) is ingested into the disposable Testcontainers database, never
 * pwDEV. Every public request the dashboard makes during normal navigation is then answered by
 * the real controller, statistics and population filter, and recorded as
 * {@code client/src/lib/memorycard/preview/fixtures.json}: a map from request path (without
 * {@code /api}) to response body. So the preview needs no statistics logic of its own, and the
 * fixtures double as a public-API contract check: by default this test regenerates them and
 * fails if the committed file differs. Run with {@code -Dmemorycard.preview.write=true} to
 * rewrite the file after an intended API change.
 *
 * <p>The league includes one hidden player who plays well every day; the fixtures prove that they
 * change nothing public. "Today" is fixed at {@link #TODAY} in America/New_York.
 */
class MemorycardPreviewFixturesTest extends MemorycardDatabaseTest {

    static final Path FIXTURES = Path.of("../../client/src/lib/memorycard/preview/fixtures.json");
    /** The string the client's build guard looks for: it must never reach a production bundle. */
    static final String MARKER = "MEMORYCARD-SYNTHETIC-PREVIEW";
    static final LocalDate TODAY = LocalDate.of(2026, 12, 3);
    static final LocalDate FIRST = LocalDate.of(2026, 9, 20);
    /** The date stepper may go a week before the first results: those days are recorded as empty. */
    static final LocalDate STEPPER_START = FIRST.minusDays(7);
    static final LocalDate EPOCH = LocalDate.of(2022, 3, 7);
    static final List<String> GAMES = List.of("maptap", "geohistory", "tradle");
    static final int[] WEIGHTS = {1, 1, 2, 3, 3};
    static final Pattern SNOWFLAKE = Pattern.compile("\\d{17,}");

    /** An invented player and how they play. {@code slug} null means hidden (no public display). */
    record Persona(long id, String name, String slug, double attendance, int mapMean, int mapSpread, int geoMean,
                   int geoSpread, double tradleSkill, double tradleShare, LocalDate joined) {
    }

    static final List<Persona> PERSONAS = List.of(
            new Persona(512_345_678_901_234_501L, "Falcon", "falcon", 0.93, 84, 10, 70, 18, 0.85, 0.9, FIRST),
            new Persona(512_345_678_901_234_502L, "Otter", "otter", 0.88, 78, 7, 75, 11, 0.75, 0.9, FIRST),
            new Persona(512_345_678_901_234_503L, "Comet", "comet", 0.82, 74, 18, 66, 24, 0.70, 0.85, FIRST),
            new Persona(512_345_678_901_234_504L, "Juniper", "juniper", 0.85, 69, 12, 84, 10, 0.60, 0.5, FIRST),
            new Persona(512_345_678_901_234_505L, "Pixel", "pixel", 0.22, 66, 15, 60, 20, 0.55, 0.8, FIRST),
            new Persona(512_345_678_901_234_506L, "Maple", "maple", 0.95, 72, 12, 70, 15, 0.80, 0.9,
                    LocalDate.of(2026, 11, 26)),
            new Persona(512_345_678_901_234_599L, null, null, 0.92, 95, 3, 95, 4, 0.98, 1.0, FIRST));

    static final LocalDate EMPTY_DAY = LocalDate.of(2026, 10, 12);
    static final LocalDate SOLO_GEOHISTORY = LocalDate.of(2026, 10, 5);
    static final LocalDate UNKNOWN_SYMBOL = LocalDate.of(2026, 11, 9);
    static final LocalDate TRADLE_ALL_FAILED = LocalDate.of(2026, 11, 14);
    static final LocalDate MAPTAP_TIE = LocalDate.of(2026, 11, 20);
    static final LocalDate NO_TRADLE = LocalDate.of(2026, 11, 28);
    /** Otter has played every game every day since then: the longest current streak. */
    static final LocalDate OTTER_EVERY_DAY = LocalDate.of(2026, 10, 24);
    static final LocalDate FALCON_MISSES = LocalDate.of(2026, 12, 1);

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired com.jake.api.gamestats.GameStatsService stats;

    final Random random = new Random(20_261_203L);
    long nextMessage = 712_345_678_901_000_000L;

    @Test
    void theCommittedPreviewFixturesMatchTheApi() throws Exception {
        clock.set(TODAY.atTime(17, 30).toInstant(ZoneOffset.UTC)); // 12:30 in New York
        seedLeague();

        ObjectNode fixtures = mapper.createObjectNode();
        ObjectNode meta = fixtures.putObject("_meta");
        meta.put("marker", MARKER);
        meta.put("synthetic", true);
        meta.put("today", TODAY.toString());
        meta.put("generatedBy", getClass().getSimpleName());
        for (String path : requests()) {
            String body = mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse()
                    .getContentAsString(StandardCharsets.UTF_8);
            assertThat(SNOWFLAKE.matcher(body).find()).as(path + " has no identifiers").isFalse();
            fixtures.set(path, mapper.readTree(body));
        }
        // D125: the dashboard always names a ranking. A client that names none (the dashboard
        // before D125, the owner's tools) still gets exactly the average ranking.
        for (String game : GAMES) {
            for (String preset : presets()) {
                String unnamed = mvc.perform(get("/games/" + game + "/leaderboard" + preset)).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
                assertThat(mapper.readTree(unnamed)).as(game + preset)
                        .isEqualTo(fixtures.get(leaderboard(game, preset, "average")));
            }
        }
        // Medals count from 2026-12-08 (D122) and the whole league is older, so the endpoint
        // rightly reports none. The preview still needs earned medals to review the Medal Chest:
        // it records them as if eligibility began on the league's first day. The rest of the
        // table (medals, achievability, players) is the endpoint's own.
        JsonNode medals = fixtures.get("/games/medals");
        assertThat(medals.get("players")).isNotEmpty().allSatisfy(player -> assertThat(player.get("counts")
                .properties()).allSatisfy(count -> assertThat(count.getValue().asInt()).isZero()));
        JsonNode preview = mapper.valueToTree(stats.publicMedals(FIRST));
        assertThat(preview.get("medals")).isEqualTo(medals.get("medals"));
        assertThat(preview.get("players").findValues("player")).isEqualTo(medals.get("players").findValues("player"));
        fixtures.set("/games/medals", preview);
        // The hidden player plays (and would win) nearly every day, yet is nowhere in public.
        assertThat(fixtures.toString()).doesNotContain("512345678901234599");

        String text = render(fixtures);
        if (Boolean.getBoolean("memorycard.preview.write")) {
            Files.createDirectories(FIXTURES.getParent());
            Files.writeString(FIXTURES, text, StandardCharsets.UTF_8);
            return;
        }
        assertThat(FIXTURES).as("Committed preview fixtures; generate them with -Dmemorycard.preview.write=true")
                .exists();
        JsonNode committed = mapper.readTree(Files.readString(FIXTURES, StandardCharsets.UTF_8));
        assertThat(committed).as("The preview fixtures no longer match the API: regenerate them with "
                + "-Dmemorycard.preview.write=true and review the diff").isEqualTo(fixtures);
    }

    // --- The requests the dashboard makes (keep in step with client/src/lib/memorycard) -------

    /** Every request of normal navigation: see {@code previewRequests} in the client's tests. */
    static Set<String> requests() {
        Set<String> paths = new LinkedHashSet<>();
        paths.add("/games");
        paths.add("/games/players");
        paths.add("/games/medals"); // every profile's Medal Chest (D121)
        List<String> presets = presets();
        for (LocalDate day = STEPPER_START; !day.isAfter(TODAY); day = day.plusDays(1)) {
            // Overview: the day's boards (the scoreboard and both round heatmaps), its Tradle
            // breakdown (a one-day range), and the performance chart's 10 or 30 days ending on the
            // selected day.
            paths.add("/games/daily?date=" + day);
            for (int days : List.of(10, 30)) {
                String window = range(day.minusDays(days - 1), day);
                for (String game : GAMES) {
                    paths.add("/games/" + game + "/puzzles" + window);
                }
            }
            paths.add("/games/tradle/rounds" + range(day, day));
        }
        for (String game : GAMES) {
            for (String preset : presets) {
                // Overview snapshot and streaks, Leaderboards, Analysis, by either ranking (D125).
                for (String ranking : RANKINGS) {
                    paths.add(leaderboard(game, preset, ranking));
                }
                paths.add("/games/" + game + "/rounds" + preset);
                paths.add("/games/" + game + "/puzzles" + preset);
                paths.add("/games/" + game + "/records" + preset);
            }
        }
        for (Persona persona : PERSONAS) {
            if (persona.slug() == null) {
                continue;
            }
            for (String game : GAMES) {
                // Players: the last 365 days of history (chart and calendar) and personal records.
                paths.add("/games/" + game + "/players/" + persona.slug() + "/history"
                        + range(TODAY.minusDays(364), TODAY));
                paths.add("/games/" + game + "/records?player=" + persona.slug());
            }
            paths.add("/games/maptap/rounds?player=" + persona.slug());
            paths.add("/games/geohistory/rounds?player=" + persona.slug());
        }
        return paths;
    }

    static String range(LocalDate from, LocalDate to) {
        return "?from=" + from + "&to=" + to;
    }

    /** The Leaderboards page's presets: 7 days, 30 days, all time. */
    static List<String> presets() {
        return List.of(range(TODAY.minusDays(6), TODAY), range(TODAY.minusDays(29), TODAY), "");
    }

    /** The ranking methods (D125), as the client's {@code paths.leaderboard} names them. */
    static final List<String> RANKINGS = List.of("win-rate", "average");

    /** A leaderboard path as the client writes it: the range, then {@code ranking}. */
    static String leaderboard(String game, String preset, String ranking) {
        return "/games/" + game + "/leaderboard" + preset + (preset.isEmpty() ? "?" : "&") + "ranking=" + ranking;
    }

    /** One entry per line, so a change shows as a readable diff. */
    String render(ObjectNode fixtures) throws IOException {
        StringBuilder out = new StringBuilder("{\n");
        List<String> keys = new ArrayList<>();
        fixtures.fieldNames().forEachRemaining(keys::add);
        for (int i = 0; i < keys.size(); i++) {
            out.append(mapper.writeValueAsString(keys.get(i))).append(':')
                    .append(mapper.writeValueAsString(fixtures.get(keys.get(i))))
                    .append(i < keys.size() - 1 ? ",\n" : "\n");
        }
        return out.append("}\n").toString();
    }

    // --- The synthetic league -----------------------------------------------------------------

    void seedLeague() {
        for (LocalDate day = FIRST; !day.isAfter(TODAY); day = day.plusDays(1)) {
            if (day.equals(EMPTY_DAY)) {
                continue;
            }
            int mapShift = random.nextInt(21) - 10;
            int geoShift = random.nextInt(21) - 10;
            double tradleEase = 0.75 + random.nextDouble() * 0.5;
            int[] tieRounds = rounds(96, 2, 0); // high enough to share first place
            for (int index = 0; index < PERSONAS.size(); index++) {
                Persona p = PERSONAS.get(index);
                if (day.isBefore(p.joined()) || !plays(p, day)) {
                    continue;
                }
                List<IngestApi.Result> results = new ArrayList<>();
                if (playsGame(p, day, "maptap")) {
                    boolean tie = day.equals(MAPTAP_TIE) && (p.name() != null)
                            && (p.slug().equals("falcon") || p.slug().equals("otter"));
                    results.add(mapTap(results.size(), day, tie ? tieRounds.clone() : rounds(p.mapMean(), p.mapSpread(), mapShift)));
                }
                if (playsGame(p, day, "geohistory")) {
                    results.add(geoHistory(results.size(), day, rounds(p.geoMean(), p.geoSpread(), geoShift),
                            day.equals(UNKNOWN_SYMBOL) && "comet".equals(p.slug())));
                }
                if (playsGame(p, day, "tradle")) {
                    results.add(tradle(results.size(), day, p.tradleSkill() * tradleEase,
                            day.equals(TRADLE_ALL_FAILED)));
                }
                if (results.isEmpty()) {
                    continue;
                }
                IngestApi.Outcome outcome = put(message(++nextMessage, p.id(), postedAt(day, index),
                        results.toArray(IngestApi.Result[]::new)));
                assertThat(outcome.status()).as(day + " " + index).isEqualTo("created");
                assertThat(outcome.rejected()).as(day + " " + index).isEmpty();
            }
        }
        for (Persona p : PERSONAS) {
            if (p.slug() != null) {
                admin.updatePlayer(p.id(), new AdminApi.PlayerUpdate(true, p.name(), p.slug()));
            }
        }
    }

    boolean plays(Persona p, LocalDate day) {
        String slug = p.slug() == null ? "" : p.slug();
        if (day.equals(TODAY)) {
            // Midday in New York: only the early risers have posted.
            return slug.equals("otter") || slug.equals("falcon") || slug.equals("maple") || slug.isEmpty();
        }
        if (slug.equals("otter") && !day.isBefore(OTTER_EVERY_DAY)) {
            return true;
        }
        if (slug.equals("falcon") && day.equals(FALCON_MISSES)) {
            return false;
        }
        if (day.equals(SOLO_GEOHISTORY)) {
            return true; // decided per game below
        }
        return random.nextDouble() < p.attendance();
    }

    boolean playsGame(Persona p, LocalDate day, String game) {
        if (day.equals(SOLO_GEOHISTORY)) {
            return game.equals("geohistory") ? "juniper".equals(p.slug()) : random.nextDouble() < 0.8;
        }
        if (game.equals("tradle") && day.equals(NO_TRADLE)) {
            return false;
        }
        if ("otter".equals(p.slug()) && !day.isBefore(OTTER_EVERY_DAY)) {
            return true;
        }
        return switch (game) {
            case "maptap" -> true;
            case "geohistory" -> random.nextDouble() < 0.94;
            default -> random.nextDouble() < p.tradleShare();
        };
    }

    Instant postedAt(LocalDate day, int index) {
        int minutes = day.equals(TODAY) ? 20 * index : 37 * index + random.nextInt(240);
        return day.atTime(12, 0).toInstant(ZoneOffset.UTC).plus(minutes, ChronoUnit.MINUTES);
    }

    /** Five round values 0–100 around a player's mean, shifted by the day's difficulty. */
    int[] rounds(int mean, int spread, int shift) {
        int[] values = new int[5];
        for (int i = 0; i < 5; i++) {
            double value = mean + shift + random.nextGaussian() * spread;
            values[i] = value >= 99.0 ? 100 : (int) Math.max(0, Math.min(100, Math.round(value)));
        }
        return values;
    }

    static int weighted(int[] rounds) {
        int total = 0;
        for (int i = 0; i < rounds.length; i++) {
            total += rounds[i] * WEIGHTS[i];
        }
        return total;
    }

    IngestApi.Result mapTap(int position, LocalDate day, int[] rounds) {
        ObjectNode details = mapper.createObjectNode();
        ArrayNode array = details.putArray("rounds");
        for (int score : rounds) {
            array.addObject().put("score", score).put("emoji", mapTapEmoji(score));
        }
        return new IngestApi.Result("maptap", (long) position, new IngestApi.Puzzle(day, null), (long) weighted(rounds),
                1000L, null, null, null, details, "maptap/1", List.of());
    }

    /** Overlapping bands, as observed: an emoji never implies a fixed score. */
    String mapTapEmoji(int score) {
        if (score == 100) {
            return "🎯";
        }
        if (score >= 90) {
            return random.nextInt(4) == 0 ? "🎓" : "🔥";
        }
        if (score >= 75) {
            return random.nextInt(3) == 0 ? "🔥" : "🎓";
        }
        if (score >= 55) {
            return "👏";
        }
        return score >= 30 ? "🤨" : "😵";
    }

    IngestApi.Result geoHistory(int position, LocalDate day, int[] rounds, boolean unknownSymbol) {
        ObjectNode details = mapper.createObjectNode();
        ArrayNode array = details.putArray("rounds");
        for (int i = 0; i < rounds.length; i++) {
            ObjectNode round = array.addObject();
            if (unknownSymbol && i == 2) {
                round.put("symbol", "🟣").putNull("tier");
                continue;
            }
            int value = rounds[i];
            String[] tier = value == 100 ? new String[] {"📜", "perfect"}
                    : value >= 90 ? new String[] {"🟢", "great"}
                    : value >= 50 ? new String[] {"🟡", "ballpark"}
                    : value >= 1 ? new String[] {"🔴", "off"}
                    : new String[] {"⚫", "zero"};
            round.put("symbol", tier[0]).put("tier", tier[1]);
        }
        return new IngestApi.Result("geohistory", (long) position, new IngestApi.Puzzle(day, null),
                (long) weighted(rounds), 1000L, null, null, null, details, "geohistory/1", List.of());
    }

    IngestApi.Result tradle(int position, LocalDate day, double skill, boolean allFail) {
        long number = ChronoUnit.DAYS.between(EPOCH, day) + 1;
        boolean solved = !allFail && random.nextDouble() < Math.min(0.97, 0.55 + skill * 0.45);
        int attempts = 6;
        if (solved) {
            double expected = 5.2 - 2.6 * Math.min(1.0, skill);
            attempts = (int) Math.max(1, Math.min(6, Math.round(expected + random.nextGaussian() * 1.1)));
        }
        ObjectNode details = mapper.createObjectNode();
        ArrayNode grid = details.putArray("grid");
        for (int row = 1; row <= attempts; row++) {
            if (solved && row == attempts) {
                grid.add("🟩🟩🟩🟩🟩");
                continue;
            }
            StringBuilder squares = new StringBuilder();
            int greens = Math.min(4, (row - 1) * 4 / 6 + random.nextInt(2));
            for (int s = 0; s < 5; s++) {
                squares.append(s < greens ? "🟩" : random.nextInt(3) == 0 ? "🟨" : "⬜");
            }
            grid.add(squares.toString());
        }
        return new IngestApi.Result("tradle", (long) position, new IngestApi.Puzzle(null, number), null, null, solved,
                (long) attempts, 6L, details, "tradle/1", List.of());
    }
}
