package com.jake.api.memorycard;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.jake.api.gamestats.StatsException;

/**
 * Errors from the internal controllers as {@code {"error": code, "message": text}}. The text is
 * fixed: never the input, a Jackson message or a database message, which can quote values. An
 * unexpected exception is logged by class name and SQLState only.
 */
@RestControllerAdvice(assignableTypes = {IngestController.class, AdminController.class,
        InternalStatsController.class})
public class InternalErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(InternalErrorHandler.class);

    @ExceptionHandler(InternalApiException.class)
    ResponseEntity<Map<String, String>> refused(InternalApiException e) {
        return body(e.status(), e.code(), e.getMessage());
    }

    @ExceptionHandler(StatsException.class)
    ResponseEntity<Map<String, String>> statsRefused(StatsException e) {
        return body(e.status(), e.code(), e.getMessage());
    }

    @ExceptionHandler({IngestService.DatabaseUnavailableException.class, DataAccessResourceFailureException.class,
            TransientDataAccessResourceException.class, CannotCreateTransactionException.class})
    ResponseEntity<Map<String, String>> unavailable(Exception e) {
        return body(HttpStatus.SERVICE_UNAVAILABLE, "database_unavailable", "The database is unavailable; retry later.");
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class})
    ResponseEntity<Map<String, String>> malformed(Exception e) {
        return body(HttpStatus.BAD_REQUEST, "malformed_request", "The request is not valid.");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<Map<String, String>> mediaType(HttpMediaTypeNotSupportedException e) {
        return body(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported_media_type", "Send application/json.");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, String>> unexpected(Exception e) {
        log.error("memorycard internal request failed: {}", IngestService.describe(e));
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "internal_error", "The request failed.");
    }

    private static ResponseEntity<Map<String, String>> body(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(Map.of("error", code, "message", message));
    }
}
