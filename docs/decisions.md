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
| D11 | **Reactions, as amended**: 🗺️ MapTap, 📜 GeoHistory, 💵 Tradle, declared by each game module. A reaction means that **every result for that game in the message's current revision was stored**, so a game with a failed or rejected result in the current revision loses its reaction until it is fixed. X/6 gets 💵. Superseded submissions keep theirs. Memorycard only adds and removes its own reactions, and a reaction failure never undoes a result. There are no reactions on the historical import or the games-channel backlog by default. |
| D12 | An **hourly bounded reconciliation** of the last 72 hours (edits, deletions, reactions), plus catch-up on every new gateway session. |
| D13 | **Dates, as amended**: year inference for MapTap and GeoHistory is deterministic from the posting time, with a configurable late window (default 120 days). An ambiguous or out-of-window date is a reviewable error, never a guess. **Tradle is never rejected for its number-to-date relationship**: the number is the identity, and the date is derived at read time from a provisional epoch (2022-03-07), which the dry run checks. |
| D14 | A **full local system test** comes before any production deployment. |
| D15 | Phase 4 is split into **4a** (backend ingestion and the live bot) and **4b** (statistics API and recaps). |
| D16 | Separate **development and production Discord applications**, plus a private test server. A guild allowlist and a dry-run mode prevent accidental processing of real messages. (Closes former 7.) |
| D17 | The dashboard route is **`/memorycard`**. The public API stays at `/api/games/**`. |
| D18 | Anonymized real result examples may be committed to the **private** Memorycard repository (no usernames, IDs, conversation or credentials). This repository uses synthetic examples only. |
| D19 | **Historical import window:** from 2026-10-23 00:00 America/New_York (inclusive) to the creation time of the dedicated games channel (exclusive). After the import is verified, the history channel is frozen and the bot's access to it is revoked. Only the games channel is monitored. |
| D20 | **Consent:** the owner records each player's approved public name and visibility through a Memorycard CLI command. Withdrawal takes effect immediately. Self-service consent is deferred. |

**Owner answers (Phase 1):**
- Players post only their own results, and threads are not used.
- Archive replays are rare.
- Players are in America/Denver, America/New_York and Europe/Berlin, and there are no per-player timezone settings.
- Shares are copied and pasted.
- No results were posted in the main channel after the games channel was created.

## Open

The numbers of former decisions are kept so that existing references stay valid. Former 1, 2, 3, 4, 5, 7 and 16 (the reporting timezone) are closed (see D1–D5 and D16 above).

| # | Decision | Options / current lean | Due |
| --- | --- | --- | --- |
| 6 | Python runtime version | 3.13 in Docker (lean); local 3.14 for tests | Phase 2 |
| 8 | Testcontainers as a backend test dependency | Recommended (isolated from the dev DB) | Phase 4a |
| 9 | Fonts, palette, light/dark, headline, logo | Explore 2–3 directions together | D1 |
| 10 | Vitest, route-level code splitting, Tailwind 4.x upgrade | Decide with Phase 5 prep | Phase 5 |
| 11 | Ship `/memorycard` before the full redesign? | Open | Phase 5 |
| 12 | Fate of the `/projects` placeholder page and unused components | Open | Phase 6 |
| 13 | Collect each player's public name and visibility approval | The mechanism is decided (D7, D20); the records themselves are still needed | Before publishing (Phase 7) |
| 14 | Memorycard image delivery to the Pi | `docker save \| ssh docker load` (no registry credentials on the Pi) vs private GHCR | Phase 7 |
| 15 | Optional rehearsal of the deploy scripts with a no-op release | The scripts have never run against the Pi or GHCR | Any time; owner's call |
| 17 | Memorycard dependencies beyond discord.py | `httpx`, `pydantic`, `regex` (grapheme clusters), `pytest`, `ruff`; CLI with `argparse` (lean) | Phase 2 |
| 18 | Game facts still to verify | Is the Tradle epoch 2022-03-07 with no gaps? Does GeoHistory's 📜 mean a perfect round? What do Tradle's squares mean, and can shares contain ⬛? Do other share formats occur? | Phase 3 dry run |
| 19 | Late window and leaderboard constants | 120 days; `max(5, 25%)`; tune on real data | Phases 3 and 4b |
| 20 | Group authorization for processing the main-channel history | To be confirmed by the owner before access | Before Phase 3's historical dry run |
