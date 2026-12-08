package com.jake.api.memorycard;

import static com.jake.api.memorycard.IngestFixtures.geoHistory;
import static com.jake.api.memorycard.IngestFixtures.mapTap;
import static com.jake.api.memorycard.IngestFixtures.message;
import static com.jake.api.memorycard.IngestFixtures.tradle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jake.api.gamestats.GameStatsService;
import com.jake.api.gamestats.PlayerView;
import com.jake.api.gamestats.Stats;

/**
 * Medals end to end (D121): the public Medal Chest counts ({@code GET /games/medals}, population
 * PUBLIC) and the recap's medals ({@code GET /internal/memorycard/recaps/{date}}, population ALL)
 * from real counted results, with the same winners as the boards.
 *
 * <p>The league, D1 = 2026-12-08, the medal eligibility date (D122): Alice and Carol (public)
 * play MapTap and GeoHistory on D1–D5 and Alice wins both every day; on D5 Alice also wins Tradle.
 * They played the same way on the five days before D1 (December 3–7), which earn nothing, so
 * Alice's winning run spans the cutoff. Bob (hidden) beats Alice at both games on D3 only. Dave
 * (public) has one solo result. Day 5's results are posted after midnight UTC, still D5 in New
 * York, and dated D5 by the puzzle.
 */
class MedalsDatabaseTest extends MemorycardDatabaseTest {

    static final long ALICE = 412_345_678_901_234_501L;
    static final long BOB = 412_345_678_901_234_502L;
    static final long CAROL = 412_345_678_901_234_503L;
    static final long DAVE = 412_345_678_901_234_504L;
    static final LocalDate D1 = LocalDate.of(2026, 12, 8);
    static final LocalDate BEFORE = D1.minusDays(5);
    static final LocalDate EPOCH = LocalDate.of(2022, 3, 7);
    static final Pattern SNOWFLAKE = Pattern.compile("\\d{17,}");

    @Autowired GameStatsService stats;
    @Autowired RecapService recaps;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    long nextMessage = 912_345_678_901_235_000L;

    @BeforeEach
    void league() {
        clock.set(Instant.parse("2027-01-15T17:00:00Z")); // every result below is in the past
        for (LocalDate day = BEFORE; day.isBefore(D1); day = day.plusDays(1)) {
            post(ALICE, evening(day), mapTap(0, day, 900), geoHistory(1, day, 900));
            post(CAROL, evening(day), mapTap(0, day, 600), geoHistory(1, day, 600));
        }
        for (int i = 0; i < 5; i++) {
            LocalDate day = D1.plusDays(i);
            Instant posted = i == 4 ? day.plusDays(1).atTime(3, 30).toInstant(ZoneOffset.UTC) : evening(day);
            if (i == 4) {
                long number = ChronoUnit.DAYS.between(EPOCH, day) + 1;
                post(ALICE, posted, mapTap(0, day, 900), geoHistory(1, day, 900), tradle(2, number, true, 2));
                post(CAROL, posted, mapTap(0, day, 600), geoHistory(1, day, 600), tradle(2, number, true, 4));
            } else {
                post(ALICE, posted, mapTap(0, day, 900), geoHistory(1, day, 900));
                post(CAROL, posted, mapTap(0, day, 600), geoHistory(1, day, 600));
            }
        }
        LocalDate d3 = D1.plusDays(2);
        post(BOB, evening(d3), mapTap(0, d3, 990), geoHistory(1, d3, 990));
        post(DAVE, evening(D1.plusDays(5)), mapTap(0, D1.plusDays(5), 999));
        admin.updatePlayer(ALICE, new AdminApi.PlayerUpdate(true, "Alice", "alice"));
        admin.updatePlayer(CAROL, new AdminApi.PlayerUpdate(true, "Carol", "carol"));
        admin.updatePlayer(DAVE, new AdminApi.PlayerUpdate(true, "Dave", "dave"));
    }

    static Instant evening(LocalDate day) {
        return day.atTime(22, 0).toInstant(ZoneOffset.UTC);
    }

    long post(long author, Instant posted, IngestApi.Result... results) {
        long id = ++nextMessage;
        assertThat(put(message(id, author, posted, results)).status()).isEqualTo("created");
        return id;
    }

    Map<String, Integer> publicCounts(String slug) {
        return stats.publicMedals().players().stream().filter(p -> p.player().slug().equals(slug)).findFirst()
                .orElseThrow().counts();
    }

    // --- The public Medal Chest ----------------------------------------------------------------

    @Test
    void publicCountsComeFromThePublicBoardsWinners() {
        Stats.MedalTable<PlayerView.PublicPlayer> table = stats.publicMedals();
        // Every public player with a counted result, in name order; Bob is hidden and absent.
        assertThat(table.players()).extracting(p -> p.player().slug()).containsExactly("alice", "carol", "dave");
        // Hidden Bob changes nothing public: Alice won both games on D1–D4 (Double Kills), all three
        // on D5 (Triple Kill), and reached three days on D3 (Killing Spree) and five on D5 (Killing
        // Frenzy). Her Double Kills and winning days before D1 count for nothing: no Running Riot
        // or Rampage, although she has won ten days in a row by D5, and her Killing Spree is D3's,
        // not December 5's.
        assertThat(publicCounts("alice")).containsEntry("double_kill", 4).containsEntry("triple_kill", 1)
                .containsEntry("killing_spree", 1).containsEntry("killing_frenzy", 1)
                .containsEntry("running_riot", 0).containsEntry("rampage", 0).containsEntry("overkill", 0);
        // Losses and a solo result win nothing: every medal is listed at zero.
        assertThat(publicCounts("carol").values()).hasSize(9).allMatch(n -> n == 0);
        assertThat(publicCounts("dave").values()).hasSize(9).allMatch(n -> n == 0);
        // Three games: Overkill is defined but not achievable yet.
        assertThat(table.medals()).extracting(Stats.MedalInfo::key, Stats.MedalInfo::kind, Stats.MedalInfo::achievable)
                .containsExactly(tuple("killing_spree", "streak", true), tuple("killing_frenzy", "streak", true),
                        tuple("running_riot", "streak", true), tuple("rampage", "streak", true),
                        tuple("untouchable", "streak", true), tuple("invincible", "streak", true),
                        tuple("double_kill", "multikill", true), tuple("triple_kill", "multikill", true),
                        tuple("overkill", "multikill", false));
    }

    @Test
    void theEndpointIsNoStoreAndCarriesNoIdentifiers() throws Exception {
        String body = mvc.perform(get("/games/medals")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(SNOWFLAKE.matcher(body).find()).isFalse();
        assertThat(body).doesNotContain("Bob").doesNotContain("discord").doesNotContain("playerId");
        JsonNode json = mapper.readTree(body);
        assertThat(json.get("players").get(0).get("player").properties()).extracting(Map.Entry::getKey)
                .containsExactly("slug", "name");
        assertThat(json.get("players").get(0).get("counts").get("double_kill").asInt()).isEqualTo(4);
        assertThat(json.get("medals").get(0).toString())
                .isEqualTo("{\"key\":\"killing_spree\",\"name\":\"Killing Spree\",\"kind\":\"streak\","
                        + "\"threshold\":3,\"achievable\":true}");
    }

    @Test
    void consentAndCorrectionsApplyAtOnce() {
        // Bob approves public display: he now takes part, so Alice lost D3 and her streak broke.
        admin.updatePlayer(BOB, new AdminApi.PlayerUpdate(true, "Bob", "bob"));
        assertThat(publicCounts("alice")).containsEntry("double_kill", 3).containsEntry("killing_spree", 0);
        assertThat(publicCounts("bob")).containsEntry("double_kill", 1);
        admin.updatePlayer(BOB, new AdminApi.PlayerUpdate(false, null, null));
        assertThat(publicCounts("alice")).containsEntry("killing_spree", 1);

        // The owner excludes Alice's D5 Tradle: D5 is a Double Kill instead of a Triple Kill.
        long tradle = jdbc.queryForObject("""
                SELECT r.id FROM game_results r JOIN game_players p ON p.id = r.player_id
                WHERE r.game = 'tradle' AND p.discord_user_id = ?""", Long.class, ALICE);
        admin.exclude(tradle, "synthetic exclusion");
        assertThat(publicCounts("alice")).containsEntry("double_kill", 5).containsEntry("triple_kill", 0)
                .containsEntry("killing_spree", 1).containsEntry("killing_frenzy", 1);
    }

    // --- Eligibility (D122) --------------------------------------------------------------------

    @Test
    void historyBeforeTheCutoffStillCountsEverywhereElse() {
        // Alice's December 3–7 results are counted and she is those days' winner, as before.
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM game_results r JOIN game_players p ON p.id = r.player_id
                WHERE p.discord_user_id = ? AND r.puzzle_date < ?""", Long.class, ALICE, D1)).isEqualTo(10);
        assertThat(recaps.data(D1.minusDays(1)).games()).hasSize(2).allSatisfy(game -> assertThat(game.entries())
                .anySatisfy(entry -> assertThat(entry.winner()).isTrue()));
    }

    @Test
    void aRecapBeforeTheCutoffHasNoMedalsEvenWithWinners() throws Exception {
        for (LocalDate day = BEFORE; day.isBefore(D1); day = day.plusDays(1)) {
            assertThat(recaps.data(day).medals()).as(day.toString()).isEmpty();
        }
        // On the wire: an empty list, not null (null means "medals unavailable" to Memorycard).
        JsonNode medals = mapper.readTree(recapJson(D1.minusDays(1))).get("medals");
        assertThat(medals.isArray()).isTrue();
        assertThat(medals).isEmpty();
    }

    @Test
    void theCutoffDaysMedalsOnTheWire() throws Exception {
        // D1, the cutoff day itself: Alice's Double Kill counts; her run before it does not.
        assertThat(mapper.readTree(recapJson(D1)).get("medals").toString()).isEqualTo("[{\"discordUserId\":\""
                + ALICE + "\",\"medal\":\"double_kill\",\"name\":\"Double Kill\",\"kind\":\"multikill\",\"value\":2}]");
    }

    String recapJson(LocalDate date) throws Exception {
        return mvc.perform(get("/internal/memorycard/recaps/" + date).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** Each player's medals summed over every recap, from before the league to after it. */
    Map<String, Map<String, Integer>> recapTotals() {
        Map<String, Map<String, Integer>> totals = new HashMap<>();
        for (LocalDate day = BEFORE.minusDays(3); !day.isAfter(D1.plusDays(20)); day = day.plusDays(1)) {
            for (RecapApi.RecapMedal medal : recaps.data(day).medals()) {
                totals.computeIfAbsent(medal.discordUserId(), id -> new TreeMap<>()).merge(medal.medal(), 1,
                        Integer::sum);
            }
        }
        return totals;
    }

    static Map<String, Integer> nonZero(Map<String, Integer> counts) {
        Map<String, Integer> kept = new TreeMap<>();
        counts.forEach((key, count) -> {
            if (count > 0) {
                kept.put(key, count);
            }
        });
        return kept;
    }

    @Test
    void theMedalChestIsTheSumOfEveryRecapsMedalsWhenThePopulationsAgree() {
        // Bob public: the public boards and the recaps rank the same people, so each public
        // player's Medal Chest is exactly the medals the recaps announced, cutoff included.
        admin.updatePlayer(BOB, new AdminApi.PlayerUpdate(true, "Bob", "bob"));
        Map<String, Map<String, Integer>> announced = recapTotals();
        Map<String, Long> ids = Map.of("alice", ALICE, "bob", BOB, "carol", CAROL, "dave", DAVE);
        List<Stats.PlayerMedals<PlayerView.PublicPlayer>> chests = stats.publicMedals().players();
        assertThat(chests).hasSize(4);
        for (Stats.PlayerMedals<PlayerView.PublicPlayer> chest : chests) {
            String id = Long.toString(ids.get(chest.player().slug()));
            assertThat(nonZero(chest.counts())).as(chest.player().slug())
                    .isEqualTo(announced.getOrDefault(id, Map.of()));
        }
        assertThat(announced.get(Long.toString(ALICE))).containsOnly(Map.entry("double_kill", 3),
                Map.entry("triple_kill", 1));
    }

    @Test
    void theMedalChestDiffersFromTheRecapsOnlyThroughHiddenPlayers() {
        // Bob hidden (D7): the recaps rank him, the public boards do not. On D3 the recap gave the
        // Double Kill to Bob and broke Alice's run; publicly Alice won D3 and kept her streak.
        Map<String, Map<String, Integer>> announced = recapTotals();
        assertThat(announced.get(Long.toString(ALICE))).containsOnly(Map.entry("double_kill", 3),
                Map.entry("triple_kill", 1));
        assertThat(announced.get(Long.toString(BOB))).containsOnly(Map.entry("double_kill", 1));
        assertThat(nonZero(publicCounts("alice"))).containsOnly(Map.entry("double_kill", 4),
                Map.entry("triple_kill", 1), Map.entry("killing_spree", 1), Map.entry("killing_frenzy", 1));
        assertThat(nonZero(publicCounts("carol"))).isEmpty();
    }

    // --- The recap's medals (population ALL) ---------------------------------------------------

    @Test
    void theRecapListsTheDaysMedalsForEveryPlayer() {
        // D3: hidden Bob won both games (recaps include everyone); Alice won nothing that day.
        assertThat(recaps.data(D1.plusDays(2)).medals()).extracting(RecapApi.RecapMedal::discordUserId,
                RecapApi.RecapMedal::medal, RecapApi.RecapMedal::name, RecapApi.RecapMedal::kind,
                RecapApi.RecapMedal::value).containsExactly(
                        tuple(Long.toString(BOB), "double_kill", "Double Kill", "multikill", 2));
        // D5: Alice's streak restarted on D4 (2 days), so only the Triple Kill, on its puzzle date.
        assertThat(recaps.data(D1.plusDays(4)).medals()).extracting(RecapApi.RecapMedal::discordUserId,
                RecapApi.RecapMedal::medal, RecapApi.RecapMedal::value)
                .containsExactly(tuple(Long.toString(ALICE), "triple_kill", 3));
        // A day with results but no medal, and a day with no results at all: an empty list.
        assertThat(recaps.data(D1.plusDays(5)).medals()).isEmpty();
        assertThat(recaps.data(D1.minusDays(1)).medals()).isEmpty();
    }

    @Test
    void recapMedalsFollowEachPlayersFirstWinThenMultikillBeforeSpree() {
        // E1–E5, after a gap: Carol wins MapTap every day and Alice GeoHistory; on E5 Alice also
        // wins Tradle. Both reach three days on E3 and five on E5; Carol's first win (MapTap) is listed first,
        // although Alice has the lower internal ID.
        LocalDate e1 = D1.plusDays(10);
        for (int i = 0; i < 5; i++) {
            LocalDate day = e1.plusDays(i);
            if (i == 4) {
                long number = ChronoUnit.DAYS.between(EPOCH, day) + 1;
                post(ALICE, evening(day), mapTap(0, day, 900), geoHistory(1, day, 900), tradle(2, number, true, 2));
                post(CAROL, evening(day), mapTap(0, day, 950), geoHistory(1, day, 600), tradle(2, number, true, 4));
            } else {
                post(ALICE, evening(day), mapTap(0, day, 900), geoHistory(1, day, 900));
                post(CAROL, evening(day), mapTap(0, day, 950), geoHistory(1, day, 600));
            }
        }
        assertThat(recaps.data(e1.plusDays(2)).medals()).extracting(RecapApi.RecapMedal::discordUserId,
                RecapApi.RecapMedal::medal, RecapApi.RecapMedal::value).containsExactly(
                        tuple(Long.toString(CAROL), "killing_spree", 3),
                        tuple(Long.toString(ALICE), "killing_spree", 3));
        assertThat(recaps.data(e1.plusDays(3)).medals()).isEmpty();
        assertThat(recaps.data(e1.plusDays(4)).medals()).extracting(RecapApi.RecapMedal::discordUserId,
                RecapApi.RecapMedal::medal, RecapApi.RecapMedal::value).containsExactly(
                        tuple(Long.toString(CAROL), "killing_frenzy", 5),
                        tuple(Long.toString(ALICE), "double_kill", 2),
                        tuple(Long.toString(ALICE), "killing_frenzy", 5));
    }
}
