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
| 16 | When to fix the analytics date off-by-one bug | Standalone fix soon, or with the `/stats` redesign | Owner's call |
