package com.jake.api.gamestats;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Time for the games statistics and recaps (date-time conventions, rule 8; decision D5).
 * America/New_York is the games reporting zone: it defines "today", whether a streak is still
 * current, and which puzzle date a recap covers. Puzzle dates themselves never pass through it.
 * The clock is a bean so that controllers read it in one place; services take explicit instants
 * and dates, which keeps them deterministic in tests.
 */
@Configuration
public class GamesTime {

    /** The games reporting zone. Memorycard checks that its {@code RECAP_TZ} matches it. */
    public static final ZoneId REPORTING_ZONE = ZoneId.of("America/New_York");

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /** The calendar date of {@code now} in the reporting zone. */
    public static LocalDate reportingDate(Instant now) {
        return now.atZone(REPORTING_ZONE).toLocalDate();
    }
}
