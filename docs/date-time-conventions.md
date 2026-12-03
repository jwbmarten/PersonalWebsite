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
7. **Reporting timezone.** Analytics "days" are **UTC days**. This was the existing behavior, is now explicit, and was confirmed in Phase 1 (decision D5). Games use America/New_York (rule 8). Any day, week or month window must name its zone in code.
8. **Games (Memorycard).** These were finalized in Phase 1. The full design is in [`memorycard-design.md`](memorycard-design.md) §5.
   - **Keep these apart:** UTC **instants** record when something happened. A game's **canonical puzzle identity** is the puzzle number, or the game's own puzzle date. Results are identified, deduplicated and grouped by puzzle identity; timestamps never stand in for it.
   - **Five separate values:**
     - puzzle identity (`puzzle_key`);
     - puzzle date (`DATE`);
     - submission time (`posted_at`);
     - edit time (`edited_at`);
     - ingestion time (`created_at`/`updated_at`).
   - **Puzzle dates per game:**
     - **MapTap** uses the player's *local* calendar day.
     - **GeoHistory** uses the *Eastern Time* day.
     - **Tradle** is identified by its number. Its date is derived at read time from the game's catalog epoch (#1 = 2022-03-07), so a correction never touches results.
       - The formula is verified for #1696–#1733; extrapolation beyond that range is provisional.
       - The number changes at midnight UTC: strongly supported by real data, but the exact rollover has not been directly observed. A Tradle puzzle date is therefore a UTC calendar day.
     - A puzzle date never passes through the server clock, the viewer's timezone, or a player's timezone setting (there is none).
   - **Year inference** (shares that omit the year) is a pure function of the month, the day, and the message's `posted_at`:
     - The candidate years are the ones before, of and after `posted_at`'s UTC year.
     - A candidate is accepted when it lies between `LATE_WINDOW_DAYS` (configurable, default 120) before `utc_date(posted_at)` and **one day after** it. The extra day covers players ahead of UTC, such as Berlin after midnight.
     - The Phase 3b dry run saw no late submissions, so the 120-day default is retained; that data does not establish that a shorter window would be enough.
     - The closest candidate wins.
     - If none fits, that is a reviewable error, not a guess.
     - Year inference never uses the ingestion date or the current date.
   - **`posted_at` orders submissions:** the **latest** posted submission for a player and puzzle counts (decision D2). `edited_at` only detects stale revisions; an edit never makes a submission newer.
   - **Daily boards, winners and streaks** are keyed by puzzle date (Tradle: by puzzle number).
   - **The games reporting zone is America/New_York.** It defines "today", ranges such as "this week" or "last 30 days", whether a streak is still current, and the recap day. It is named explicitly in code. Site analytics remain UTC days.
   - **Tests** cover posts from Europe/Berlin, America/New_York and America/Denver near midnight, across Dec 31 / Jan 1, Feb 29, and DST transitions (for the recap schedule).
9. **Testing.**
   - Test date logic in several timezones on both sides of UTC, including the extremes (UTC−11 and UTC+14). See [`client/tests/dates.test.ts`](../client/tests/dates.test.ts).
   - In the backend, assert the serialized `Z` and the explicit SQL zone. See `SystemMetricsControllerTest` and `StatsControllerTest`.
