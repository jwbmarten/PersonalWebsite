package com.jake.api.gamestats;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.regex.Pattern;

/**
 * A puzzle-date range from {@code from} and {@code to} query parameters, both inclusive. Both
 * absent means all time; an explicit range must have both, in order, and span at most
 * {@link #MAX_DAYS} days (design §9). Dates are strict {@code YYYY-MM-DD} calendar dates.
 */
public record DateRange(LocalDate from, LocalDate to) {

    public static final int MAX_DAYS = 366;
    public static final DateRange ALL_TIME = new DateRange(null, null);

    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    public static DateRange parse(String from, String to) {
        if (from == null && to == null) {
            return ALL_TIME;
        }
        if (from == null || to == null) {
            throw StatsException.badRequest("invalid_range");
        }
        LocalDate start = date(from);
        LocalDate end = date(to);
        if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) + 1 > MAX_DAYS) {
            throw StatsException.badRequest("invalid_range");
        }
        return new DateRange(start, end);
    }

    /** A strict calendar date, or a 400 {@code invalid_date}. */
    public static LocalDate date(String text) {
        if (text == null || !DATE.matcher(text).matches()) {
            throw StatsException.badRequest("invalid_date");
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw StatsException.badRequest("invalid_date");
        }
    }

    public boolean isAllTime() {
        return from == null;
    }
}
