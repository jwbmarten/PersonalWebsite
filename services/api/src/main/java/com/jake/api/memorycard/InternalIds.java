package com.jake.api.memorycard;

import java.util.regex.Pattern;

/** Discord IDs arrive as decimal strings (JSON) and are positive {@code long}s (V4). */
final class InternalIds {

    private static final Pattern ID = Pattern.compile("[1-9][0-9]{0,18}");

    private InternalIds() {
    }

    /** The ID, or a 400 {@code invalid_id}. Never echoes the value. */
    static long parse(String value) {
        if (value == null || !ID.matcher(value).matches()) {
            throw InternalApiException.badRequest("invalid_id");
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw InternalApiException.badRequest("invalid_id");
        }
    }

    static Long parseOptional(String value) {
        return value == null ? null : parse(value);
    }
}
