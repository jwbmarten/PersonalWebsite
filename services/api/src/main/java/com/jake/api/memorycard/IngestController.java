package com.jake.api.memorycard;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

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
 * Memorycard's message endpoints (memorycard-design.md §8), behind {@link InternalTokenFilter}.
 * Spring maps routes without the {@code /api} prefix; Caddy never forwards {@code /api/internal*}.
 *
 * <p>Bodies are read as bytes and parsed with {@link StrictJson}. A structurally broken body
 * (unreadable JSON, a wrong type, an unknown field, a missing required field, an ID that is not
 * a positive decimal) is a 400 for the whole request: only a Memorycard bug produces one.
 * Everything about a message's content is answered per message instead.
 */
@RestController
@RequestMapping(path = "/internal/memorycard", produces = MediaType.APPLICATION_JSON_VALUE)
public class IngestController {

    static final int MAX_BATCH = 100;
    static final int MAX_BODY_BYTES = 1 << 20;
    private static final Pattern PARSER_SET_VERSION = Pattern.compile("[0-9A-Za-z][0-9A-Za-z.+_-]{0,63}");

    private final IngestService ingest;
    private final AdminService admin;
    private final StrictJson json;

    public IngestController(IngestService ingest, AdminService admin, ObjectMapper objectMapper) {
        this.ingest = ingest;
        this.admin = admin;
        this.json = new StrictJson(objectMapper);
    }

    @PutMapping(path = "/messages", consumes = MediaType.APPLICATION_JSON_VALUE)
    public IngestApi.BatchOutcome ingest(@RequestBody byte[] body) {
        IngestApi.Batch batch = json.read(limited(body), IngestApi.Batch.class);
        if (batch.parserSetVersion() == null || !PARSER_SET_VERSION.matcher(batch.parserSetVersion()).matches()
                || batch.messages() == null) {
            throw InternalApiException.badRequest("malformed_request");
        }
        if (batch.messages().size() > MAX_BATCH) {
            throw InternalApiException.tooLarge("batch_too_large");
        }
        List<IngestService.MessageInput> inputs = new ArrayList<>(batch.messages().size());
        for (IngestApi.Message message : batch.messages()) {
            inputs.add(input(message));
        }
        return new IngestApi.BatchOutcome(ingest.ingest(batch.parserSetVersion(), Boolean.TRUE.equals(batch.force()), inputs));
    }

    @PostMapping(path = "/messages/deletions", consumes = MediaType.APPLICATION_JSON_VALUE)
    public IngestApi.DeletionOutcomes deletions(@RequestBody byte[] body) {
        IngestApi.Deletions request = json.read(limited(body), IngestApi.Deletions.class);
        if (request.messageIds() == null || request.observedAt() == null || request.messageIds().contains(null)) {
            throw InternalApiException.badRequest("malformed_request");
        }
        if (request.messageIds().size() > MAX_BATCH) {
            throw InternalApiException.tooLarge("batch_too_large");
        }
        long channelId = InternalIds.parse(request.channelId());
        List<Long> ids = request.messageIds().stream().map(InternalIds::parse).toList();
        return new IngestApi.DeletionOutcomes(
                ingest.recordDeletions(channelId, ids, request.observedAt(), Boolean.TRUE.equals(request.force())));
    }

    /** Stored messages of a channel, IDs strictly between the optional bounds, oldest first. */
    @GetMapping("/messages")
    public IngestApi.StoredMessages list(@RequestParam String channelId,
                                         @RequestParam(required = false) String afterId,
                                         @RequestParam(required = false) String beforeId,
                                         @RequestParam(defaultValue = "500") int limit) {
        return admin.listMessages(InternalIds.parse(channelId), InternalIds.parseOptional(afterId),
                InternalIds.parseOptional(beforeId), limit);
    }

    @GetMapping("/messages/{messageId}")
    public AdminApi.Message message(@PathVariable String messageId) {
        return admin.message(InternalIds.parse(messageId));
    }

    private static byte[] limited(byte[] body) {
        if (body.length > MAX_BODY_BYTES) {
            throw InternalApiException.tooLarge("payload_too_large");
        }
        return body;
    }

    /** Structural checks only; the service answers everything else per message. */
    private static IngestService.MessageInput input(IngestApi.Message message) {
        if (message == null || message.postedAt() == null || message.results() == null || message.issues() == null
                || message.results().contains(null) || message.issues().contains(null)) {
            throw InternalApiException.badRequest("malformed_request");
        }
        for (IngestApi.Result result : message.results()) {
            if (result.game() == null || result.position() == null || result.puzzle() == null
                    || result.details() == null || result.parserVersion() == null
                    || result.warnings() == null || result.warnings().contains(null)) {
                throw InternalApiException.badRequest("malformed_request");
            }
        }
        for (IngestApi.Issue issue : message.issues()) {
            if (issue.game() == null || issue.position() == null || issue.severity() == null || issue.reason() == null) {
                throw InternalApiException.badRequest("malformed_request");
            }
        }
        return new IngestService.MessageInput(InternalIds.parse(message.messageId()), InternalIds.parse(message.channelId()),
                InternalIds.parse(message.authorId()), message.postedAt(), message.editedAt(), message.results(),
                message.issues(), message.authorName());
    }
}
