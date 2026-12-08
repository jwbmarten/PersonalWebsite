package com.jake.api.memorycard;

import java.time.Clock;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jake.api.gamestats.DateRange;
import com.jake.api.gamestats.GameStatsService;
import com.jake.api.gamestats.GamesTime;
import com.jake.api.gamestats.PlayerView;
import com.jake.api.gamestats.Ranking;
import com.jake.api.gamestats.Stats;
import com.jake.api.model.games.Game;
import com.jake.api.model.games.GameChannel;
import com.jake.api.repo.games.GameChannelRepository;
import com.jake.api.repo.games.GameFailureRepository;
import com.jake.api.repo.games.GamePlayerRepository;
import com.jake.api.repo.games.GameStatsRepository;

/**
 * Memorycard's recap, import-verification and owner statistics endpoints, behind
 * {@link InternalTokenFilter}. Population ALL: these responses carry Discord user IDs and are never
 * served publicly. Dates in paths are puzzle dates ({@code YYYY-MM-DD}).
 */
@RestController
@RequestMapping(path = "/internal/memorycard", produces = MediaType.APPLICATION_JSON_VALUE)
public class InternalStatsController {

    private static final int MAX_BODY_BYTES = 4 * 1024;

    private final RecapService recaps;
    private final GameStatsService stats;
    private final GameStatsRepository statsRepository;
    private final GameChannelRepository channels;
    private final GameFailureRepository failures;
    private final GamePlayerRepository players;
    private final Clock clock;
    private final StrictJson json;

    public InternalStatsController(RecapService recaps, GameStatsService stats, GameStatsRepository statsRepository,
                                   GameChannelRepository channels, GameFailureRepository failures, GamePlayerRepository players, Clock clock,
                                   ObjectMapper objectMapper) {
        this.recaps = recaps;
        this.stats = stats;
        this.statsRepository = statsRepository;
        this.channels = channels;
        this.failures = failures;
        this.players = players;
        this.clock = clock;
        this.json = new StrictJson(objectMapper);
    }

    // --- Recaps --------------------------------------------------------------------------------

    /** The recap's boards. Read-only: it neither claims nor checks the date, so it also serves previews. */
    @GetMapping("/recaps/{date}")
    public RecapApi.RecapData recapData(@PathVariable String date) {
        return recaps.data(DateRange.date(date));
    }

    @GetMapping("/recaps/{date}/state")
    public RecapApi.Recap recapState(@PathVariable String date, @RequestParam String channelId) {
        return recaps.state(DateRange.date(date), InternalIds.parse(channelId));
    }

    @PostMapping(path = "/recaps/{date}/claim", consumes = MediaType.APPLICATION_JSON_VALUE)
    public RecapApi.Claim claim(@PathVariable String date, @RequestBody byte[] body) {
        RecapApi.ClaimRequest request = read(body, RecapApi.ClaimRequest.class);
        return recaps.claim(DateRange.date(date), InternalIds.parse(request.channelId()), clock.instant());
    }

    @PostMapping(path = "/recaps/{date}/sending", consumes = MediaType.APPLICATION_JSON_VALUE)
    public RecapApi.Recap sending(@PathVariable String date, @RequestBody byte[] body) {
        RecapApi.SendingRequest request = read(body, RecapApi.SendingRequest.class);
        UUID token = token(request.claimToken());
        if (token == null) {
            throw InternalApiException.badRequest("claim_token_required");
        }
        return recaps.beginSending(DateRange.date(date), InternalIds.parse(request.channelId()), token, clock.instant());
    }

    @PutMapping(path = "/recaps/{date}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public RecapApi.Recap complete(@PathVariable String date, @RequestBody byte[] body) {
        RecapApi.Completion request = read(body, RecapApi.Completion.class);
        Long messageId = request.messageId() == null ? null : InternalIds.parse(request.messageId());
        return recaps.complete(DateRange.date(date), InternalIds.parse(request.channelId()), token(request.claimToken()),
                request.status(), messageId, clock.instant());
    }

    private static UUID token(String text) {
        if (text == null) {
            return null;
        }
        try {
            UUID token = UUID.fromString(text);
            if (!token.toString().equals(text)) {
                throw InternalApiException.badRequest("invalid_claim_token");
            }
            return token;
        } catch (IllegalArgumentException e) {
            throw InternalApiException.badRequest("invalid_claim_token");
        }
    }

    // --- Owner statistics and import verification ------------------------------------------------

    /**
     * The leaderboard for every player (population ALL), for the owner's spot checks; ranked like
     * the public one, by {@code ranking} (D125, default average as before).
     */
    @GetMapping("/stats/{game}/leaderboard")
    public Stats.Leaderboard<PlayerView.InternalPlayer> leaderboard(@PathVariable String game,
                                                                    @RequestParam(required = false) String from,
                                                                    @RequestParam(required = false) String to,
                                                                    @RequestParam(required = false) String ranking) {
        Game known = stats.game(game);
        return stats.leaderboard(known, DateRange.parse(from, to), GamesTime.reportingDate(clock.instant()),
                PlayerView.ALL, Ranking.parse(ranking));
    }

    /** Counted results of one channel (latest wins within the channel), for {@code import verify}. */
    @GetMapping("/channels/{channelId}/summary")
    @Transactional(readOnly = true)
    public RecapApi.ChannelSummary summary(@PathVariable String channelId) {
        long id = InternalIds.parse(channelId);
        GameChannel channel = channels.findById(id)
                .orElseThrow(() -> InternalApiException.notFound("channel_not_registered"));
        GameStatsRepository.ChannelSummary summary = statsRepository.channelSummary(id);
        long openFailures = failures.findOpen().stream().filter(f -> f.channelId() == id).count();
        return new RecapApi.ChannelSummary(Long.toString(id), channel.role().name().toLowerCase(java.util.Locale.ROOT),
                channel.windowStart(), channel.windowEnd(), summary.messages(), summary.activeResults(),
                summary.needsReview(), openFailures, summary.countedByGame(),
                summary.countedByPuzzle().stream().map(k -> new RecapApi.KeyCount(k.game(), k.key(), k.count())).toList(),
                summary.countedByPlayer().stream().map(k -> new RecapApi.KeyCount(k.game(), k.key(), k.count())).toList(),
                players.findErasedDiscordUserIds().stream().map(String::valueOf).toList());
    }

    private <T> T read(byte[] body, Class<T> type) {
        if (body.length > MAX_BODY_BYTES) {
            throw InternalApiException.tooLarge("payload_too_large");
        }
        return json.read(body, type);
    }
}
