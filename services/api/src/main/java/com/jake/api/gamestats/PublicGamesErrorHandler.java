package com.jake.api.gamestats;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Errors from the public games API as {@code {"error": code, "message": text}}, with fixed text
 * that never echoes the input, and {@code Cache-Control: no-store}. An unexpected exception is
 * logged by class name only.
 */
@RestControllerAdvice(assignableTypes = PublicGamesController.class)
public class PublicGamesErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(PublicGamesErrorHandler.class);

    /** A record, so the JSON field order is fixed: {@code error}, then {@code message}. */
    public record ErrorBody(String error, String message) {
    }

    @ExceptionHandler(StatsException.class)
    ResponseEntity<ErrorBody> refused(StatsException e) {
        return body(e.status(), e.code(), e.getMessage());
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ErrorBody> malformed(Exception e) {
        return body(HttpStatus.BAD_REQUEST, "invalid_parameter", "The request is not valid.");
    }

    @ExceptionHandler({DataAccessResourceFailureException.class, TransientDataAccessResourceException.class,
            CannotCreateTransactionException.class})
    ResponseEntity<ErrorBody> unavailable(Exception e) {
        return body(HttpStatus.SERVICE_UNAVAILABLE, "database_unavailable", "Statistics are unavailable; retry later.");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorBody> unexpected(Exception e) {
        log.error("games statistics request failed: {}", e.getClass().getSimpleName());
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "internal_error", "The request failed.");
    }

    private static ResponseEntity<ErrorBody> body(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new ErrorBody(code, message));
    }
}
