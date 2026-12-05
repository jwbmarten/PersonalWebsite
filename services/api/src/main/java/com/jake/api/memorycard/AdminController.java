package com.jake.api.memorycard;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Memorycard's catalog, channel, player, result, failure and status endpoints, behind
 * {@link InternalTokenFilter}. Bodies are parsed with {@link StrictJson}.
 */
@RestController
@RequestMapping(path = "/internal/memorycard", produces = MediaType.APPLICATION_JSON_VALUE)
public class AdminController {

    private static final int MAX_BODY_BYTES = 64 * 1024;

    private final AdminService admin;
    private final StrictJson json;

    public AdminController(AdminService admin, ObjectMapper objectMapper) {
        this.admin = admin;
        this.json = new StrictJson(objectMapper);
    }

    @GetMapping("/games")
    public AdminApi.Games games() {
        return admin.games();
    }

    @GetMapping("/channels")
    public AdminApi.Channels channels() {
        return admin.channels();
    }

    @GetMapping("/channels/{channelId}")
    public AdminApi.Channel channel(@PathVariable String channelId) {
        return admin.channel(InternalIds.parse(channelId));
    }

    @PutMapping(path = "/channels/{channelId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AdminApi.Channel register(@PathVariable String channelId, @RequestBody byte[] body) {
        return admin.registerChannel(InternalIds.parse(channelId), read(body, AdminApi.ChannelRegistration.class));
    }

    @PutMapping(path = "/channels/{channelId}/checkpoint", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AdminApi.Channel checkpoint(@PathVariable String channelId, @RequestBody byte[] body) {
        AdminApi.Checkpoint request = read(body, AdminApi.Checkpoint.class);
        return admin.checkpoint(InternalIds.parse(channelId), InternalIds.parse(request.messageId()),
                Boolean.TRUE.equals(request.force()));
    }

    @PutMapping(path = "/channels/{channelId}/reactions-since", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AdminApi.Channel reactionsSince(@PathVariable String channelId, @RequestBody byte[] body) {
        return admin.reactionsSince(InternalIds.parse(channelId), read(body, AdminApi.ReactionsSince.class).reactionsSince());
    }

    @PostMapping("/channels/{channelId}/freeze")
    public AdminApi.Channel freeze(@PathVariable String channelId) {
        return admin.freeze(InternalIds.parse(channelId));
    }

    @GetMapping("/players")
    public AdminApi.Players players() {
        return admin.players();
    }

    @PutMapping(path = "/players/{discordUserId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AdminApi.Player player(@PathVariable String discordUserId, @RequestBody byte[] body) {
        return admin.updatePlayer(InternalIds.parse(discordUserId), read(body, AdminApi.PlayerUpdate.class));
    }

    @PostMapping(path = "/players/{discordUserId}/erase", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AdminApi.Erasure erase(@PathVariable String discordUserId, @RequestBody byte[] body) {
        return admin.erasePlayer(InternalIds.parse(discordUserId), read(body, AdminApi.PlayerErasure.class));
    }

    @PostMapping(path = "/results/{resultId}/exclude", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AdminApi.Result exclude(@PathVariable String resultId, @RequestBody byte[] body) {
        return admin.exclude(InternalIds.parse(resultId), read(body, AdminApi.Exclusion.class).reason());
    }

    @PostMapping("/results/{resultId}/include")
    public AdminApi.Result include(@PathVariable String resultId) {
        return admin.include(InternalIds.parse(resultId));
    }

    @PostMapping(path = "/failures", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AdminApi.Failure recordFailure(@RequestBody byte[] body) {
        AdminApi.FailureReport report = read(body, AdminApi.FailureReport.class);
        return admin.recordFailure(InternalIds.parse(report.messageId()), InternalIds.parse(report.channelId()),
                report.errorCode());
    }

    @GetMapping("/failures")
    public AdminApi.Failures failures(@RequestParam(defaultValue = "true") boolean open) {
        return admin.failures(open);
    }

    @GetMapping("/status")
    public AdminApi.Status status() {
        return admin.status();
    }

    private <T> T read(byte[] body, Class<T> type) {
        if (body.length > MAX_BODY_BYTES) {
            throw InternalApiException.tooLarge("payload_too_large");
        }
        return json.read(body, type);
    }
}
