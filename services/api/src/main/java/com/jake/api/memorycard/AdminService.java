package com.jake.api.memorycard;

import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.jake.api.model.games.GameChannel;
import com.jake.api.model.games.GameMessage;
import com.jake.api.model.games.GamePlayer;
import com.jake.api.model.games.GameResult;
import com.jake.api.model.games.NewGameChannel;
import com.jake.api.model.games.ProcessingFailure;
import com.jake.api.model.games.ResultMetric;
import com.jake.api.gamestats.GamesTime;
import com.jake.api.repo.games.GameChannelRepository;
import com.jake.api.repo.games.GameFailureRepository;
import com.jake.api.repo.games.GameMessageRepository;
import com.jake.api.repo.games.GamePlayerRepository;
import com.jake.api.repo.games.GameResultRepository;
import com.jake.api.repo.games.GameRecapRepository;
import com.jake.api.repo.games.GameStatusRepository;

/**
 * The internal endpoints other than ingestion: the catalog check, channel registration and
 * checkpoints (D28), players and consent (D7, D20), owner exclusion (R7), the failure ledger,
 * the reconciliation listing and status. Each method is one transaction.
 */
@Service
public class AdminService {

    /** Open failures with this many attempts are reported as needing the owner's attention. */
    static final int ATTENTION_ATTEMPTS = 5;
    static final int MAX_LISTING = 1000;
    static final int MAX_NAME_LENGTH = 40;
    static final int MAX_REASON_LENGTH = 200;

    private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");
    private static final Logger log = LoggerFactory.getLogger(AdminService.class);

    private final IngestService ingest;
    private final GameChannelRepository channels;
    private final GamePlayerRepository players;
    private final GameMessageRepository messages;
    private final GameResultRepository results;
    private final GameFailureRepository failures;
    private final GameStatusRepository status;
    private final GameRecapRepository recaps;

    public AdminService(IngestService ingest, GameChannelRepository channels, GamePlayerRepository players,
                        GameMessageRepository messages, GameResultRepository results, GameFailureRepository failures,
                        GameStatusRepository status, GameRecapRepository recaps) {
        this.ingest = ingest;
        this.channels = channels;
        this.players = players;
        this.messages = messages;
        this.results = results;
        this.failures = failures;
        this.status = status;
        this.recaps = recaps;
    }

    // --- Catalog -----------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public AdminApi.Games games() {
        List<AdminApi.GameEntry> games = ingest.loadCatalog().bySlug.values().stream()
                .sorted((a, b) -> Integer.compare(a.sortOrder(), b.sortOrder()))
                .map(game -> new AdminApi.GameEntry(game.slug(), game.displayName(), lower(game.puzzleKind()),
                        lower(game.primaryMetric()), game.active()))
                .toList();
        return new AdminApi.Games(games, new AdminApi.ReasonCodeLists(
                ReasonCodes.PARSER_ERRORS.stream().sorted().toList(),
                ReasonCodes.PARSER_WARNINGS.stream().sorted().toList(),
                ReasonCodes.REJECTIONS.stream().sorted().toList()), GamesTime.REPORTING_ZONE.getId());
    }

    // --- Channels ----------------------------------------------------------------------------

    /** Insert-only registration: an existing channel is returned unchanged, unless its role differs (409). */
    @Transactional
    public AdminApi.Channel registerChannel(long channelId, AdminApi.ChannelRegistration request) {
        GameChannel.Role role = role(request.role());
        if (request.windowStart() != null && request.windowEnd() != null
                && !request.windowEnd().isAfter(request.windowStart())) {
            throw InternalApiException.badRequest("invalid_window");
        }
        boolean created = channels.insertIfAbsent(new NewGameChannel(channelId, role,
                IngestService.micros(request.windowStart()), IngestService.micros(request.windowEnd()),
                IngestService.micros(request.reactionsSince())));
        GameChannel channel = channels.findById(channelId).orElseThrow();
        if (channel.role() != role) {
            throw InternalApiException.conflict("role_conflict", "The channel is registered with another role.");
        }
        return channel(channel, created);
    }

    @Transactional(readOnly = true)
    public AdminApi.Channel channel(long channelId) {
        return channel(requireChannel(channelId), null);
    }

    @Transactional(readOnly = true)
    public AdminApi.Channels channels() {
        return new AdminApi.Channels(channels.findAll().stream().map(channel -> channel(channel, null)).toList());
    }

    /** Monotonic unless {@code force} (D28). */
    @Transactional
    public AdminApi.Channel checkpoint(long channelId, long messageId, boolean force) {
        requireChannel(channelId);
        if (!channels.advanceCheckpoint(channelId, messageId, force)) {
            throw InternalApiException.conflict("checkpoint_regression", "The checkpoint cannot move backwards.");
        }
        return channel(requireChannel(channelId), null);
    }

    @Transactional
    public AdminApi.Channel reactionsSince(long channelId, Instant reactionsSince) {
        requireChannel(channelId);
        channels.setReactionsSince(channelId, IngestService.micros(reactionsSince));
        return channel(requireChannel(channelId), null);
    }

    @Transactional
    public AdminApi.Channel freeze(long channelId) {
        requireChannel(channelId);
        channels.freeze(channelId);
        return channel(requireChannel(channelId), null);
    }

    private GameChannel requireChannel(long channelId) {
        return channels.findById(channelId).orElseThrow(() -> InternalApiException.notFound("channel_not_registered"));
    }

    private static AdminApi.Channel channel(GameChannel channel, Boolean created) {
        return new AdminApi.Channel(Long.toString(channel.channelId()), lower(channel.role()), channel.windowStart(),
                channel.windowEnd(), channel.reactionsSince(), id(channel.checkpointMessageId()), channel.frozenAt(),
                created);
    }

    private static GameChannel.Role role(String role) {
        if ("scores".equals(role)) {
            return GameChannel.Role.SCORES;
        }
        if ("legacy".equals(role)) {
            return GameChannel.Role.LEGACY;
        }
        throw InternalApiException.badRequest("invalid_role");
    }

    // --- Players -----------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public AdminApi.Players players() {
        return new AdminApi.Players(players.findAll().stream().map(AdminService::player).toList());
    }

    /**
     * Records the owner's visibility decision, which automatic enrollment never overrides (D83).
     * The name is NFC-normalized and trimmed of all Unicode whitespace (V4 checks only ASCII
     * whitespace and the no-break space). A public player needs a name. Without a slug, a public
     * player keeps the one they have, or gets a generated, unique one ({@link PlayerNames}); a
     * given slug in use gets 409.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminApi.Player updatePlayer(long discordUserId, AdminApi.PlayerUpdate request) {
        if (request.isPublic() == null) {
            throw InternalApiException.badRequest("invalid_player");
        }
        String name = publicName(request.publicName());
        String slug = request.publicSlug();
        if (slug != null && (slug.length() > MAX_NAME_LENGTH || !SLUG.matcher(slug).matches())) {
            throw InternalApiException.badRequest("invalid_slug");
        }
        if (request.isPublic() && name == null) {
            throw InternalApiException.badRequest("public_requires_name");
        }
        // Before any player row is locked, like automatic enrollment (GamePlayerRepository).
        players.lockIdentities();
        if (request.isPublic() && slug == null) {
            slug = players.findByDiscordUserId(discordUserId).map(GamePlayer::publicSlug).orElse(null);
            if (slug == null) {
                slug = PlayerNames.uniqueSlug(PlayerNames.slug(name),
                        new HashSet<>(players.identitiesExcept(discordUserId).slugs()));
            }
        }
        try {
            return player(players.updateVisibility(discordUserId, request.isPublic(), name, slug)
                    .orElseThrow(() -> InternalApiException.conflict("player_erased",
                            "This player was erased; their identity cannot be changed or republished.")));
        } catch (DuplicateKeyException e) {
            throw InternalApiException.conflict("slug_taken", "Another player has this slug.");
        }
    }

    /**
     * Personal-data erasure (V6, D65): deletes the player's messages, results and their failure
     * records and keeps only the Discord user ID with {@code erased_at}, so ingestion refuses the
     * author from then on. One READ COMMITTED transaction: it either happens completely or not at
     * all. Idempotent. Logs the internal row ID and counts only.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminApi.Erasure erasePlayer(long discordUserId, AdminApi.PlayerErasure request) {
        if (request.confirm() == null || !request.confirm().equals(Long.toString(discordUserId))) {
            throw InternalApiException.badRequest("erasure_not_confirmed");
        }
        GamePlayerRepository.Erasure erased = players.erase(discordUserId);
        log.info("memorycard player erased row={} alreadyErased={} messages={} results={} failures={}",
                erased.playerId(), erased.alreadyErased(), erased.messages(), erased.results(), erased.failures());
        return new AdminApi.Erasure(Long.toString(discordUserId), erased.alreadyErased(), erased.messages(),
                erased.results(), erased.failures(), erased.erasedAt());
    }

    /** NFC, trimmed of every Unicode whitespace, 1–40 code points, no control or format characters. */
    static String publicName(String raw) {
        if (raw == null) {
            return null;
        }
        String name = strip(Normalizer.normalize(raw, Normalizer.Form.NFC));
        int length = name.codePointCount(0, name.length());
        boolean printable = name.codePoints().noneMatch(cp -> {
            int type = Character.getType(cp);
            return type == Character.CONTROL || type == Character.LINE_SEPARATOR
                    || type == Character.PARAGRAPH_SEPARATOR || (type == Character.FORMAT && cp != 0x200D);
        });
        if (length < 1 || length > MAX_NAME_LENGTH || !printable) {
            throw InternalApiException.badRequest("invalid_name");
        }
        return name;
    }

    private static String strip(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && isSpace(text.codePointAt(start))) {
            start += Character.charCount(text.codePointAt(start));
        }
        while (end > start && isSpace(text.codePointBefore(end))) {
            end -= Character.charCount(text.codePointBefore(end));
        }
        return text.substring(start, end);
    }

    private static boolean isSpace(int cp) {
        return Character.isWhitespace(cp) || Character.isSpaceChar(cp) || cp == 0x200B || cp == 0xFEFF;
    }

    private static AdminApi.Player player(GamePlayer player) {
        return new AdminApi.Player(Long.toString(player.discordUserId()), player.isPublic(), player.publicName(),
                player.publicSlug(), player.consentUpdatedAt(), player.erasedAt());
    }

    // --- Messages and results ----------------------------------------------------------------

    /** Stored messages of a channel without a tombstone, oldest first, with their game sets. */
    @Transactional(readOnly = true)
    public IngestApi.StoredMessages listMessages(long channelId, Long afterId, Long beforeId, int limit) {
        if (limit < 1 || limit > MAX_LISTING) {
            throw InternalApiException.badRequest("invalid_limit");
        }
        GameChannel channel = requireChannel(channelId);
        IngestService.Catalog catalog = ingest.loadCatalog();
        List<GameMessage> stored = messages.listByChannel(channelId, afterId, beforeId, limit);
        Map<Long, List<GameResult>> byMessage = results.findByMessages(stored.stream().map(GameMessage::messageId).toList())
                .stream().collect(Collectors.groupingBy(GameResult::messageId));
        List<IngestApi.StoredMessage> listed = new ArrayList<>(stored.size());
        for (GameMessage message : stored) {
            GameSets sets = catalog.sets(byMessage.getOrDefault(message.messageId(), List.of()), message.parseIssues());
            boolean react = channel.reactionsSince() != null && !message.postedAt().isBefore(channel.reactionsSince());
            listed.add(new IngestApi.StoredMessage(Long.toString(message.messageId()), message.postedAt(),
                    message.revisionAt(), sets.active(), sets.confirmed(), sets.retained(),
                    GameSets.needsReview(sets, message.parseIssues()), react));
        }
        return new IngestApi.StoredMessages(listed);
    }

    @Transactional(readOnly = true)
    public AdminApi.Message message(long messageId) {
        GameMessage message = messages.findById(messageId).orElseThrow(() -> InternalApiException.notFound("message_not_stored"));
        List<GameResult> rows = results.findByMessage(messageId);
        boolean deleted = messages.isDeleted(messageId);
        GameSets sets = deleted ? GameSets.EMPTY : ingest.loadCatalog().sets(rows, message.parseIssues());
        return new AdminApi.Message(Long.toString(messageId), Long.toString(message.channelId()), message.postedAt(),
                message.editedAt(), message.revisionAt(), message.parserSetVersion(), deleted, message.parseIssues(),
                rows.stream().map(AdminService::result).toList(), sets.active(), sets.confirmed(), sets.retained());
    }

    /** R7: an owner-only manual exclusion, with a reason. */
    @Transactional
    public AdminApi.Result exclude(long resultId, String reason) {
        String text = reason == null ? "" : strip(Normalizer.normalize(reason, Normalizer.Form.NFC));
        if (text.isEmpty() || text.codePointCount(0, text.length()) > MAX_REASON_LENGTH
                || text.codePoints().anyMatch(cp -> Character.getType(cp) == Character.CONTROL)) {
            throw InternalApiException.badRequest("invalid_reason");
        }
        if (!results.exclude(resultId, text)) {
            throw InternalApiException.notFound("result_not_found");
        }
        return result(results.findById(resultId).orElseThrow());
    }

    @Transactional
    public AdminApi.Result include(long resultId) {
        if (!results.include(resultId)) {
            throw InternalApiException.notFound("result_not_found");
        }
        return result(results.findById(resultId).orElseThrow());
    }

    private static AdminApi.Result result(GameResult row) {
        Integer score = null;
        Integer maxScore = null;
        Boolean solved = null;
        Integer attempts = null;
        Integer maxAttempts = null;
        switch (row.metric()) {
            case ResultMetric.Score s -> {
                score = s.score();
                maxScore = s.maxScore();
            }
            case ResultMetric.Attempts a -> {
                solved = a.solved();
                attempts = a.attempts();
                maxAttempts = a.maxAttempts();
            }
        }
        return new AdminApi.Result(Long.toString(row.id()), row.game(), row.puzzle().key(), row.position(), score,
                maxScore, solved, attempts, maxAttempts, row.parserVersion(), row.retainedAt(), row.removedAt(),
                row.excludedAt(), row.excludedReason());
    }

    // --- Failures and status -----------------------------------------------------------------

    @Transactional
    public AdminApi.Failure recordFailure(long messageId, long channelId, String errorCode) {
        if (errorCode == null || !ReasonCodes.CODE.matcher(errorCode).matches()) {
            throw InternalApiException.badRequest("invalid_error_code");
        }
        requireChannel(channelId);
        return failure(failures.record(messageId, channelId, errorCode));
    }

    @Transactional(readOnly = true)
    public AdminApi.Failures failures(boolean openOnly) {
        return new AdminApi.Failures((openOnly ? failures.findOpen() : failures.findAll()).stream()
                .map(AdminService::failure).toList());
    }

    private static AdminApi.Failure failure(ProcessingFailure failure) {
        return new AdminApi.Failure(Long.toString(failure.messageId()), Long.toString(failure.channelId()),
                failure.errorCode(), failure.attempts(), failure.firstFailedAt(), failure.lastFailedAt(),
                failure.resolvedAt(), failure.resolvedAt() == null && failure.attempts() >= ATTENTION_ATTEMPTS);
    }

    @Transactional(readOnly = true)
    public AdminApi.Status status() {
        Map<Long, GameChannel> byId = channels.findAll().stream()
                .collect(Collectors.toMap(GameChannel::channelId, Function.identity()));
        List<AdminApi.ChannelStatus> perChannel = status.channelCounts().stream().map(counts -> {
            GameChannel channel = byId.get(counts.channelId());
            return new AdminApi.ChannelStatus(Long.toString(counts.channelId()), lower(channel.role()),
                    id(channel.checkpointMessageId()), id(counts.newestResultMessageId()), counts.messages(),
                    counts.needsReview(), channel.reactionsSince(), channel.frozenAt());
        }).toList();
        GameStatusRepository.Totals totals = status.totals(ATTENTION_ATTEMPTS);
        return new AdminApi.Status(perChannel, totals.countedResults(), totals.activeResults(), totals.tombstones(),
                totals.openFailures(), totals.failuresNeedingAttention(),
                recaps.findUnresolved().stream().map(RecapService::recap).toList());
    }

    // --- Helpers -----------------------------------------------------------------------------

    private static String id(Long value) {
        return value == null ? null : Long.toString(value);
    }

    private static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }
}
