package com.jake.api.model.games;

import java.time.Instant;
import java.util.List;

/**
 * A stored {@code game_messages} row. {@code revisionAt} is {@code coalesce(editedAt, postedAt)},
 * computed by PostgreSQL. Precedence between messages uses {@code messageId}, never these times.
 */
public record GameMessage(
        long messageId,
        long channelId,
        long playerId,
        Instant postedAt,
        Instant editedAt,
        Instant revisionAt,
        List<ParseIssue> parseIssues,
        String parserSetVersion,
        Instant createdAt,
        Instant updatedAt) {

    public GameMessage {
        parseIssues = List.copyOf(parseIssues);
    }
}
