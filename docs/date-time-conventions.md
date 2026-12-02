# Date and time conventions

These rules apply to this site and to Memorycard. They were adopted on 2026-12-02, after three timezone bugs were found:

- `/stats` labeled each day with the previous date.
- `/status` showed UTC times as if they were local.
- The blog post date appeared a day early for US visitors.

## The core rule: two different kinds of value

| Kind | Meaning | Example | Postgres | Java | Python | JSON |
| --- | --- | --- | --- | --- | --- | --- |
| **Instant** | A moment in time | when a message was posted | `TIMESTAMPTZ` | `Instant` (or `OffsetDateTime`) | aware `datetime` in UTC | `"2026-12-02T19:21:52.999Z"` |
| **Calendar date** | A day, with no time and no zone | a puzzle's date, an analytics day bucket | `DATE` | `LocalDate` | `date` | `"2026-12-02"` |

Never convert between the two implicitly. Converting an instant to a calendar date always needs an explicitly named timezone. A calendar date never goes through a timezone at all.

## Rules

1. **Storage.** Store instants as `TIMESTAMPTZ` and calendar dates as `DATE`. Never use `TIMESTAMP WITHOUT TIME ZONE`.
2. **Don't rely on default timezones.**
   - The API container runs in UTC, but `./mvnw test` runs in the WSL host's zone (America/New_York). The PostgreSQL JDBC driver also sets the database session's timezone from the JVM.
   - So never use `LocalDateTime` for moments, never call `LocalDate.now()` or `LocalDateTime.now()` without a zone, and never rely on the session `TimeZone`.
3. **Make SQL day buckets explicit.** For example, `to_char(created_at at time zone 'UTC', 'YYYY-MM-DD')` or `(posted_at at time zone :zone)::date`. Never `date_trunc('day', <timestamptz>)` without a zone. `StatsController.byDay` follows this rule.
4. **API format.**
   - Instants are ISO-8601 in UTC with `Z`, at millisecond precision (some browsers reject finer precision).
   - Calendar dates are `YYYY-MM-DD`.
   - Never send zone-less date-times or epoch numbers.
   - Each API contract states which day definition each date field uses.
5. **Frontend.** Use [`client/src/lib/dates.ts`](../client/src/lib/dates.ts):
   - Instants: `parseInstant`, then `formatLocalTime` or `toLocaleString`. These display in the viewer's timezone.
   - Calendar dates: `formatCalendarDate`. Never `new Date('YYYY-MM-DD')` followed by local getters or `toLocaleDateString()`, because the browser reads it as UTC midnight and shows the previous day west of UTC.
   - `parseInstant` treats zone-less ISO date-times as UTC. That keeps older API responses working; until the 2026-12 fix, `/system/*` sent UTC `LocalDateTime` values.
6. **Python (Memorycard).** Use only timezone-aware datetimes: `datetime.now(timezone.utc)`, and discord.py's `message.created_at` / `edited_at` (already UTC-aware). Serialize instants as UTC with a `Z` suffix and calendar dates with `date.isoformat()`. Never use naive datetimes.
7. **Reporting timezone.** Analytics "days" are **UTC days**. This was the existing behavior and is now explicit. Switching to a local reporting zone (for example America/New_York) is a deliberate, one-constant change and is an open decision. Any day, week or month window must name its zone in code.
8. **Games (Memorycard).** These rules are finalized in Phase 1 from real messages:
   - Keep two things strictly apart. **UTC timestamps** record when something happened (a message was posted or edited). A game's **canonical puzzle identity** is the puzzle number or identifier the game itself assigns, plus its canonical puzzle date. Results are identified, deduplicated and grouped by puzzle identity; timestamps never stand in for it.
   - A result's **puzzle date** is the game's own calendar date, stored as `DATE`. Where the game has a puzzle number, it is derived from that number and the game's epoch. It is never derived from the server clock or the viewer's timezone.
   - `posted_at` and `edited_at` are instants from Discord, used for ordering (for example, "first submission counts") and auditing.
   - Daily boards, winners and streaks are keyed by puzzle date.
   - Ranges such as "this week" or "this month" use one explicitly named reporting zone (open decision 5).
   - Games without puzzle numbers need a documented rule for which posting-time zone defines their day.
9. **Testing.**
   - Test date logic in several timezones on both sides of UTC, including the extremes (UTC−11 and UTC+14). See [`client/tests/dates.test.ts`](../client/tests/dates.test.ts).
   - In the backend, assert the serialized `Z` and the explicit SQL zone. See `SystemMetricsControllerTest` and `StatsControllerTest`.
