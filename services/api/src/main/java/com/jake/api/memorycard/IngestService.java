package com.jake.api.memorycard;

import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.jake.api.model.games.Game;
import com.jake.api.model.games.GameChannel;
import com.jake.api.model.games.GameMessage;
import com.jake.api.model.games.GamePlayer;
import com.jake.api.model.games.GameResult;
import com.jake.api.model.games.NewGameMessage;
import com.jake.api.model.games.NewGameResult;
import com.jake.api.model.games.ParseIssue;
import com.jake.api.model.games.PuzzleId;
import com.jake.api.repo.games.GameCatalogRepository;
import com.jake.api.repo.games.GameChannelRepository;
import com.jake.api.repo.games.GameFailureRepository;
import com.jake.api.repo.games.GameMessageRepository;
import com.jake.api.repo.games.GamePlayerRepository;
import com.jake.api.repo.games.GameResultRepository;

/**
 * Whole-message reconciliation (memorycard-design.md §7, R1–R8 with amendments A1–A2) and
 * deletions (R5, D22), on top of the Phase 4a.1 repositories (D25).
 *
 * <p><b>Transactions.</b> Each message is one READ COMMITTED transaction, which commits before
 * its outcome is returned: the outcome, and so Memorycard's reactions, always describe committed
 * state. Deadlocks and serialization failures retry the whole message up to
 * {@value #MAX_ATTEMPTS} times. A database outage aborts the batch with
 * {@link DatabaseUnavailableException} (503), so Memorycard holds its checkpoint.
 *
 * <p><b>Serialization (D26).</b> Every transaction that changes a message first takes the
 * message's advisory lock ({@link GameMessageRepository#lock}). Ingestion and deletion of one
 * message therefore run one after the other, even before the message is stored: a deletion
 * that commits first makes the ingestion answer {@code deleted}; an ingestion that commits first
 * reported the state it committed, and the deletion then supersedes it.
 *
 * <p><b>Erased authors (V6).</b> Before it locks the message row, ingestion reads the author's
 * player row {@code FOR SHARE} ({@link GamePlayerRepository#findForIngest}); the owner's erasure
 * locks that row {@code FOR UPDATE} first. A message by an erased author is answered
 * {@code ignored} and nothing is stored, whether it is new, an edit, a replay, a reprocess or a
 * forced import. A new author is checked again after {@code findOrCreate}, which waits for a
 * concurrent erasure that is inserting the same user's row.
 *
 * <p><b>Automatic enrollment (D83).</b> After a message's transaction commits, a valid
 * submission in the scores channel enrolls its undecided author ({@link PlayerEnrollment}) in a
 * transaction of its own. It never changes the message's outcome.
 *
 * <p><b>Precision (D27).</b> Incoming instants are truncated to microseconds, PostgreSQL's
 * precision, before they are compared or stored, so the stale guard compares like with like.
 * {@code now()} is never used for precedence.
 *
 * <p><b>Privacy.</b> Logs carry message IDs, statuses, codes, exception class names and
 * SQLStates only: never user IDs, request or persistence records, or database messages.
 */
@Service
public class IngestService {

    static final int MAX_ATTEMPTS = 3;
    static final int MAX_POSITION = 999;

    private static final Logger log = LoggerFactory.getLogger(IngestService.class);

    /**
     * A message as the controller parsed it: IDs as positive longs, instants at µs precision.
     * {@code authorName} is optional and used only for enrollment ({@link PlayerEnrollment}).
     */
    public record MessageInput(long messageId, long channelId, long authorId, Instant postedAt, Instant editedAt,
                               List<IngestApi.Result> results, List<IngestApi.Issue> issues, String authorName) {

        public MessageInput {
            postedAt = micros(postedAt);
            editedAt = micros(editedAt);
            results = List.copyOf(results);
            issues = List.copyOf(issues);
        }

        public MessageInput(long messageId, long channelId, long authorId, Instant postedAt, Instant editedAt,
                            List<IngestApi.Result> results, List<IngestApi.Issue> issues) {
            this(messageId, channelId, authorId, postedAt, editedAt, results, issues, null);
        }
    }

    /** Outcomes after which a scores-channel author may be enrolled: the message holds a valid result. */
    private static final Set<String> ENROLLING_STATUSES = Set.of("created", "updated", "unchanged");

    /** The database is unreachable: the whole request gets 503 and nothing is half-reported. */
    public static class DatabaseUnavailableException extends RuntimeException {
        DatabaseUnavailableException() {
            super("The database is unavailable", null, false, false);
        }
    }

    /** A message the server refuses as a whole; rolls its transaction back. */
    private static final class Refused extends RuntimeException {
        private final String code;

        Refused(String code) {
            super(code, null, false, false);
            this.code = code;
        }
    }

    private final GameCatalogRepository catalog;
    private final GameChannelRepository channels;
    private final GamePlayerRepository players;
    private final GameMessageRepository messages;
    private final GameResultRepository results;
    private final GameFailureRepository failures;
    private final PlayerEnrollment enrollment;
    private final TransactionTemplate tx;

    public IngestService(GameCatalogRepository catalog, GameChannelRepository channels, GamePlayerRepository players,
                         GameMessageRepository messages, GameResultRepository results, GameFailureRepository failures,
                         PlayerEnrollment enrollment, PlatformTransactionManager transactionManager) {
        this.catalog = catalog;
        this.channels = channels;
        this.players = players;
        this.messages = messages;
        this.results = results;
        this.failures = failures;
        this.enrollment = enrollment;
        this.tx = new TransactionTemplate(transactionManager);
        // findOrCreate's fallback read relies on READ COMMITTED (D25); don't inherit a default.
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    static Instant micros(Instant instant) {
        return instant == null ? null : instant.truncatedTo(ChronoUnit.MICROS);
    }

    // --- Ingestion ---------------------------------------------------------------------------

    public List<IngestApi.Outcome> ingest(String parserSetVersion, boolean force, List<MessageInput> batch) {
        Catalog games = loadCatalog();
        Map<Long, Boolean> scoresChannels = new HashMap<>();
        List<IngestApi.Outcome> outcomes = new ArrayList<>(batch.size());
        for (MessageInput message : batch) {
            IngestApi.Outcome outcome = ingestOne(message, parserSetVersion, force, games);
            log.info("memorycard ingest message={} status={}{}", message.messageId(), outcome.status(),
                    outcome.error() == null ? "" : " error=" + outcome.error());
            if (enrolls(message, outcome) && scoresChannels.computeIfAbsent(message.channelId(), this::isScoresChannel)) {
                enrollment.enroll(message.messageId(), message.authorId(), message.authorName());
            }
            outcomes.add(outcome);
        }
        return outcomes;
    }

    /**
     * Automatic enrollment (D83) follows a committed, valid submission: a result confirmed in this
     * revision, with the author's Discord name. The channel must be the scores channel; the legacy
     * import never enrolls anyone.
     */
    private static boolean enrolls(MessageInput message, IngestApi.Outcome outcome) {
        return message.authorName() != null && outcome.error() == null && ENROLLING_STATUSES.contains(outcome.status())
                && !outcome.confirmedGames().isEmpty();
    }

    private boolean isScoresChannel(long channelId) {
        try {
            return channels.findById(channelId).map(channel -> channel.role() == GameChannel.Role.SCORES).orElse(false);
        } catch (RuntimeException e) {
            log.warn("memorycard enrollment channel lookup failed: {}", describe(e));
            return false;
        }
    }

    private IngestApi.Outcome ingestOne(MessageInput message, String parserSetVersion, boolean force, Catalog games) {
        String problem = contractProblem(message);
        if (problem != null) {
            return error(message.messageId(), problem, false);
        }
        try {
            return withRetry(message.messageId(), () -> tx.execute(status -> reconcile(message, parserSetVersion, force, games)));
        } catch (Refused refused) {
            return error(message.messageId(), refused.code, false);
        } catch (LockRetriesExhausted e) {
            return error(message.messageId(), "lock_conflict", true);
        } catch (DatabaseUnavailableException e) {
            throw e;
        } catch (RuntimeException e) {
            log.error("memorycard ingest message={} failed: {}", message.messageId(), describe(e));
            return error(message.messageId(), "internal_error", false);
        }
    }

    /**
     * The message-level contract, checked before anything is read: what only a Memorycard bug
     * could break. A violation refuses the whole message; nothing is stored.
     */
    static String contractProblem(MessageInput message) {
        if (message.editedAt() != null && message.editedAt().isBefore(message.postedAt())) {
            return "invalid_message";
        }
        for (IngestApi.Issue issue : message.issues()) {
            if (!"error".equals(issue.severity()) || !ReasonCodes.SLUG.matcher(issue.game()).matches()
                    || !validPosition(issue.position())) {
                return "invalid_message";
            }
            if (!ReasonCodes.PARSER_ERRORS.contains(issue.reason())) {
                return "unknown_reason_code";
            }
        }
        for (IngestApi.Result result : message.results()) {
            if (!ReasonCodes.SLUG.matcher(result.game()).matches() || !validPosition(result.position())) {
                return "invalid_message";
            }
            if (!ReasonCodes.PARSER_WARNINGS.containsAll(result.warnings())) {
                return "unknown_reason_code";
            }
        }
        return null;
    }

    private static boolean validPosition(Long position) {
        return position >= 0 && position <= MAX_POSITION;
    }

    private IngestApi.Outcome reconcile(MessageInput message, String parserSetVersion, boolean force, Catalog games) {
        long messageId = message.messageId();
        messages.lock(messageId);
        if (messages.isDeleted(messageId)) {
            failures.resolve(messageId); // nothing is left to retry
            return outcome(messageId, "deleted", GameSets.EMPTY, List.of(), null, false);
        }

        GameChannel channel = channels.findById(message.channelId()).orElseThrow(() -> new Refused("channel_not_registered"));
        if (channel.frozenAt() != null && !force) {
            throw new Refused("channel_frozen");
        }
        if ((channel.windowStart() != null && message.postedAt().isBefore(channel.windowStart()))
                || (channel.windowEnd() != null && !message.postedAt().isBefore(channel.windowEnd()))) {
            throw new Refused("outside_channel_window");
        }
        boolean react = channel.reactionsSince() != null && !message.postedAt().isBefore(channel.reactionsSince());
        Instant revision = message.editedAt() != null ? message.editedAt() : message.postedAt();

        // The author's row before any message row (lock order: message advisory lock, player, message).
        Optional<GamePlayer> knownAuthor = players.findForIngest(message.authorId());
        boolean authorErased = knownAuthor.isPresent() && knownAuthor.get().erasedAt() != null;

        Optional<GameMessage> stored = messages.findByIdForUpdate(messageId);
        if (stored.isEmpty() && authorErased) {
            failures.resolve(messageId); // nothing will ever be stored for this author
            return outcome(messageId, "ignored", GameSets.EMPTY, List.of(), revision, react);
        }
        if (stored.isPresent()) {
            GameMessage current = stored.get();
            Optional<GamePlayer> author = players.findByDiscordUserId(message.authorId());
            if (current.channelId() != message.channelId() || author.isEmpty()
                    || author.get().id() != current.playerId() || !current.postedAt().equals(message.postedAt())) {
                throw new Refused("message_conflict");
            }
            if (revision.isBefore(current.revisionAt())) {
                failures.resolve(messageId); // a newer revision is already reconciled
                List<GameResult> rows = results.findByMessage(messageId);
                return outcome(messageId, "stale", games.sets(rows, current.parseIssues()), List.of(),
                        current.revisionAt(), react);
            }
        } else if (message.results().isEmpty() && message.issues().isEmpty()) {
            failures.resolve(messageId);
            return outcome(messageId, "ignored", GameSets.EMPTY, List.of(), revision, react);
        }

        // Validate: a rejection becomes an error issue for its game (R4).
        List<ResultValidator.ValidResult> accepted = new ArrayList<>();
        List<IngestApi.Rejection> rejected = new ArrayList<>();
        List<ParseIssue> issues = new ArrayList<>();
        for (IngestApi.Issue issue : message.issues()) {
            issues.add(new ParseIssue(issue.game(), issue.position().intValue(), ParseIssue.Severity.ERROR, issue.reason()));
        }
        for (IngestApi.Result result : message.results()) {
            switch (ResultValidator.validate(result, games.bySlug.get(result.game()), message.postedAt())) {
                case ResultValidator.Accepted(ResultValidator.ValidResult valid) -> {
                    accepted.add(valid);
                    valid.warnings().forEach(code ->
                            issues.add(new ParseIssue(valid.game(), valid.position(), ParseIssue.Severity.WARNING, code)));
                }
                case ResultValidator.Rejected(String reason) -> {
                    int position = result.position().intValue();
                    rejected.add(new IngestApi.Rejection(result.game(), position, reason));
                    issues.add(new ParseIssue(result.game(), position, ParseIssue.Severity.ERROR, reason));
                }
            }
        }
        issues.sort(ISSUE_ORDER);
        List<ParseIssue> storedIssues = List.copyOf(issues);

        boolean created = stored.isEmpty();
        long playerId;
        List<GameResult> before;
        boolean changed;
        if (created) {
            playerId = players.findOrCreate(message.authorId()).id();
            if (knownAuthor.isEmpty() && players.findForIngest(message.authorId()).map(GamePlayer::erasedAt).isPresent()) {
                // A concurrent erasure created the author's row as erased; findOrCreate waited for it.
                failures.resolve(messageId);
                return outcome(messageId, "ignored", GameSets.EMPTY, List.of(), revision, react);
            }
            messages.insertIfAbsent(new NewGameMessage(messageId, message.channelId(), playerId, message.postedAt(),
                    message.editedAt(), storedIssues, parserSetVersion));
            before = List.of();
            changed = true;
        } else {
            GameMessage current = stored.get();
            playerId = current.playerId();
            before = results.findByMessage(messageId);
            changed = !Objects.equals(current.editedAt(), message.editedAt()) || !current.parseIssues().equals(storedIssues);
            if (changed || !current.parserSetVersion().equals(parserSetVersion)) {
                messages.updateRevision(messageId, message.editedAt(), storedIssues, parserSetVersion);
            }
        }

        Set<String> errorGames = storedIssues.stream()
                .filter(issue -> issue.severity() == ParseIssue.Severity.ERROR)
                .map(ParseIssue::game)
                .collect(Collectors.toSet());
        changed |= applyResults(messageId, playerId, before, accepted, errorGames);
        failures.resolve(messageId);

        List<GameResult> after = changed ? results.findByMessage(messageId) : before;
        GameSets sets = games.sets(after, storedIssues);
        String status;
        if (created) {
            status = "created";
        } else if (!games.sets(before, List.of()).active().isEmpty() && sets.active().isEmpty()) {
            status = "removed";
        } else {
            status = changed ? "updated" : "unchanged";
        }
        return outcome(messageId, status, sets, rejected, revision, react);
    }

    /**
     * R3 (c)–(d) with A2: refresh each incoming result by (game, puzzle); remove every other
     * result of the message, unless its game has an error issue in this revision, in which case
     * it is retained (keeping the first retention time). Writes only what differs, so a replay
     * changes nothing. Returns whether anything was written.
     */
    private boolean applyResults(long messageId, long playerId, List<GameResult> before,
                                 List<ResultValidator.ValidResult> accepted, Set<String> errorGames) {
        Map<String, GameResult> existing = new HashMap<>();
        before.forEach(row -> existing.put(key(row.game(), row.puzzle()), row));
        Set<String> incoming = new HashSet<>();
        boolean changed = false;
        for (ResultValidator.ValidResult valid : accepted) {
            String key = key(valid.game(), valid.puzzle());
            incoming.add(key);
            GameResult row = existing.get(key);
            if (row == null || !sameContent(row, valid)) {
                results.upsert(new NewGameResult(messageId, playerId, valid.game(), valid.puzzle(), valid.position(),
                        valid.metric(), valid.details(), valid.parserVersion()));
                changed = true;
            }
        }
        for (GameResult row : before) {
            if (incoming.contains(key(row.game(), row.puzzle())) || row.removedAt() != null) {
                continue;
            }
            if (errorGames.contains(row.game())) {
                if (row.retainedAt() == null) {
                    results.markRetained(row.id());
                    changed = true;
                }
            } else {
                results.markRemoved(row.id());
                changed = true;
            }
        }
        return changed;
    }

    /** Whether a stored row already equals the incoming result and is a current-revision row. */
    private static boolean sameContent(GameResult row, ResultValidator.ValidResult valid) {
        JsonNode details = valid.details();
        return row.retainedAt() == null && row.removedAt() == null
                && row.position() == valid.position()
                && row.metric().equals(valid.metric())
                && row.details().equals(details)
                && row.parserVersion().equals(valid.parserVersion());
    }

    private static String key(String game, PuzzleId puzzle) {
        return game + "\u0000" + puzzle.key();
    }

    static final Comparator<ParseIssue> ISSUE_ORDER = Comparator.comparingInt(ParseIssue::position)
            .thenComparing(ParseIssue::severity)
            .thenComparing(ParseIssue::game)
            .thenComparing(ParseIssue::reason);

    // --- Deletions (R5, D22, D26) ------------------------------------------------------------

    /**
     * Records tombstones for messages deleted in one channel, in one transaction, taking the
     * message locks in ascending order. In a {@code scores} channel any message ID gets a
     * tombstone (D22's narrow exception); in a {@code legacy} channel only a stored message of
     * that channel does. A frozen channel needs {@code force}.
     */
    public List<IngestApi.DeletionOutcome> recordDeletions(long channelId, List<Long> messageIds, Instant observedAt,
                                                           boolean force) {
        List<Long> ordered = messageIds.stream().distinct().sorted().toList();
        Instant observed = micros(observedAt);
        List<IngestApi.DeletionOutcome> outcomes = withRetry(channelId, () -> tx.execute(status -> {
            GameChannel channel = channels.findById(channelId)
                    .orElseThrow(() -> InternalApiException.notFound("channel_not_registered"));
            if (channel.frozenAt() != null && !force) {
                throw InternalApiException.conflict("channel_frozen", "The channel is frozen.");
            }
            List<IngestApi.DeletionOutcome> list = new ArrayList<>();
            for (long messageId : ordered) {
                messages.lock(messageId);
                Optional<GameMessage> stored = messages.findById(messageId);
                String result;
                if (stored.isPresent() && stored.get().channelId() != channelId) {
                    result = "channel_mismatch";
                } else if (stored.isEmpty() && channel.role() != GameChannel.Role.SCORES) {
                    result = "not_stored";
                } else {
                    result = messages.recordDeletion(messageId, observed) ? "deleted" : "already_deleted";
                    failures.resolve(messageId);
                }
                list.add(new IngestApi.DeletionOutcome(Long.toString(messageId), result));
            }
            return list;
        }));
        outcomes.forEach(outcome -> log.info("memorycard deletion message={} status={}", outcome.messageId(), outcome.status()));
        return outcomes;
    }

    // --- Transactions ------------------------------------------------------------------------

    private static final class LockRetriesExhausted extends RuntimeException {
        LockRetriesExhausted() {
            super("lock retries exhausted", null, false, false);
        }
    }

    /**
     * Runs {@code work} (one whole transaction), retrying deadlocks and serialization failures.
     * A database outage becomes {@link DatabaseUnavailableException}.
     */
    private <T> T withRetry(long id, Supplier<T> work) {
        for (int attempt = 1; ; attempt++) {
            try {
                return work.get();
            } catch (PessimisticLockingFailureException e) {
                log.warn("memorycard transaction for id={} hit a lock conflict ({}), attempt {} of {}",
                        id, describe(e), attempt, MAX_ATTEMPTS);
                if (attempt >= MAX_ATTEMPTS) {
                    throw new LockRetriesExhausted();
                }
            } catch (DataAccessResourceFailureException | TransientDataAccessResourceException
                     | CannotCreateTransactionException e) {
                log.error("memorycard database unavailable: {}", describe(e));
                throw new DatabaseUnavailableException();
            }
        }
    }

    /** An exception's class names and SQLState: never its message, which can quote values. */
    static String describe(Throwable e) {
        String sqlState = null;
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null) {
                sqlState = sql.getSQLState();
                break;
            }
        }
        return e.getClass().getSimpleName() + (sqlState == null ? "" : " sqlstate=" + sqlState);
    }

    // --- Outcomes and catalog ----------------------------------------------------------------

    private static IngestApi.Outcome outcome(long messageId, String status, GameSets sets,
                                             List<IngestApi.Rejection> rejected, Instant revisionAt, boolean react) {
        return new IngestApi.Outcome(Long.toString(messageId), status, sets.active(), sets.confirmed(), sets.retained(),
                List.copyOf(rejected), revisionAt, react, null, null);
    }

    private static IngestApi.Outcome error(long messageId, String code, boolean retryable) {
        return new IngestApi.Outcome(Long.toString(messageId), "error", List.of(), List.of(), List.of(), List.of(),
                null, false, code, retryable);
    }

    Catalog loadCatalog() {
        try {
            return new Catalog(catalog.findAll());
        } catch (DataAccessResourceFailureException | TransientDataAccessResourceException e) {
            log.error("memorycard database unavailable: {}", describe(e));
            throw new DatabaseUnavailableException();
        }
    }

    /** The game catalog for one request: lookups by slug, and catalog order for game sets. */
    static final class Catalog {
        final Map<String, Game> bySlug = new HashMap<>();
        final Comparator<String> order;

        Catalog(List<Game> games) {
            Map<String, Integer> rank = new HashMap<>();
            for (int i = 0; i < games.size(); i++) {
                bySlug.put(games.get(i).slug(), games.get(i));
                rank.put(games.get(i).slug(), i);
            }
            order = Comparator.<String>comparingInt(slug -> rank.getOrDefault(slug, Integer.MAX_VALUE))
                    .thenComparing(Comparator.naturalOrder());
        }

        GameSets sets(List<GameResult> rows, List<ParseIssue> issues) {
            return GameSets.of(rows, issues, order);
        }
    }
}
