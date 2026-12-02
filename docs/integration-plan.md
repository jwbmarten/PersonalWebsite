# Integration plan: Memorycard games dashboard and site redesign

Living roadmap for two coordinated projects. Read this and [`decisions.md`](decisions.md) at the start of every session, work only on the **current phase**, and stop at its review checkpoint. Nothing is committed, pushed, published, or deployed without the owner's explicit approval.

**Current phase: Phase 1 (not started).** Phase 0, including the baseline correctness pass, was completed, approved, and merged into `trunk` on 2026-12-02. Nothing has been deployed: production still runs the pre-Phase-0 release. Next: Phase 1. The real game message formats will drive the parser design, data model, and dashboard requirements. Phase 1 needs the inputs listed under [Inputs needed](#inputs-needed).

| Phase | Status |
| --- | --- |
| 0 Baseline (+ correctness pass) | **Complete** 2026-12-02; merged into `trunk`; not deployed |
| 1 Contracts and decisions | Next; waiting on real game messages and channel details |
| 2 Memorycard foundation | Not started |
| 3 Discord integration | Not started |
| D1 Design exploration | Not started (can run in parallel with 2–3) |
| 4 Website backend integration | Not started |
| 5 Design system and games dashboard | Not started |
| 6 Site redesign | Not started |
| 7 Full local system test and release prep | Not started |
| 8 Production deployment | Not started (explicit approval per step) |

## Goals

1. **Memorycard**: a Discord bot, in its own **private** repository (`~/dev/discord-memorycard`), that recognizes friends' daily geography-game results (initially GeoHistory, MapTap, Tradle) in one channel, parses them, and feeds a new statistics dashboard on this site.
2. **Redesign**: a new, coherent design system for this site, related to (not a copy of) the owner's Cherry Dog site (`~/dev/cherry-dog`, a strictly read-only reference). Existing features are kept: homepage, projects, background, tech stack, music/movie recommendations, visitor analytics, Raspberry Pi metrics.

This repository is **public**. Its docs, tests, and fixtures must never contain Discord IDs, channel IDs, friends' names, real messages, tokens, or visitor data.

## Architecture (agreed)

```
Discord channel ─▶ Memorycard (Python, uv, discord.py) ──HTTP + bearer token──▶ site_api /internal/** (Spring Boot)
                                                         (website Docker network)          │
                                                                                           ▼
                                   React /games dashboard ◀── public /api/games/** ◀── PostgreSQL (existing DB, Flyway)
```

- Memorycard owns Discord access, history retrieval, game detection, and parsing. It holds **no database credentials**.
- Spring Boot owns validation, persistence, deduplication, and statistics queries, reusing the existing `JdbcTemplate` style. No new web backend or database server.
- **Ingestion security:** a token filter on `/internal/**` (constant-time compare; endpoints disabled when no token is configured). Caddy additionally answers `/api/internal/*` with 404, because Caddy otherwise proxies every `/api/*` path publicly. No spring-security (it would change the defaults of every existing endpoint).
- **Networking:** Memorycard's own Compose file joins the website's default network as an external network (`app_default` on the Pi, `personalwebsite_default` locally) and calls `http://site_api:8080/internal/...`. The website Compose files need no network changes.
- **Data handling:**
  - Unrelated Discord conversation is never stored permanently.
  - No real private message history is committed to either repository; parser fixtures are synthetic or anonymized derivatives.
  - Dry-run reports are local and gitignored.
  - Public API responses never contain Discord IDs or raw message text.

### Data model direction (finalized in Phase 4, after the Phase 3 real-history report)

- `games`: slug, name, scoring direction (higher or lower is better), score bounds and label, puzzle-key type (number or date) and epoch.
- `game_players`: keyed by Discord user ID (never exposed publicly), a curated display name, alias support, and a `hidden` flag.
- `game_results`:
  - Identity: game, player, puzzle key, puzzle date.
  - Scores: a normalized primary score, plus nullable solved and attempts fields.
  - Per-game extras in `details` JSONB.
  - Provenance: source message ID and channel, `posted_at`, `edited_at`, `deleted_at` (soft delete), parser version, and optionally the matched raw result text (decision pending; never public).
- A `counted_game_results` view picks the result that counts for each (game, puzzle, player). Repeat-submission policy is pending.
- Statistics are keyed by **puzzle**, not by posting time, which avoids timezone ambiguity. The puzzle date is a `DATE` and `posted_at` is a `TIMESTAMPTZ`, per [`date-time-conventions.md`](date-time-conventions.md).
- Expected volume is about 11k rows per year, so stats are computed in SQL on read, with no caches or materialized views.

### Draft API contract (finalized in Phase 1)

**Internal (token required, not reachable through Caddy):**
- `PUT /internal/memorycard/messages`: a batch of `{messageId, channelId, authorId, authorDisplayName, postedAt, editedAt, results: [...]}`. Each message's results **replace** that message's stored set, and an empty list removes them. This one idempotent rule covers edits, multi-game messages, re-imports, and reprocessing. The response gives a per-message status: `created`, `updated`, `unchanged`, `removed`, or `rejected` with a reason.
- `DELETE /internal/memorycard/messages/{messageId}` soft-deletes.
- `GET /internal/memorycard/messages?channelId&after&before` returns stored message IDs, used for reconciliation.

**Public (MVP, shapes decided in Phases 4–5):**
- `/games`
- `/games/{slug}/puzzles/{key|latest}`
- `/games/{slug}/leaderboard?range=`
- `/games/{slug}/players/{player}/history`

### Restart recovery and reprocessing (finalized in Phase 1)

- **Two distinct markers.**
  - The **processing checkpoint**: the newest Discord message the bot has fully processed, whether it matched, didn't match, or was ingested.
  - The **latest stored result**: kept by the server.
- The checkpoint advances only past messages that were handled successfully.
- **Failures** (API unavailable, parser exception) are recorded by message ID with the error and attempt count, but **no message content**. They are retried, and they block the checkpoint from moving past them.
- **Bot state:** a minimal local SQLite file on a volume holds the checkpoint per channel and the failure records, with no message bodies. The alternative is server-side state (open decision).
- **On startup or reconnect:**
  - Catch up from the checkpoint.
  - Re-scan a configurable trailing window (for example 3 days) to pick up edits made while offline. Re-sending is idempotent: unchanged messages come back `unchanged`.
  - Reconcile deletions against the stored message IDs in that window.
- **Live events:** create, edit, delete, and bulk delete, handled via raw events.
- **Manual reprocessing:** `memorycard reprocess --channel --since --until [--dry-run]` runs the same scan-and-reconcile over any range with the current parser versions.
  - It also picks up previously unrecognized messages after a parser is added or improved.
  - It is idempotent. `--dry-run` writes a local report instead of calling the API.
- Results store their **parser version**, so reprocessing can target older parsers' output.

## Working agreements

- Incremental phases, each with agreed requirements, focused changes, appropriate tests, a summary (what changed, how it was tested, what remains), and a review checkpoint.
- Git branches per phase with logical commits. The owner approves every commit, push, image publish, Pi connection, and deploy.
- **Testing:** focused regression coverage for what each phase touches. No retroactive test campaign and no unrelated refactoring.
- **Deployment:**
  - Features stay independently deployable, but the owner decides when to deploy.
  - The default is a **complete local system test** (Phase 7) before the first production deploy.
- **Visual identity is fully open:** colors, typography, headline, layout, and logo can all change. Nothing is locked in until it has been explored together in D1. The owner takes part in all major aesthetic decisions.
- **Before any real results are published publicly:** dashboard visibility, player identities, and consent must be decided. The schema supports aliases and hidden players either way.
- Do not migrate to Astro or change the stack without discussing a compelling reason.

## Phases

### Phase 0: Baseline (complete, merged 2026-12-02)
- Committed the docs and scripts (four approved local commits).
- Removed the `*:Zone.Identifier` sidecars.
- Moved Recharts into `client/`.
- Recorded a verified local baseline ([`baseline.md`](baseline.md)), a regression checklist, and the tech-debt triage.
- Added `scripts/smoke-local.sh` and `scripts/capture-screenshots.mjs`.
- **Baseline correctness pass** (separate commit), covering the confirmed bugs that would otherwise carry into the new work:
  - Fixed the `/stats` and blog date labels and the `/status` UTC/local labels.
  - Invalid input on `/track` and `/stats/*` now returns 400 instead of 500.
  - Adopted [`date-time-conventions.md`](date-time-conventions.md).
  - Added regression tests: backend `@WebMvcTest` and frontend `npm test`.

### Phase 1: Contracts and decisions (docs only)
**Deliverables:**
- The finalized internal and public API contract.
- A data model draft.
- The recovery design.
- A per-game scoring and statistics brief written from the owner's example messages.
- The Memorycard repository layout.
- Resolve the Phase 1 decisions in [`decisions.md`](decisions.md).

**Checkpoint:** the owner approves the docs.

### Phase 2: Memorycard foundation (private repo)
**Deliverables:**
- A uv project with a Dockerfile (multi-arch `python:3.13-slim` unless decided otherwise), `.env.example`, README, CLAUDE.md, and `docs/parsers.md`.
- A parser registry: pure functions `detect()` and `parse() -> list[ParsedResult]`, each with a version string.
- Golden tests on synthetic or anonymized fixtures.
- A `memorycard parse <file>` CLI.

**Acceptance:**
- Every example parses as expected.
- Near-misses are rejected: unrelated chat, truncated pastes, and other games.
- Multi-game messages are handled.
- `pytest` is green and the image builds.

### Phase 3: Discord integration (independent of the website)
**Deliverables:**
- Intents: guilds, guild messages, and message content (privileged).
- Bot permissions: View Channel and Read Message History only; it never posts.
- Channel allowlist, live events, checkpoint and failure ledger, catch-up, reconciliation, and `backfill`/`reprocess --dry-run`.
- A local parse report: counts per game, player, and month, plus "suspicious unmatched" messages, kept transiently and gitignored.
- Structured logging that never prints the token or message bodies at INFO.

**Acceptance:**
- A dry run over real history shows no unexplained failures, and the owner has spot-checked the totals.
- Event drills on a private test server pass.
- Kill/restart drills pass.

### D1: Design exploration (parallel with Phases 2–3)
**Deliverables:**
- 2–3 contrasting style-tile directions, as static pages or a hidden route, covering palette, light/dark, type pairing, rules and dividers, buttons, nav, a stat block, and a sample chart.
- No direction is assumed.

**Checkpoint:** the owner chooses and refines a direction. Then `docs/design-system.md` is written.

### Phase 4: Website backend integration
**Deliverables:**
- Flyway `V4+` migrations: additive only; never edit V1–V3.
- The schema finalized from the Phase 3 report.
- The token filter, plus internal and public controllers.
- Bounded and validated parameters.
- The Caddy `/api/internal/*` block.
- `MEMORYCARD_INGEST_TOKEN` passed through Compose.
- The Memorycard HTTP sink with retry and backoff.
- Local Compose wiring for Memorycard.

**Tests:** Testcontainers and MockMvc on synthetic data, covering:
- authentication;
- idempotency;
- edit, replace, and delete;
- repeat submissions;
- each stats query;
- existing endpoints left unchanged (the smoke script).

**Acceptance:**
- Real-history dry-run output reaches the local database and the stats API, and the totals match the Phase 3 report.
- Re-import is a no-op.
- `/api/internal/*` returns 404 through Caddy.

### Phase 5: Design system and games dashboard
**Prep (each needs approval):**
- Font delivery.
- Optionally Vitest for pure logic.
- Route-level code splitting for chart pages.

**Deliverables:**
- Tokens in Tailwind 4 `@theme`, which generate utilities and have no effect until used, so they coexist with the old pages.
- Base primitives.
- A token-driven Recharts theme.
- A validated categorical palette for players.
- The `/games` MVP: the statistics set is chosen in Phase 1 from the actual game rules.
- Explicit loading, empty, and error states.
- Correct handling of puzzle and UTC dates.

**Acceptance:**
- Keyboard, focus, contrast, and reduced-motion checks pass.
- Works at 1440, 390, and 320 px.
- Works on an empty dataset and on the real dataset.
- Old pages are unchanged.

### Phase 6: Site redesign, page by page
**Order:**
1. Shell (nav, footer, base styles).
2. Home.
3. `/stats`.
4. `/status`.
5. `/projects` (currently a placeholder; its fate is to be decided).

**Rules:**
- Presentation only: data fetching, polling, and `AnalyticsPing` logic are moved, not rewritten.
- Dead code is removed only in agreed cleanup commits.

**Acceptance (per page):**
- The [`regression-checklist.md`](regression-checklist.md) checks pass.
- `scripts/capture-screenshots.mjs` before/after comparison is done.
- The owner has reviewed the page.

### Phase 7: Full local system test and release preparation

Every item in [`tech-debt.md`](tech-debt.md) section A is a prerequisite for the next production release, unless the owner explicitly waives it:
- **Security:** npm audit remediation, the Caddy internal-path block, ingestion token handling, a privacy review, the Cloudflare header trust assessment, and pinning `cloudflared`.
- **Deployment:** first verified use of the deploy scripts and GHCR, plus release ordering.
- **Database:** a tested backup and restore, and an actual test of Flyway rollback behavior, which is still **unverified**.

**Scope:**
- End-to-end local run: bot, API, database, dashboard.
- Security and privacy review.
- Visibility, identity, and consent decisions.
- npm audit remediation.
- A tested database backup and restore.
- A release checklist with rollback steps.

**Checkpoint:** the owner's go/no-go.

### Phase 8: Production deployment (explicit approval at every step)
**Steps:**
1. Database backup.
2. Publish the API image and switch its tag.
3. Update the Caddyfile.
4. Add the token to the production `.env` (append; never overwrite).
5. Deliver the Memorycard image (`docker save | ssh` or private GHCR, to be decided).
6. Start the bot.
7. Import history.
8. Verify that production counts match the dry-run report.

## Inputs needed

Parsers and the data model are designed only after the real messages have been reviewed.

1. **Example messages:** 5–10 per game, copied as text so emoji survive. Include best and worst scores, failures, mobile and desktop shares, results with commentary, several games in one message, and an edited message if available. Also the rules or a link for each game. Share these privately; they go only into the Memorycard repo, and only in anonymized form.
2. **Channel facts:** approximate start date and volume, whether threads are used, whether anyone posts results on another person's behalf, and whether bots or webhooks post.
3. **Discord access:** admin rights, or someone who can invite the bot. Agreement to create separate dev and prod bot applications and a private test server.
4. **Design inspiration** for D1.
