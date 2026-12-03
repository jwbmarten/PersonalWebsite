package com.jake.api.games;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import com.jake.api.TestcontainersConfiguration;
import com.jake.api.games.GamesTestData.ResultRow;

import static com.jake.api.games.GamesTestData.LEGACY_CHANNEL;
import static com.jake.api.games.GamesTestData.SCORES_CHANNEL;
import static com.jake.api.games.GamesTestData.T0;
import static com.jake.api.games.GamesTestData.assertViolates;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The V4 tables' keys and CHECK constraints, with synthetic data. Every statement runs in
 * autocommit mode, so each rejected statement fails alone; each test starts from empty game
 * tables (the catalog seeds stay).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ResourceLock("games-schema-data")
class GamesSchemaConstraintsTest {

    private static final LocalDate MAR_3 = LocalDate.of(2026, 3, 3);
    private static final LocalDate MAR_4 = LocalDate.of(2026, 3, 4);
    private static final long MESSAGE = 100;

    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PostgreSQLContainer<?> postgres;

    GamesTestData data;
    long player;
    long otherPlayer;

    @BeforeEach
    void freshGameTables() {
        GamesTestData.resetGameTables(jdbc, dataSource, postgres);
        data = new GamesTestData(jdbc);
        data.channels();
        player = data.player(1001);
        otherPlayer = data.player(1002);
        data.message(MESSAGE, SCORES_CHANNEL, player, T0);
    }

    // --- Test isolation ---------------------------------------------------------------------

    @Test
    void cleanupRefusesToTruncateAnyOtherDatabase() {
        try (PostgreSQLContainer<?> unexpected = new PostgreSQLContainer<>(TestcontainersConfiguration.POSTGRES_IMAGE)) {
            assertThatThrownBy(() -> GamesTestData.resetGameTables(jdbc, dataSource, unexpected))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Refusing to TRUNCATE");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_messages", Integer.class))
                .as("nothing was deleted").isEqualTo(1);
    }

    // --- Discord IDs ------------------------------------------------------------------------

    @Test
    void discordIdsMustBePositive() {
        assertViolates("game_players_discord_user_id_positive", () -> data.player(0));
        assertViolates("game_channels_id_positive", () -> data.channel(-1, "scores"));
        assertViolates("game_messages_id_positive", () -> data.message(0, SCORES_CHANNEL, player, T0));
        assertViolates("game_message_deletions_id_positive", () -> data.tombstone(-5));
        assertViolates("game_processing_failures_id_positive", () -> failure(0, "parser_exception", 1, T0, T0));
        assertViolates("game_channels_checkpoint_positive", () -> jdbc.update(
                "UPDATE game_channels SET checkpoint_message_id = 0 WHERE discord_channel_id = ?", SCORES_CHANNEL));
    }

    // --- Players ----------------------------------------------------------------------------

    @Test
    void newPlayersAreHiddenWithoutPublicIdentity() {
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM game_players WHERE id = ?", player);
        assertThat(row.get("is_public")).isEqualTo(false);
        assertThat(row.get("public_name")).isNull();
        assertThat(row.get("public_slug")).isNull();
        assertThat(row.get("consent_updated_at")).isNull();
    }

    @Test
    void aPlayerWithNameSlugAndConsentCanBePublic() {
        makePublic(player, "Falcon Two", "falcon-two");
        assertThat(jdbc.queryForObject("SELECT is_public FROM game_players WHERE id = ?", Boolean.class, player)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"public_name", "public_slug", "consent_updated_at"})
    void publicVisibilityNeedsNameSlugAndConsent(String missingColumn) {
        jdbc.update("UPDATE game_players SET public_name = 'Falcon', public_slug = 'falcon', consent_updated_at = ? WHERE id = ?",
                T0, player);
        jdbc.update("UPDATE game_players SET " + missingColumn + " = NULL WHERE id = ?", player); // fine while hidden

        assertViolates("game_players_public_requires_consent",
                () -> jdbc.update("UPDATE game_players SET is_public = true WHERE id = ?", player));
    }

    @Test
    void discordUsersAndPublicSlugsAreUnique() {
        assertViolates("game_players_discord_user_id_key", () -> data.player(1001));
        makePublic(player, "Falcon", "falcon");
        assertViolates("game_players_public_slug_key", () -> makePublic(otherPlayer, "Another", "falcon"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Falcon", "fal con", "-falcon", "falcon-", "fal--con", "falcön",
            "a-slug-that-is-much-longer-than-forty-chars"})
    void publicSlugsAreLowercaseWordsJoinedByHyphens(String slug) {
        assertViolates("game_players_public_slug_format",
                () -> jdbc.update("UPDATE game_players SET public_slug = ? WHERE id = ?", slug, player));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", " Falcon", "Falcon ", "Falcon\n", "\tFalcon", "Falcon ",
            "A name that is longer than forty characters"})
    void publicNamesAreTrimmedNonEmptyAndShort(String name) {
        assertViolates("game_players_public_name_format",
                () -> jdbc.update("UPDATE game_players SET public_name = ? WHERE id = ?", name, player));
    }

    @Test
    void publicNamesMayContainInnerSpacesAndUnicode() {
        jdbc.update("UPDATE game_players SET public_name = 'Zoë the Falcon' WHERE id = ?", player);
        jdbc.update("UPDATE game_players SET public_name = ? WHERE id = ?", "x".repeat(40), player);
    }

    // --- Channels ---------------------------------------------------------------------------

    @Test
    void channelRolesAreLegacyOrScores() {
        assertViolates("game_channels_role", () -> data.channel(13, "live"));
        assertThat(jdbc.queryForList("SELECT role FROM game_channels ORDER BY role", String.class))
                .containsExactly("legacy", "scores");
    }

    @Test
    void aChannelWindowEndsAfterItStartsButMayBeOpen() {
        String setWindow = "UPDATE game_channels SET window_start = ?, window_end = ? WHERE discord_channel_id = ?";
        assertViolates("game_channels_window_order", () -> jdbc.update(setWindow, T0, T0, LEGACY_CHANNEL));
        assertViolates("game_channels_window_order", () -> jdbc.update(setWindow, T0, T0.minusDays(1), LEGACY_CHANNEL));

        jdbc.update(setWindow, T0, null, LEGACY_CHANNEL);   // open end: NULL makes the CHECK pass
        jdbc.update(setWindow, null, T0, LEGACY_CHANNEL);   // open start
        jdbc.update(setWindow, T0, T0.plusDays(40), LEGACY_CHANNEL);
    }

    // --- Messages ---------------------------------------------------------------------------

    @Test
    void messagesNeedAKnownChannelAndPlayer() {
        assertViolates("game_messages_discord_channel_id_fkey", () -> data.message(200, 99, player, T0));
        assertViolates("game_messages_player_id_fkey", () -> data.message(200, SCORES_CHANNEL, 999, T0));
    }

    @Test
    void anEditCannotPrecedeThePost() {
        assertViolates("game_messages_edited_after_posted",
                () -> data.message(200, SCORES_CHANNEL, player, T0, T0.minusSeconds(1)));
    }

    @Test
    void revisionAtFollowsTheLatestEditAndCannotBeWritten() {
        assertThat(revisionAt(MESSAGE)).isAtSameInstantAs(T0);

        OffsetDateTime edited = T0.plusMinutes(10);
        jdbc.update("UPDATE game_messages SET edited_at = ? WHERE discord_message_id = ?", edited, MESSAGE);
        assertThat(revisionAt(MESSAGE)).isAtSameInstantAs(edited);

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE game_messages SET revision_at = ? WHERE discord_message_id = ?", T0, MESSAGE))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("revision_at");
    }

    @Test
    void parseIssuesDefaultToAnEmptyArray() {
        assertThat(jdbc.queryForObject("SELECT parse_issues::text FROM game_messages WHERE discord_message_id = ?",
                String.class, MESSAGE)).isEqualTo("[]");
        setParseIssues("""
                [{"game": "tradle", "position": 2, "severity": "error", "reason": "grid_row_count"},
                 {"game": "maptap", "position": 0, "severity": "warning", "reason": "weighted_sum_mismatch"}]""");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "\"grid_row_count\"", "null", "3"})
    void parseIssuesMustBeAnArray(String json) {
        assertViolates("game_messages_parse_issues", () -> setParseIssues(json));
    }

    @Test
    void parseIssuesAreLimitedTo64KiB() {
        String fill = """
                UPDATE game_messages SET parse_issues =
                  (SELECT jsonb_agg(jsonb_build_object('game', 'geohistory', 'position', i,
                                                       'severity', 'warning', 'reason', 'unknown_round_symbol'))
                   FROM generate_series(1, ?) AS i)
                WHERE discord_message_id = ?""";
        jdbc.update(fill, 600, MESSAGE);  // far more blocks than any real message
        assertThat(jdbc.queryForObject("SELECT octet_length(parse_issues::text) FROM game_messages", Integer.class))
                .isBetween(50_000, 65_536);

        assertViolates("game_messages_parse_issues", () -> jdbc.update(fill, 800, MESSAGE));
    }

    // --- Results: keys and relationships ----------------------------------------------------

    @Test
    void validResultsOfEachGameAreAccepted() {
        data.result(ResultRow.mapTap(MESSAGE, player, MAR_3, 821).withPosition(0));
        data.result(ResultRow.geoHistory(MESSAGE, player, MAR_3, 742).withPosition(1));
        data.result(ResultRow.tradle(MESSAGE, player, 1727, true, 3).withPosition(2));
        data.result(ResultRow.tradle(MESSAGE, player, 1728, false, 6).withPosition(3));   // X/6
        assertThat(jdbc.queryForObject("SELECT count(*) FROM game_results", Integer.class)).isEqualTo(4);
    }

    @Test
    void aResultBelongsToItsMessagesAuthor() {
        assertViolates("game_results_message_player_fkey",
                () -> data.result(ResultRow.mapTap(MESSAGE, otherPlayer, MAR_3, 821)));
        assertViolates("game_results_message_player_fkey",
                () -> data.result(ResultRow.mapTap(999, player, MAR_3, 821)));
    }

    @Test
    void aResultsPuzzleKindIsItsGamesKind() {
        // MapTap is a date game: a number identity is refused even when the row is self-consistent.
        assertViolates("game_results_game_kind_fkey", () -> data.result(
                ResultRow.mapTap(MESSAGE, player, MAR_3, 821).withGame("maptap", "number").withIdentity("42", null, 42)));
        // Tradle is a number game: it never stores a date.
        assertViolates("game_results_game_kind_fkey", () -> data.result(
                ResultRow.tradle(MESSAGE, player, 42, true, 3).withGame("tradle", "date")
                        .withIdentity(MAR_3.toString(), MAR_3, null)));
        assertViolates("game_results_game_kind_fkey", () -> data.result(
                ResultRow.mapTap(MESSAGE, player, MAR_3, 821).withGame("unlisted", "date")));
    }

    @Test
    void severalPuzzlesOfOneGameCoexistInAMessageButEachOnlyOnce() {
        data.result(ResultRow.mapTap(MESSAGE, player, MAR_3, 821).withPosition(0));
        data.result(ResultRow.mapTap(MESSAGE, player, MAR_4, 700).withPosition(1));
        data.result(ResultRow.geoHistory(MESSAGE, player, MAR_3, 742).withPosition(2));  // same key, other game

        assertViolates("game_results_message_puzzle_key",
                () -> data.result(ResultRow.mapTap(MESSAGE, player, MAR_3, 900).withPosition(3)));

        data.message(200, SCORES_CHANNEL, player, T0.plusHours(1));
        data.result(ResultRow.mapTap(200, player, MAR_3, 900));  // same puzzle, later message
    }

    // --- Results: puzzle identity -----------------------------------------------------------

    @Test
    void aDatePuzzleKeyIsExactlyItsIsoDate() {
        ResultRow row = ResultRow.mapTap(MESSAGE, player, MAR_3, 821);
        assertViolates("game_results_puzzle_identity", () -> data.result(row.withIdentity("2026-3-3", MAR_3, null)));
        assertViolates("game_results_puzzle_identity", () -> data.result(row.withIdentity("2026-03-04", MAR_3, null)));
        assertViolates("game_results_puzzle_identity", () -> data.result(row.withIdentity("2026-03-03", null, null)));
        assertViolates("game_results_puzzle_identity", () -> data.result(row.withIdentity("2026-03-03", MAR_3, 1)));
        data.result(row);
    }

    @Test
    void datePuzzlesStayWithinYears1To9999() {
        insertMapTapWithDateLiteral("0001-01-01", "0001-01-01");
        insertMapTapWithDateLiteral("9999-12-31", "9999-12-31");
        // Without the range, a BC date would share the key of an AD one.
        assertViolates("game_results_puzzle_identity", () -> insertMapTapWithDateLiteral("0001-12-31 BC", "0001-12-31"));
        assertViolates("game_results_puzzle_identity", () -> insertMapTapWithDateLiteral("10000-01-01", "10000-01-01"));
    }

    @Test
    void aNumberPuzzleKeyIsExactlyItsNumberFrom1To999999() {
        ResultRow row = ResultRow.tradle(MESSAGE, player, 42, true, 3);
        assertViolates("game_results_puzzle_identity", () -> data.result(row.withIdentity("0042", null, 42)));
        assertViolates("game_results_puzzle_identity", () -> data.result(row.withIdentity("#42", null, 42)));
        assertViolates("game_results_puzzle_identity", () -> data.result(row.withIdentity("42", null, null)));
        assertViolates("game_results_puzzle_identity", () -> data.result(row.withIdentity("42", MAR_3, 42)));
        assertViolates("game_results_puzzle_identity", () -> data.result(row.withIdentity("0", null, 0)));
        assertViolates("game_results_puzzle_identity", () -> data.result(row.withIdentity("1000000", null, 1_000_000)));

        data.result(row.withIdentity("1", null, 1));
        data.result(row.withIdentity("999999", null, 999_999));
    }

    // --- Results: position ------------------------------------------------------------------

    @Test
    void positionIsRequiredNonNegativeAndNotUnique() {
        assertViolates("game_results_position_nonnegative",
                () -> data.result(ResultRow.mapTap(MESSAGE, player, MAR_3, 821).withPosition(-1)));
        assertViolates("\"position\"",
                () -> data.result(ResultRow.mapTap(MESSAGE, player, MAR_3, 821).withPosition(null)));

        // A retained result can keep a position from an earlier revision that a new result reuses.
        data.result(ResultRow.mapTap(MESSAGE, player, MAR_3, 821).withPosition(0));
        data.result(ResultRow.mapTap(MESSAGE, player, MAR_4, 700).withPosition(0));
    }

    // --- Results: metrics -------------------------------------------------------------------

    @Test
    void aScoreNeedsItsMaximumEvenThoughNullWouldPassAPlainComparison() {
        ResultRow row = ResultRow.mapTap(MESSAGE, player, MAR_3, 821);
        assertViolates("game_results_metric", () -> data.result(row.withScore(821, null)));
        assertViolates("game_results_metric", () -> data.result(row.withScore(null, 1000)));
    }

    @Test
    void scoresLieBetweenZeroAndTheResultsOwnMaximum() {
        ResultRow row = ResultRow.geoHistory(MESSAGE, player, MAR_3, 742);
        assertViolates("game_results_metric", () -> data.result(row.withScore(1001, 1000)));
        assertViolates("game_results_metric", () -> data.result(row.withScore(-1, 1000)));
        assertViolates("game_results_metric", () -> data.result(row.withScore(0, 0)));

        // The catalog's 1,000 is nominal: a share's own maximum is stored as given.
        data.result(row.withScore(1200, 1200));
        data.message(200, SCORES_CHANNEL, player, T0.plusHours(1));
        data.result(ResultRow.geoHistory(200, player, MAR_3, 0));
    }

    @Test
    void aResultIsEitherScoredOrCountedInAttemptsNeverBoth() {
        assertViolates("game_results_metric", () -> data.result(
                ResultRow.mapTap(MESSAGE, player, MAR_3, 821).withAttempts(true, 3, 6)));
        assertViolates("game_results_metric", () -> data.result(
                ResultRow.tradle(MESSAGE, player, 42, true, 3).withScore(800, 1000)));
        assertViolates("game_results_metric", () -> data.result(
                ResultRow.tradle(MESSAGE, player, 42, true, 3).withAttempts(null, null, null)));
    }

    @Test
    void attemptsLieWithinTheResultsOwnMaximumAndAFailureUsesThemAll() {
        ResultRow row = ResultRow.tradle(MESSAGE, player, 42, true, 3);
        assertViolates("game_results_metric", () -> data.result(row.withAttempts(true, 0, 6)));
        assertViolates("game_results_metric", () -> data.result(row.withAttempts(true, 7, 6)));
        assertViolates("game_results_metric", () -> data.result(row.withAttempts(true, 1, 0)));
        assertViolates("game_results_metric", () -> data.result(row.withAttempts(null, 3, 6)));
        assertViolates("game_results_metric", () -> data.result(row.withAttempts(true, 3, null)));
        assertViolates("game_results_metric", () -> data.result(row.withAttempts(false, 3, 6)));

        data.result(row.withIdentity("43", null, 43).withAttempts(false, 6, 6));  // X/6
        data.result(row.withIdentity("44", null, 44).withAttempts(true, 9, 9));   // not capped to the catalog's 6
    }

    // --- Results: details -------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"[]", "\"rounds\"", "null", "42"})
    void detailsMustBeAJsonObject(String json) {
        assertViolates("game_results_details",
                () -> data.result(ResultRow.mapTap(MESSAGE, player, MAR_3, 821).withDetails(json)));
    }

    @Test
    void detailsAreLimitedTo4KiB() {
        String justUnder = "{\"note\": \"" + "x".repeat(4000) + "\"}";
        String over = "{\"note\": \"" + "x".repeat(4100) + "\"}";
        assertViolates("game_results_details",
                () -> data.result(ResultRow.mapTap(MESSAGE, player, MAR_3, 821).withDetails(over)));
        data.result(ResultRow.mapTap(MESSAGE, player, MAR_3, 821).withDetails(justUnder));
    }

    @Test
    void unicodeDetailsRoundTripExactly() {
        List<String> symbols = List.of(
                "🗺️",                  // 🗺️ with its variation selector
                "👩‍💻",      // 👩‍💻 ZWJ sequence
                "🇺🇸",            // regional-indicator flag
                "1️⃣",                       // keycap 1️⃣
                "📜");                       // 📜
        String rounds = String.join(", ", symbols.stream()
                .map(s -> "{\"symbol\": \"" + s + "\", \"tier\": null}").toList());
        long id = data.result(ResultRow.geoHistory(MESSAGE, player, MAR_3, 742)
                .withDetails("{\"rounds\": [" + rounds + "]}"));

        List<String> stored = jdbc.queryForList("""
                SELECT r.value ->> 'symbol' FROM game_results g,
                       jsonb_array_elements(g.details -> 'rounds') WITH ORDINALITY AS r(value, n)
                WHERE g.id = ? ORDER BY r.n""", String.class, id);
        assertThat(stored).containsExactlyElementsOf(symbols);
        assertThat(jdbc.queryForObject(
                "SELECT jsonb_typeof(details -> 'rounds' -> 0 -> 'tier') FROM game_results WHERE id = ?", String.class, id))
                .isEqualTo("null");
    }

    // --- Results: lifecycle columns ---------------------------------------------------------

    @Test
    void anExclusionAlwaysHasAReason() {
        long id = data.result(ResultRow.mapTap(MESSAGE, player, MAR_3, 821));
        assertViolates("game_results_exclusion_pair",
                () -> jdbc.update("UPDATE game_results SET excluded_at = ? WHERE id = ?", T0, id));
        assertViolates("game_results_exclusion_pair",
                () -> jdbc.update("UPDATE game_results SET excluded_reason = 'unreadable_history' WHERE id = ?", id));
        assertViolates("game_results_exclusion_reason_length",
                () -> jdbc.update("UPDATE game_results SET excluded_at = ?, excluded_reason = '' WHERE id = ?", T0, id));
        data.exclude(id);
    }

    @Test
    void aResultIsNeverBothRetainedAndRemoved() {
        long id = data.result(ResultRow.mapTap(MESSAGE, player, MAR_3, 821));
        data.retain(id);
        assertViolates("game_results_retained_not_removed",
                () -> jdbc.update("UPDATE game_results SET removed_at = ? WHERE id = ?", T0, id));

        OffsetDateTime firstRetained = retainedAt(id);
        jdbc.update("UPDATE game_results SET retained_at = coalesce(retained_at, ?) WHERE id = ?", T0.plusDays(60), id);
        assertThat(retainedAt(id)).as("the first retention time is kept").isAtSameInstantAs(firstRetained);

        data.remove(id);  // removal clears retained_at in the same statement
        assertThat(retainedAt(id)).isNull();
    }

    @Test
    void parserVersionIsRequired() {
        assertViolates("game_results_parser_version", () -> data.result(new ResultRow(MESSAGE, player, "maptap", "date",
                "2026-03-03", MAR_3, null, 0, 821, 1000, null, null, null, "{}", "")));
    }

    // --- Tombstones, failures and the catalog -----------------------------------------------

    @Test
    void aTombstoneNeedsNoMessageAndIsRecordedOnce() {
        data.tombstone(555);  // never ingested
        assertThat(jdbc.queryForObject(
                "SELECT recorded_at IS NOT NULL FROM game_message_deletions WHERE discord_message_id = 555", Boolean.class))
                .isTrue();
        assertViolates("game_message_deletions_pkey", () -> data.tombstone(555));
    }

    @Test
    void failuresHoldCodesWithConsistentCounts() {
        failure(300, "parser_exception", 1, T0, T0);
        assertViolates("game_processing_failures_attempts", () -> failure(301, "api_unavailable", 0, T0, T0));
        assertViolates("game_processing_failures_order", () -> failure(302, "api_unavailable", 2, T0, T0.minusMinutes(1)));
        assertViolates("game_processing_failures_error_code", () -> failure(303, "Parser crashed: see text", 1, T0, T0));
        assertViolates("game_processing_failures_discord_channel_id_fkey", () -> jdbc.update("""
                INSERT INTO game_processing_failures (discord_message_id, discord_channel_id, error_code,
                                                      first_failed_at, last_failed_at)
                VALUES (304, 99, 'parser_exception', ?, ?)""", T0, T0));
    }

    @Test
    void onlyNumberGamesHaveAnEpochAndItAlwaysHasAStatus() {
        assertViolates("games_epoch_kind", () -> jdbc.update(
                "UPDATE games SET puzzle_epoch = DATE '2026-01-01', epoch_status = 'assumed' WHERE slug = 'maptap'"));
        assertViolates("games_epoch_pair", () -> jdbc.update("UPDATE games SET epoch_status = NULL WHERE slug = 'tradle'"));
        assertViolates("games_epoch_status", () -> jdbc.update("UPDATE games SET epoch_status = 'guessed' WHERE slug = 'tradle'"));
        assertViolates("games_slug_format", () -> jdbc.update("""
                INSERT INTO games (slug, display_name, puzzle_kind, primary_metric, higher_is_better, sort_order)
                VALUES ('Bad Slug', 'Bad', 'date', 'score', true, 9)"""));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM games", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT epoch_status FROM games WHERE slug = 'tradle'", String.class))
                .isEqualTo("observed");
    }

    // --- Helpers ----------------------------------------------------------------------------

    private void makePublic(long playerId, String name, String slug) {
        jdbc.update("""
                UPDATE game_players SET is_public = true, public_name = ?, public_slug = ?, consent_updated_at = ?
                WHERE id = ?""", name, slug, T0, playerId);
    }

    private void setParseIssues(String json) {
        jdbc.update("UPDATE game_messages SET parse_issues = CAST(? AS jsonb) WHERE discord_message_id = ?", json, MESSAGE);
    }

    private OffsetDateTime revisionAt(long messageId) {
        return jdbc.queryForObject("SELECT revision_at FROM game_messages WHERE discord_message_id = ?",
                OffsetDateTime.class, messageId);
    }

    private OffsetDateTime retainedAt(long resultId) {
        return jdbc.queryForObject("SELECT retained_at FROM game_results WHERE id = ?", OffsetDateTime.class, resultId);
    }

    /** Inserts a MapTap result with a SQL date literal, for dates Java's LocalDate can't express here. */
    private void insertMapTapWithDateLiteral(String dateLiteral, String key) {
        jdbc.update("""
                INSERT INTO game_results (discord_message_id, player_id, game, puzzle_kind, puzzle_key, puzzle_date,
                                          position, score, max_score, details, parser_version)
                VALUES (?, ?, 'maptap', 'date', ?, CAST(? AS date), 0, 821, 1000, '{}', 'maptap/1')""",
                MESSAGE, player, key, dateLiteral);
    }

    private void failure(long messageId, String code, int attempts, OffsetDateTime first, OffsetDateTime last) {
        jdbc.update("""
                INSERT INTO game_processing_failures (discord_message_id, discord_channel_id, error_code, attempts,
                                                      first_failed_at, last_failed_at)
                VALUES (?, ?, ?, ?, ?, ?)""", messageId, SCORES_CHANNEL, code, attempts, first, last);
    }
}
