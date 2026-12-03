package com.jake.api.memorycard;

import org.springframework.http.HttpStatus;

/**
 * A refused internal API request. It becomes {@code {"error": code, "message": text}}, where the
 * message is fixed text chosen here, never input or a database message.
 */
public class InternalApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public InternalApiException(HttpStatus status, String code, String message) {
        super(message, null, false, false);
        this.status = status;
        this.code = code;
    }

    public static InternalApiException badRequest(String code) {
        return new InternalApiException(HttpStatus.BAD_REQUEST, code, "The request is not valid.");
    }

    public static InternalApiException notFound(String code) {
        return new InternalApiException(HttpStatus.NOT_FOUND, code, "No such record.");
    }

    public static InternalApiException tooLarge(String code) {
        return new InternalApiException(HttpStatus.PAYLOAD_TOO_LARGE, code, "The request is too large.");
    }

    public static InternalApiException conflict(String code, String message) {
        return new InternalApiException(HttpStatus.CONFLICT, code, message);
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
