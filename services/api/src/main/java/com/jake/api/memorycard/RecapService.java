package com.jake.api.memorycard;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.jake.api.gamestats.GameStatsService;
import com.jake.api.gamestats.GamesTime;
import com.jake.api.gamestats.Medals;
import com.jake.api.gamestats.PlayerView;
import com.jake.api.gamestats.Stats;
import com.jake.api.model.games.Game;
import com.jake.api.model.games.GameChannel;
import com.jake.api.model.games.GameRecap;
import com.jake.api.repo.games.GameCatalogRepository;
import com.jake.api.repo.games.GameChannelRepository;
import com.jake.api.repo.games.GameRecapRepository;

/**
 * Daily recap data and posting state (D9; design §11). Duplicates are prevented on a best-effort,
 * at-most-once basis: there is no exactly-once guarantee across Discord and PostgreSQL.
 *
 * <ul>
 *   <li><b>Claim and lease:</b> one holder at a time; another caller is {@code busy} until the
 *       lease ({@link #LEASE}) expires, then takes over with a new token. The first claim time and
 *       any send start survive takeovers, so recovery searches Discord from the earliest
 *       unresolved claim.</li>
 *   <li><b>Sending:</b> the holder must move the recap to {@code sending} with its current token
 *       and an unexpired lease before it posts; that renews the lease.</li>
 *   <li><b>Completion:</b> {@code posted} reports a real Discord message, so it is accepted from
 *       any holder while the recap is open, and a second, different message is refused (409
 *       {@code recap_already_posted}) and logged. {@code skipped_empty} and {@code missed} need
 *       the current token; {@code skipped_empty} is refused once a send may have happened.</li>
 *   <li><b>No historical recaps:</b> a claim is accepted only for the registered, unfrozen scores
 *       channel with {@code reactions_since} set (go-live), and only for New York yesterday by the
 *       server clock, never before the New York date of {@code reactions_since}.</li>
 * </ul>
 *
 * Methods take {@code now} from the controller's clock. Logs carry dates, statuses and message
 * IDs only.
 */
@Service
public class RecapService {

    public static final Duration LEASE = Duration.ofMinutes(10);

    private static final Logger log = LoggerFactory.getLogger(RecapService.class);

    private final GameRecapRepository recaps;
    private final GameChannelRepository channels;
    private final GameCatalogRepository catalog;
    private final GameStatsService stats;

    public RecapService(GameRecapRepository recaps, GameChannelRepository channels, GameCatalogRepository catalog,
                        GameStatsService stats) {
        this.recaps = recaps;
        this.channels = channels;
        this.catalog = catalog;
        this.stats = stats;
    }

    // --- Data ----------------------------------------------------------------------------------

    /**
     * Every game's board for the puzzle date and the medals earned on it, population ALL (recaps
     * include everyone, D7). One repeatable-read snapshot, so the medals always come from the
     * same results as the boards.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RecapApi.RecapData data(LocalDate date) {
        Map<String, String> names = new java.util.HashMap<>();
        for (Game game : catalog.findAll()) {
            names.put(game.slug(), game.displayName());
        }
        var games = stats.daily(date, PlayerView.ALL).boards().stream().map(board -> new RecapApi.RecapGame(
                board.game(), names.get(board.game()), board.puzzleKey(), board.participants(), board.competitive(),
                board.group(), board.entries().stream().map(RecapService::entry).toList())).toList();
        return new RecapApi.RecapData(date, GamesTime.REPORTING_ZONE.getId(), games, medals(date, games));
    }

    /**
     * The medals earned on {@code date} (D120, D121), ordered by each player's first win in the
     * recap's games, a multikill before a spree. Only wins from {@link Medals#ELIGIBLE_FROM} count
     * (D122), the same cutoff as the public Medal Chest, so a date before it has an empty list. A database error propagates like any read of the
     * day (Memorycard retries); any other error is logged and gives null, so a medals bug never
     * holds the recap back. Logs carry the date and the exception's type only.
     */
    private List<RecapApi.RecapMedal> medals(LocalDate date, List<RecapApi.RecapGame> games) {
        GameStatsService.MedalInput<PlayerView.InternalPlayer> input = stats.medalInput(PlayerView.ALL);
        try {
            Map<String, Integer> firstWin = new java.util.HashMap<>();
            for (RecapApi.RecapGame game : games) {
                for (RecapApi.RecapEntry entry : game.entries()) {
                    if (entry.winner()) {
                        firstWin.putIfAbsent(entry.discordUserId(), firstWin.size());
                    }
                }
            }
            List<RecapApi.RecapMedal> medals = new ArrayList<>();
            for (Medals.Award award : Medals.awards(input.wins())) {
                if (award.date().equals(date)) {
                    Medals.Medal medal = award.medal();
                    medals.add(new RecapApi.RecapMedal(input.players().get(award.playerId()).discordUserId(),
                            medal.key(), medal.name(), medal.kind().code(), award.value()));
                }
            }
            // A stable sort: awards are already a multikill before a spree for each player.
            medals.sort(Comparator.comparingInt(m -> firstWin.getOrDefault(m.discordUserId(), Integer.MAX_VALUE)));
            return medals;
        } catch (RuntimeException e) {
            log.error("memorycard recap date={} medals unavailable after an unexpected {}", date,
                    e.getClass().getSimpleName());
            return null;
        }
    }

    private static RecapApi.RecapEntry entry(Stats.BoardEntry<PlayerView.InternalPlayer> e) {
        return new RecapApi.RecapEntry(e.rank(), e.winner(), e.player().discordUserId(), e.score(), e.maxScore(),
                e.solved(), e.attempts(), e.maxAttempts());
    }

    // --- Claims --------------------------------------------------------------------------------

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RecapApi.Claim claim(LocalDate date, long channelId, Instant now) {
        GameChannel channel = channels.findById(channelId)
                .orElseThrow(() -> InternalApiException.notFound("channel_not_registered"));
        checkAllowed(channel, date, now);
        UUID token = UUID.randomUUID();
        Instant leasedUntil = now.plus(LEASE);
        if (recaps.insertClaimIfAbsent(date, channelId, token, now, leasedUntil)) {
            log.info("memorycard recap date={} claimed", date);
            return new RecapApi.Claim("claimed", "claimed", token.toString(), now, leasedUntil, false, false, null);
        }
        GameRecap recap = recaps.findForUpdate(date, channelId).orElseThrow();
        if (recap.status().finished()) {
            return new RecapApi.Claim("done", code(recap.status()), null, null, null, null, null,
                    recap.messageId() == null ? null : Long.toString(recap.messageId()));
        }
        if (now.isBefore(recap.leasedUntil())) {
            return new RecapApi.Claim("busy", code(recap.status()), null, null, recap.leasedUntil(), null, null, null);
        }
        recaps.takeOver(date, channelId, token, now, leasedUntil);
        boolean sendAttempted = recap.sendStartedAt() != null;
        log.info("memorycard recap date={} taken over (claim {}, send attempted: {})", date, recap.claimCount() + 1,
                sendAttempted);
        return new RecapApi.Claim("claimed", "claimed", token.toString(), recap.firstClaimedAt(), leasedUntil,
                sendAttempted, true, null);
    }

    private static void checkAllowed(GameChannel channel, LocalDate date, Instant now) {
        if (channel.role() != GameChannel.Role.SCORES) {
            throw InternalApiException.conflict("recap_channel_not_scores", "Recaps are posted in the scores channel only.");
        }
        if (channel.frozenAt() != null) {
            throw InternalApiException.conflict("recap_channel_frozen", "The channel is frozen.");
        }
        if (channel.reactionsSince() == null) {
            throw InternalApiException.conflict("recaps_not_enabled", "Live features are not enabled for the channel.");
        }
        LocalDate yesterday = GamesTime.reportingDate(now).minusDays(1);
        if (!date.equals(yesterday) || date.isBefore(GamesTime.reportingDate(channel.reactionsSince()))) {
            throw InternalApiException.conflict("recap_date_not_allowed",
                    "Only yesterday's recap (America/New_York) after go-live can be claimed.");
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RecapApi.Recap beginSending(LocalDate date, long channelId, UUID token, Instant now) {
        GameRecap recap = recaps.findForUpdate(date, channelId)
                .orElseThrow(() -> InternalApiException.notFound("recap_not_claimed"));
        if (recap.status().finished()) {
            throw InternalApiException.conflict("recap_finished", "The recap is already finished.");
        }
        if (!recap.claimToken().equals(token)) {
            throw InternalApiException.conflict("claim_superseded", "Another holder has the claim.");
        }
        if (!now.isBefore(recap.leasedUntil())) {
            throw InternalApiException.conflict("claim_expired", "The claim's lease has expired.");
        }
        recaps.startSending(date, channelId, now, now.plus(LEASE));
        log.info("memorycard recap date={} sending", date);
        return recap(recaps.find(date, channelId).orElseThrow());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RecapApi.Recap complete(LocalDate date, long channelId, UUID token, String status, Long messageId,
                                   Instant now) {
        GameRecap recap = recaps.findForUpdate(date, channelId)
                .orElseThrow(() -> InternalApiException.notFound("recap_not_claimed"));
        GameRecap.Status target = switch (status == null ? "" : status) {
            case "posted" -> GameRecap.Status.POSTED;
            case "skipped_empty" -> GameRecap.Status.SKIPPED_EMPTY;
            case "missed" -> GameRecap.Status.MISSED;
            default -> throw InternalApiException.badRequest("invalid_status");
        };
        if (target == GameRecap.Status.POSTED) {
            if (messageId == null) {
                throw InternalApiException.badRequest("message_id_required");
            }
            if (recap.status() == GameRecap.Status.POSTED) {
                if (!messageId.equals(recap.messageId())) {
                    log.warn("memorycard recap date={} already posted as message={}; another post reported: message={}",
                            date, recap.messageId(), messageId);
                    throw InternalApiException.conflict("recap_already_posted", "A different recap message is recorded.");
                }
                return recap(recap);
            }
            if (recap.status().finished()) {
                log.warn("memorycard recap date={} is {} but a post was reported: message={}", date,
                        code(recap.status()), messageId);
                throw InternalApiException.conflict("recap_finished", "The recap is already finished.");
            }
        } else {
            if (token == null) {
                throw InternalApiException.badRequest("claim_token_required");
            }
            if (messageId != null) {
                throw InternalApiException.badRequest("unexpected_message_id");
            }
            if (recap.status() == target && recap.claimToken().equals(token)) {
                return recap(recap);
            }
            if (recap.status().finished()) {
                throw InternalApiException.conflict("recap_finished", "The recap is already finished.");
            }
            if (!recap.claimToken().equals(token)) {
                throw InternalApiException.conflict("claim_superseded", "Another holder has the claim.");
            }
            if (target == GameRecap.Status.SKIPPED_EMPTY && recap.sendStartedAt() != null) {
                throw InternalApiException.conflict("recap_send_attempted", "A send may have happened: not empty.");
            }
        }
        recaps.complete(date, channelId, target, messageId, now);
        log.info("memorycard recap date={} {}{}", date, code(target),
                messageId == null ? "" : " message=" + messageId);
        return recap(recaps.find(date, channelId).orElseThrow());
    }

    @Transactional(readOnly = true)
    public RecapApi.Recap state(LocalDate date, long channelId) {
        return recap(recaps.find(date, channelId).orElseThrow(() -> InternalApiException.notFound("recap_not_claimed")));
    }

    static RecapApi.Recap recap(GameRecap r) {
        return new RecapApi.Recap(r.recapDate(), Long.toString(r.channelId()), code(r.status()), r.firstClaimedAt(),
                r.claimedAt(), r.leasedUntil(), r.claimCount(), r.sendStartedAt(),
                r.messageId() == null ? null : Long.toString(r.messageId()), r.completedAt());
    }

    private static String code(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }
}
