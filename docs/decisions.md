# Decision log

Agreed decisions, with dates, and open decisions with the phase each is due by. Update this file whenever a decision is made or changed. See [`integration-plan.md`](integration-plan.md) for context.

## Agreed

| Date | Decision |
| --- | --- |
| 2026-12-02 | Memorycard is a separate **private** repository (`~/dev/discord-memorycard`) with its own docs, dependencies, tests, environment, and Docker config. This repository stays public. |
| 2026-12-02 | Memorycard uses **Python, uv, and discord.py**. |
| 2026-12-02 | Reuse the existing **Spring Boot API and PostgreSQL** database (Flyway migrations, existing tables and analytics preserved). No separate web backend or database server. |
| 2026-12-02 | The bot sends results to **token-protected `/internal/**` endpoints** over the website's Docker network. It never holds database credentials. **Caddy blocks `/api/internal/*`**. |
| 2026-12-02 | Restart recovery separates the **processing checkpoint** from the **latest stored result**. It handles missed edits, deletions, failed processing, and previously unrecognized messages, and provides a safe, idempotent **manual reprocessing** command. |
| 2026-12-02 | **Parsers are validated against real channel history before the database schema is finalized.** Unrelated conversation is never stored permanently, and real private message history is never committed to either repository. |
| 2026-12-02 | Features stay **independently deployable**, but phases are not deployed one by one. The **complete system is tested locally first**, and the owner decides when to deploy. |
| 2026-12-02 | Automated tests focus on **regression coverage for whatever upcoming work affects**. No exhaustive retroactive testing or refactoring. |
| 2026-12-02 | The visual identity is **fully open to change** (colors, typography, headline, layout, logo). No design decisions are locked in before exploring them together in D1. The stack stays React + Vite + Tailwind 4 (no Astro migration). |
| 2026-12-02 | **Dashboard visibility, player identities, and consent** are decided before any real results are published publicly. |
| 2026-12-02 | Phase 0: Recharts moved from a root npm package into `client/` (same version, 3.3.0). `*:Zone.Identifier` sidecars removed and gitignored. |
| 2026-12-02 | A baseline correctness pass runs before Phase 1, as a separate commit. It fixes the `/stats` and post date labels, the `/status` UTC/local labels, and the invalid-input 500s on `/track` and `/stats/*`, with targeted regression tests (resolves the former open decision 16). |
| 2026-12-02 | **Date and time conventions** are adopted ([`date-time-conventions.md`](date-time-conventions.md)): instants are UTC `TIMESTAMPTZ`/`Instant`/ISO `...Z`; calendar dates are `DATE`/`LocalDate`/`YYYY-MM-DD` and are never shifted by a timezone; every day bucket names its zone explicitly; game stats are keyed by the puzzle's own date. |
| 2026-12-02 | **Phase 0 complete**: the baseline, the correctness pass, and the docs were approved and merged into `trunk` (fast-forward) and pushed. No deployment. |
| 2026-12-02 | Memorycard keeps **UTC instants** (when a message was posted or edited) strictly separate from a game's **canonical puzzle identity** (its puzzle number or identifier, and its canonical puzzle date). Results are keyed and grouped by puzzle identity, never by posting time. |
| 2026-12-02 | Real Discord result messages are reviewed **before** the parsers are designed or the data model is finalized. |
| 2026-12-02 | The Raspberry Pi application directory may appear in this repository's docs and scripts. |
| 2026-12-02 | Analytics day buckets stay **UTC days** (the existing behavior, now explicit in SQL). |
| 2026-12-02 | Frontend pure-logic tests use **Node's built-in test runner** (`npm test`, no new dependencies). Backend web-layer tests use `@WebMvcTest` slices that need no database. |
| 2026-12-02 | **Flyway rollback behavior is unverified** until it is tested. Production security, deployment, and backup items are prerequisites for the next production release ([`tech-debt.md`](tech-debt.md) A). |

### Phase 1 (approved 2026-12-02, with amendments)

Details are in [`memorycard-design.md`](memorycard-design.md). The schema and API there are a design direction: simpler implementations are welcome, and meaningful deviations are flagged for review.

| ID | Decision |
| --- | --- |
| D1 | **Bot state lives on the server**: checkpoints, the failure ledger and recap records are in PostgreSQL behind the internal API. Memorycard has no database or volume of its own. (Closes former open decision 1.) |
| D2 | **Latest submission wins**, by original posting order (Discord message ID). An edit corrects its own submission and does not change its precedence. Deleting the latest submission makes the previous one count again. (Closes former 2.) |
| D3 | **Whole-message reconciliation, as amended**: a message's results are replaced as a whole and keyed by (game, puzzle). Several puzzles of one game in a message coexist. A parse failure or rejection keeps that game's earlier results from the message and flags them for review. Deletes are permanent tombstones. (Closes former 3.) |
| D4 | **No raw message text is stored**: no bodies, commentary or matched blocks, and no Discord display names. (Closes former 4.) |
| D5 | **Each game's own puzzle date** is canonical: MapTap uses the player's local date, GeoHistory the Eastern Time date, and Tradle is identified by its number. **America/New_York** is the reporting zone for games (today, ranges, streaks, recaps). Site analytics stay **UTC**. (Closes former 5 and 16.) |
| D6 | Relational common result columns plus **validated JSONB** for per-game details. |
| D7 | Public statistics are computed **only from players who approved public display**, in both individual rows and aggregates. Hidden is the default. Discord recaps include every participant. |
| D8 | **Tradle rules:** a failure counts as 7 in averages; successful solves rank above failures; a puzzle everyone failed has no winner and is not competitive; the solve streak breaks on a missed puzzle or a failure. **General rules:** a competitive puzzle needs at least 2 participants; tied winners each get a win; win % is over competitive puzzles played; a missing result is never a failure. |
| D9 | **Daily recaps:** 08:00 America/New_York (configurable, DST-safe), for the previous puzzle date. Plain text with mentions that don't ping. A **snapshot**, never edited. A late post is allowed until 12:00, otherwise the recap is recorded as missed. Nothing is posted on empty days. Duplicates are prevented by a server-side claim plus a marker line. |
| D10 | **Leaderboard eligibility, as amended**: `minPlayed = min(available, max(5, ceil(0.25 × available)))`, configurable. Ineligible players stay visible, marked, and the rule is explained. Daily boards are unaffected. To be tuned on real data. |
| D11 | **Reactions, as amended**: 🗺️ MapTap, 📜 GeoHistory, 💵 Tradle, declared by each game module. A reaction means that **every result for that game in the message's current revision was stored**, so a game with a failed or rejected result in the current revision loses its reaction until it is fixed. X/6 gets 💵. Superseded submissions keep theirs. Memorycard only adds and removes its own reactions, and a reaction failure never undoes a result. There are no reactions on the historical import or the scores-channel backlog by default. |
| D12 | An **hourly bounded reconciliation** of the last 72 hours (edits, deletions, reactions), plus catch-up on every new gateway session. |
| D13 | **Dates, as amended**: year inference for MapTap and GeoHistory is deterministic from the posting time, with a configurable late window (default 120 days). An ambiguous or out-of-window date is a reviewable error, never a guess. **Tradle is never rejected for its number-to-date relationship**: the number is the identity, and the date is derived at read time from a provisional epoch (2022-03-07), which the dry run checks. *Phase 3b outcome:* the formula is verified for #1696–#1733; extrapolation beyond that range stays provisional, and the epoch remains correctable in the catalog. |
| D14 | A **full local system test** comes before any production deployment. |
| D15 | Phase 4 is split into **4a** (backend ingestion and the live bot) and **4b** (statistics API and recaps). |
| D16 | Separate **development and production Discord applications**, plus a private test server. A guild allowlist and a dry-run mode prevent accidental processing of real messages. (Closes former 7.) |
| D17 | The dashboard route is **`/memorycard`**. The public API stays at `/api/games/**`. |
| D18 | Anonymized real result examples may be committed to the **private** Memorycard repository (no usernames, IDs, conversation or credentials). This repository uses synthetic examples only. |
| D19 | **Historical import window:** from 2026-10-23 00:00 America/New_York (inclusive) to the creation time of the dedicated scores channel (exclusive). After the import is verified, the legacy channel is frozen and the bot's access to it is revoked. Only the scores channel is monitored. |
| D20 | **Consent:** the owner records each player's approved public name and visibility through a Memorycard CLI command. Withdrawal takes effect immediately. Self-service consent is deferred. |

**Owner answers (Phase 1):**
- Players post only their own results, and threads are not used.
- Archive replays are rare.
- Players are in America/Denver, America/New_York and Europe/Berlin, and there are no per-player timezone settings.
- Shares are copied and pasted.
- No results were posted in the legacy channel after the scores channel was created.

### Phases 2 and 3 (complete 2026-12-02) and Phase 4a planning

Phases 2, 3a and 3b ran in the private Memorycard repository, where their detailed records live. Only non-identifying findings are recorded here.

| Date | Decision |
| --- | --- |
| 2026-12-02 | **Phase 2 complete:** the uv project, the parsers, segmentation, year inference and the `parse` CLI. **Python 3.13** (`python:3.13-slim`, amd64 and arm64). Runtime dependencies are `discord.py`, `aiohttp` (declared directly; owner decision) and `regex`; development dependencies are `pytest` and `ruff`; the CLI uses `argparse`. `httpx` and `pydantic` were not adopted. (Closes former 6 and 17. The HTTP client for the internal API is chosen in Phase 4a.3; the lean is `aiohttp`, already a direct dependency.) |
| 2026-12-02 | **Channel terminology:** the two channel roles are **`scores`** (the dedicated results channel, monitored continuously) and **`legacy`** (the original conversation channel, one-time import only). They replace `live`/`history` and "games"/"main" channel. They are role names, not Discord channel names, and real channel names and IDs are never published here. Memorycard's `REPORTING_TZ` (America/New_York) replaces the planned `HISTORY_TZ`. A separate `RECAP_TZ` stays for Phase 4b. |
| 2026-12-02 | **Phase 3a complete:** the Discord read path, `check-access`, dry-run tooling, and read-only drills on the private test server with the development application. Discord writes stay disabled until Phase 4. |
| 2026-12-02 | **Group authorization confirmed** by the owner for the historical scan (closes former 20). The **legacy-channel access was revoked** after the dry run. Any future access (the Phase 4a.5 rehearsal, the Phase 8 import) needs separate approval and is revoked again afterwards. |
| 2026-12-02 | **Phase 3b complete.** The read-only dry run of the real server's history found:<br>• 695 messages scanned; 364 valid results (MapTap 167, GeoHistory 123, Tradle 74) over 41 consecutive puzzle dates.<br>• Zero malformed shares, internal parser errors or warnings, and no other share formats. **No parser change was needed.**<br>• **MapTap:** the ×1, ×1, ×2, ×3, ×3 weighting is verified on all 167 results. Round emoji are overlapping score bands, so they are never read as fixed values.<br>• **Tradle epoch:** the formula #n = 2022-03-07 + (n − 1) days is verified for #1696–#1733. Extrapolation beyond that range is provisional, and the epoch stays correctable in the catalog.<br>• **Tradle reset:** midnight UTC is strongly supported, but the exact rollover was not directly observed.<br>• **Tradle squares:** 🟩 🟨 ⬜ seen; ⬛ is still accepted but has never been seen.<br>• **GeoHistory:** 📜 remains provisional. A perfect round of 100 is consistent with the data but not established.<br>• **Late window:** no late submissions were seen. The 120-day window is retained; the data does not show that a shorter one would be enough.<br>• **Not exercised:** real history did not test duplicates or deletions enough, so synthetic and integration tests remain the evidence for them. |
| 2026-12-03 | **Phase 4a is split into five checkpoints:** 4a.1 the database schema and persistence; 4a.2 the internal ingestion API, authentication, validation and transactional reconciliation; 4a.3 the Python API client, live Discord events and reactions; 4a.4 checkpoints, retries, catch-up, edits, deletions and recovery; 4a.5 the complete local integration test and historical import rehearsal. Each checkpoint is reviewed. No production Discord activity is authorized by any of them. |

### Phase 4a.1 (owner-reviewed plan, approved 2026-12-03)

These refine the Phase 1 design direction in [`memorycard-design.md`](memorycard-design.md) §6–§7. Checkpoint B implements them in `V4__games.sql`, and the design doc is updated to match then.

| ID | Decision |
| --- | --- |
| D21 | **Persistence and schema refinements** (Checkpoint B carries these forward):<br>• **Persistence:** `NamedParameterJdbcTemplate`, small Java records, explicit SQL and focused repositories. No JPA relationships and no generic repository layer.<br>• **Deletions** are a separate `game_message_deletions` table, not a column (D22).<br>• **`revision_at`** is a generated column, `coalesce(edited_at, posted_at)`.<br>• **Composite foreign keys:** `(message, player)` keeps a result's player equal to its message's author; `(game, puzzle_kind)` makes date games store a date and Tradle only a number, never a stored date.<br>• **Dropped columns:** `game_results.submitted_at` (it duplicated `posted_at`) and `game_channels.label` (the role is enough, and the column invited channel names).<br>• **`counted_game_results`:** one `DISTINCT ON` over active rows. The latest Discord message ID wins across both channels; a removed, excluded or deleted newer submission falls back to the previous active one.<br>• **Indexes:** only the latest-wins partial index and `(channel, message ID)`. A `(game, puzzle_date)` index waits for a demonstrated need.<br>• **`game_recaps`** moves to Phase 4b's migration.<br>• **`epoch_status`** is `assumed`, `observed` or `confirmed`; Tradle is seeded as `observed`.<br>• **Parser contract:** `puzzle_number > 0` (Tradle #0 is rejected at the 4a.2 API boundary with a reason code). Maxima are stored per result and never constrained to the catalog's nominal values (GeoHistory's comes from the share; Tradle's 1–9). Unknown GeoHistory symbols with a null tier stay valid.<br>• **JSONB:** the database checks only type and size. Per-game shape validation is done by 4a.2's validators.<br>• **Round views:** `round_number` comes from `WITH ORDINALITY`. Queries that promise round order use `ORDER BY` result, then `round_number`.<br>• **Challenge games:** the schema keeps `puzzle_kind = 'challenge'`, but there is no Java support until such a game exists. That is a known limitation.<br>• **R3, R4 and R8 without flag columns:** a result is *active* when it is not removed, excluded or deleted. It is *retained* when it is active and the message's current `parse_issues` holds an error for its game. A game is *confirmed* when it has an active result in the message and no error issue. An upsert clears `removed_at` but never `excluded_at`. The reconciliation and reaction-set logic itself is 4a.2. |
| D22 | **Deletion tombstones and their privacy exception:**<br>• **Contents:** a tombstone holds only the message ID, `observed_at` (when Memorycard saw the deletion; Discord gives no deletion time) and `recorded_at`. It is permanent and has no foreign key, so it can precede the message.<br>• **The narrow exception:** an authorized deletion event in the **scores** channel may leave a bare message ID and these timestamps, even when it cannot be established whether the message held a result.<br>• **Never stored:** message content, author information or conversation.<br>• **Future deletion handling** must enforce the guild and channel allowlists and the applicable authorization.<br>• **Historical deletion reconciliation** records deletions only of **known stored messages** within explicitly authorized windows.<br>• Not implemented in 4a.1, and no production Discord activity is authorized. |
| D23 | **Issue contract** (`game_messages.parse_issues`): a JSON array of `{game, position, severity, reason}`.<br>• **Severity:** `error` for a block that produced no result, or a server rejection; `warning` for a result-level warning, recorded with the position of the accepted result it belongs to.<br>• **Reason codes only:** Memorycard's local-only `detail` is never sent or stored.<br>• **Malformed versus internal:** a malformed share (the player's mistake) and an internal parser exception (`parser_exception`, a Memorycard bug to fix and reprocess) stay distinct. An internal exception follows R4 (earlier results are kept), but it is never reported or counted as a malformed share. |

## Open

The numbers of former decisions are kept so that existing references stay valid. Former 1, 2, 3, 4, 5, 7 and 16 (the reporting timezone) are closed (see D1–D5 and D16 above). Former 6, 17 and 20 are closed (see Phases 2 and 3 above).

| # | Decision | Options / current lean | Due |
| --- | --- | --- | --- |
| 8 | Testcontainers as a backend test dependency | Recommended (isolated from the dev DB) | Phase 4a |
| 9 | Fonts, palette, light/dark, headline, logo | Explore 2–3 directions together | D1 |
| 10 | Vitest, route-level code splitting, Tailwind 4.x upgrade | Decide with Phase 5 prep | Phase 5 |
| 11 | Ship `/memorycard` before the full redesign? | Open | Phase 5 |
| 12 | Fate of the `/projects` placeholder page and unused components | Open | Phase 6 |
| 13 | Collect each player's public name and visibility approval | The mechanism is decided (D7, D20); the records themselves are still needed | Before publishing (Phase 7) |
| 14 | Memorycard image delivery to the Pi | `docker save \| ssh docker load` (no registry credentials on the Pi) vs private GHCR | Phase 7 |
| 15 | Optional rehearsal of the deploy scripts with a no-op release | The scripts have never run against the Pi or GHCR | Any time; owner's call |
| 18 | Game facts still open after Phase 3b | Still open:<br>• whether GeoHistory's 📜 means a perfect 100 (provisional; a game screen showing a round of 100 next to its 📜 would settle it);<br>• Tradle's exact rollover moment (midnight UTC is strongly supported, not directly observed);<br>• the epoch outside #1696–#1733 (provisional extrapolation);<br>• whether ⬛ ever occurs (accepted, never seen).<br>Resolved in Phase 3b: MapTap emoji are overlapping bands; Tradle's observed squares; no other share formats. | Not blocking; revisit when evidence appears |
| 19 | Leaderboard eligibility constants (and the late window) | Eligibility `max(5, 25%)` is reviewed on real data in Phase 4b. The late window stays at 120 days: Phase 3b saw no late posts, which does not establish that a shorter window is enough. | Phase 4b |
| 21 | Personal-data erasure procedure | **Future requirement.** An administrator-controlled way to erase a player's personal data, distinct from Discord message deletion (D22) and from withdrawing public-visibility consent (D20). The design must consider:<br>• stored results;<br>• Discord identifiers;<br>• deletion tombstones;<br>• backups;<br>• preventing an accidental historical re-import from bringing the data back.<br>Not implemented now. | Design before the first production release (Phase 7) |
