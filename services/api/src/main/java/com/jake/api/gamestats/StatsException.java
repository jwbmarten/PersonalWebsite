package com.jake.api.gamestats;

import org.springframework.http.HttpStatus;

/**
 * A refused statistics request: {@code {"error": code, "message": text}} with fixed text, never
 * the input. Used by the public controller and by the internal statistics endpoints.
 */
public class StatsException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    private StatsException(HttpStatus status, String code, String message) {
        super(message, null, false, false);
        this.status = status;
        this.code = code;
    }

    public static StatsException badRequest(String code) {
        return new StatsException(HttpStatus.BAD_REQUEST, code, "The request is not valid.");
    }

    public static StatsException notFound(String code) {
        return new StatsException(HttpStatus.NOT_FOUND, code, "Not found.");
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
