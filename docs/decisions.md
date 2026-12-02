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

## Open

| # | Decision | Options / current lean | Due |
| --- | --- | --- | --- |
| 1 | Where bot state (checkpoint, failure ledger) lives | Local SQLite on a volume (lean) vs server-side via the internal API | Phase 1 |
| 2 | Repeat submissions by the same player for the same puzzle | First posted result counts (lean); later ones kept but not counted | Phase 1 |
| 3 | Edit and delete semantics | Latest edit wins; an edit that removes a result removes it; deletes are soft and excluded from stats (lean) | Phase 1 |
| 4 | Store the matched raw result text (never public)? | Useful for audits and debugging; privacy trade-off | Phase 1 |
| 5 | Timezone that defines "the day" for games without puzzle numbers | Depends on the example messages | Phase 1 |
| 6 | Python runtime version | 3.13 in Docker (lean); local 3.14 for tests | Phase 2 |
| 7 | Separate dev/prod Discord applications and a private test server | Recommended | Phase 3 |
| 8 | Testcontainers as a backend test dependency | Recommended (isolated from the dev DB) | Phase 4 |
| 9 | Fonts, palette, light/dark, headline, logo | Explore 2–3 directions together | D1 |
| 10 | Vitest, route-level code splitting, Tailwind 4.x upgrade | Decide with Phase 5 prep | Phase 5 |
| 11 | Ship `/games` before the full redesign? | Open | Phase 5 |
| 12 | Fate of the `/projects` placeholder page and unused components | Open | Phase 6 |
| 13 | Dashboard visibility (public / Cloudflare Access / aliases), player display names, consent | Must be settled before publishing real results | Phase 7 |
| 14 | Memorycard image delivery to the Pi | `docker save \| ssh docker load` (no registry credentials on the Pi) vs private GHCR | Phase 7 |
| 15 | Optional rehearsal of the deploy scripts with a no-op release | The scripts have never run against the Pi or GHCR | Any time; owner's call |
| 16 | Reporting timezone for analytics and game-stat windows (days, weeks, months) | UTC today. A local zone such as America/New_York is a one-constant change. Decide together with decision 5 | Phase 1 |
