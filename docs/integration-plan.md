# Integration plan: Memorycard games dashboard and site redesign

Living roadmap for two coordinated projects. Read this, [`decisions.md`](decisions.md) and [`memorycard-design.md`](memorycard-design.md) at the start of every session, work only on the **current phase**, and stop at its review checkpoint. Nothing is committed, pushed, published, or deployed without the owner's explicit approval.

**Current phase: Phase 2 (next, not started).**
- **Phase 0:** complete and merged into `trunk` on 2026-12-02.
- **Phase 1:** approved with amendments on 2026-12-02. Its documentation is finalized once the owner has reviewed these docs.
- **Phase 2** (Memorycard foundation: parsers, no Discord) starts after that review.
- **Nothing has been deployed:** production still runs the pre-Phase-0 release.

| Phase | Status |
| --- | --- |
| 0 Baseline (+ correctness pass) | **Complete** 2026-12-02; merged into `trunk`; not deployed |
| 1 Requirements and architecture | **Approved** 2026-12-02 (with amendments); docs under review |
| 2 Memorycard foundation (parsers) | Next |
| 3 Discord read path and real-history dry run | Not started |
| D1 Design exploration | Not started (can run in parallel with 2–4) |
| 4a Backend ingestion and live bot | Not started |
| 4b Statistics API and daily recaps | Not started |
| 5 Design system and `/memorycard` dashboard | Not started |
| 6 Site redesign | Not started |
| 7 Full local system test and release prep | Not started |
| 8 Production deployment | Not started (explicit approval per step) |

## Goals

1. **Memorycard**: a Discord bot, in its own **private** repository (`~/dev/discord-memorycard`).
   - It records friends' daily geography-game results (MapTap, GeoHistory, Tradle; more later) from a dedicated games channel, plus a one-time import of earlier results from the main channel.
   - It confirms each recorded game with a game-specific reaction.
   - It posts a daily recap.
   - It feeds a public statistics dashboard at **`/memorycard`** on this site.
2. **Redesign**: a new, coherent design system for this site, related to (not a copy of) the owner's Cherry Dog site (`~/dev/cherry-dog`, a strictly read-only reference).
   - Existing features are kept: homepage, projects, background, tech stack, music/movie recommendations, visitor analytics, Raspberry Pi metrics.

Memorycard is also a portfolio project. The design should stay proportionate, reliable and explainable: no infrastructure without a demonstrated need, and no speculative abstraction.

This repository is **public**. Its docs, tests, and fixtures must never contain Discord IDs, channel IDs, friends' names, real messages, tokens, or visitor data. Examples here are synthetic.

## Architecture (agreed)

```
Discord games channel ─▶ Memorycard (Python, uv, discord.py) ──HTTP + bearer token──▶ site_api /internal/memorycard/** (Spring Boot)
        ▲   reactions, recaps                                   (website Docker network)          │
        └────────────────────────────                                                             ▼
                                   React /memorycard ◀── public /api/games/** ◀── PostgreSQL (existing DB, Flyway)
```

- **Memorycard** owns Discord access, history retrieval, game detection and parsing, confirmation reactions, and posting recaps.
  - It holds **no database credentials and no local state**: its checkpoints, failure records and recap records are stored server-side (decision D1).
- **Spring Boot** owns validation, persistence, latest-wins reconciliation, processing state, and **every statistic and ranking**, for both the website and the Discord recaps. It reuses the existing `JdbcTemplate` style. There is no new web backend or database server.
- **Ingestion security:**
  - A token filter guards `/internal/**`, using a constant-time compare. The endpoints are disabled when no token is configured.
  - Caddy additionally answers `/api/internal/*` with 404, because Caddy otherwise proxies every `/api/*` path publicly.
  - No spring-security.
- **Networking:** Memorycard's own Compose file joins the website's default network as an external network (`app_default` on the Pi, `personalwebsite_default` locally) and calls `http://site_api:8080/internal/...`.
- **Data handling:**
  - Message bodies and unrelated conversation are never stored.
  - Public API responses never contain Discord IDs or source metadata.
  - Public statistics include only players who have approved public display.

The full design is in [`memorycard-design.md`](memorycard-design.md):
- games and rules;
- parsing;
- puzzle identity;
- the schema;
- reconciliation rules R1–R8;
- the internal and public API;
- Discord permissions;
- recovery;
- the historical import;
- recaps;
- privacy;
- statistics definitions;
- the MVP;
- testing.

## Working agreements

- Incremental phases, each with agreed requirements, focused changes, appropriate tests, a summary (what changed, how it was tested, what remains), and a review checkpoint.
- Git branches per phase with logical commits. The owner approves every commit, push, image publish, Pi connection, Discord connection, and deploy.
- **Proportionate engineering:**
  - Prefer straightforward, understandable solutions.
  - The schema and API in the design doc are a **direction**: implement the simplest version that meets the requirements, and flag meaningful deviations for review.
  - Use the real-history dry run to simplify or refine.
  - Keep both repositories understandable on their own.
- **Testing:** focused regression coverage for what each phase touches. No retroactive test campaign and no unrelated refactoring.
- **Deployment:**
  - Features stay independently deployable, but the owner decides when to deploy.
  - The default is a **complete local system test** (Phase 7) before the first production deploy.
  - Discord keeps the message history, so delaying deployment loses no results.
- **Visual identity is fully open:** colors, typography, headline, layout, and logo can all change. Nothing is locked in until it has been explored together in D1. The owner takes part in all major aesthetic decisions.
- **Before any real results are published publicly:** each player's public name and visibility must be recorded. Hidden is the default.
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

### Phase 1: Requirements and architecture (approved 2026-12-02)
**Done:**
- Reviewed the owner's real example messages and researched each game's published rules.
- Produced [`memorycard-design.md`](memorycard-design.md) and the decisions D1–D15 in [`decisions.md`](decisions.md).
- Updated the date and time rules for games.
- Wrote the private repository's `docs/requirements.md`, `docs/parsers.md` and `docs/discord-operations.md`.

**Checkpoint:** the owner reviews these docs and approves the documentation commits.

### Phase 2: Memorycard foundation (private repo; no Discord, no API)
**Deliverables:**
- **Project:** a uv project (Python 3.13 unless decided otherwise), `ruff`, `pytest`, README, CLAUDE.md, `.env.example`, `.gitignore` (covering `.env` and `reports/`), and a Dockerfile (multi-arch `python:3.13-slim`).
- **Code:**
  - the normalized result models;
  - a small game registry: each game declares its slug, version, `reaction_emoji`, header pattern and `parse()`;
  - text normalization and segmentation, with headers allowed anywhere in a line;
  - year inference with a configurable late window;
  - MapTap, GeoHistory and Tradle parsers that produce results, error issues and warnings.
- **Fixtures:** the owner's anonymized examples plus synthetic variants.
- **CLI:** `memorycard parse <file>`, which prints the parsed JSON. It never prints input commentary.

**Acceptance:**
- **The owner's examples:** every one parses to its expected output. The mixed messages yield every supported game and ignore Angle and Angle Construct.
- **Near-misses produce no results:** casual score mentions, bare URLs, unsupported games, truncated or malformed blocks.
- **Several puzzles of one game** in one message both parse.
- **Year inference:**
  - passes for Berlin, Denver and New York posts near midnight, including Dec 31 / Jan 1 and Feb 29;
  - an out-of-window date is an error issue;
  - nothing depends on the system timezone.
- **Tradle:** never rejected because of its number-to-date relationship.
- **Reaction emoji** are unique and stable whether or not FE0F is present.
- **Checks:** `pytest` and `ruff` are clean; the image builds for amd64 and arm64 (local buildx, not pushed).

### Phase 3: Discord read path and real-history dry run
**Deliverables:**
- **Discord applications:** a development application on a private test server. Then, after the owner confirms the group's authorization, the production application with **read-only** access to the games channel and, temporarily, the main channel.
- **Bot:**
  - intents `guilds`, `guild_messages` and `message_content`;
  - a guild and channel allowlist;
  - event filtering that drops events before logging them;
  - a `check-access` command;
  - history scanning with exact window boundaries.
- **`dry-run` mode** (no writes, reactions or posts), which produces a local, gitignored report:
  - counts;
  - duplicates;
  - issue codes with jump links;
  - masked shapes of suspicious messages;
  - boundary checks;
  - year-inference edge cases;
  - Tradle epoch consistency.
- **Parser refinement** from the findings.

**Acceptance:**
- No unexplained failures in the historical and games-channel dry runs; the owner has spot-checked the totals.
- The Tradle epoch has been confirmed or corrected.
- Read-path drills on the test server pass.

### D1: Design exploration (parallel with Phases 2–4)
**Deliverables:**
- 2–3 contrasting style-tile directions, as static pages or a hidden route, covering palette, light/dark, type pairing, rules and dividers, buttons, nav, a stat block, and a sample chart. One tile also shows a Memorycard daily board.
- No direction is assumed.

**Checkpoint:** the owner chooses and refines a direction. Then `docs/design-system.md` is written.

### Phase 4a: Backend ingestion and live bot
**Deliverables (website):**
- Flyway `V4__games.sql`: additive only; never edit V1–V3. The schema is finalized from the Phase 3 report.
- The token filter.
- Internal message, deletion, channel and checkpoint, failure, status, player and exclusion endpoints (simplified where possible).
- The Caddy `/api/internal/*` block.
- `MEMORYCARD_INGEST_TOKEN` passed through Compose.
- A dev-only loopback port for the bot running on the host.

**Deliverables (Memorycard):**
- The API client with retry and backoff.
- Live processing of creates, edits, deletes and bulk deletes.
- Confirmed-set reaction reconciliation.
- The checkpoint, catch-up, hourly 72 h reconciliation, and `reprocess`.
- Its own Compose file on the external network.

**Tests:**
- Testcontainers (decision 8) and MockMvc on synthetic data, covering:
  - authentication;
  - reconciliation rules R1–R8, including the amendments for confirmed sets and several puzzles of one game;
  - idempotency;
  - tombstones.
- The existing endpoints are unchanged (smoke script).
- Bot tests with fakes.

**Acceptance:**
- The test-server drills pass, including a corrupt edit and its fix (the reaction is removed and then restored).
- The local rehearsal of the real historical import matches the Phase 3 report, and a re-run is a no-op.
- `/api/internal/*` returns 404 through Caddy.

### Phase 4b: Statistics API and daily recaps
**Deliverables:**
- `GameStatsService`, which computes every statistic in [`memorycard-design.md`](memorycard-design.md) §13 for both the PUBLIC and ALL populations.
- Public `/games/**` endpoints.
- Recap data, claim and confirm endpoints.
- Memorycard's recap scheduler (08:00 America/New_York), with no mentions that ping, crash-after-post recovery, a noon cutoff, and skipping empty days.

**Tests:** every statistics definition (ties, a Tradle everyone failed, fewer than two players, eligibility, streaks); population filtering; recap states; scheduling across a DST change (simulated clock).

**Acceptance:**
- Statistics on the rehearsal data are spot-checked by the owner.
- Recap drills pass on the test server.

### Phase 5: Design system and `/memorycard` dashboard
**Prep (each needs approval):**
- Font delivery.
- Optionally Vitest for pure logic.
- Route-level code splitting for chart pages.

**Deliverables:**
- Tokens in Tailwind 4 `@theme`, which generate utilities and have no effect until used, so they coexist with the old pages.
- Base primitives.
- A token-driven Recharts theme.
- A validated categorical palette for players.
- The `/memorycard` MVP:
  - **daily view:** date picker, game tabs, boards, the MapTap round heatmap, GeoHistory symbols, Tradle grids;
  - leaderboards with eligibility;
  - history and per-game charts;
  - a "public players only" note.
- Explicit loading, empty, and error states.
- Correct handling of puzzle dates and UTC instants.

**Acceptance:**
- Keyboard, focus, contrast, and reduced-motion checks pass.
- Works at 1440, 390, and 320 px.
- Works on an empty dataset and on the rehearsal dataset.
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
- **Security:**
  - npm audit remediation;
  - the Caddy internal-path block;
  - ingestion token and Discord token handling;
  - a review of the Discord channel permissions;
  - a privacy review;
  - the Cloudflare header trust assessment;
  - pinning `cloudflared`.
- **Deployment:** first verified use of the deploy scripts and GHCR, Memorycard image delivery (decision 14), and release ordering.
- **Database:** a tested backup and restore, and an actual test of Flyway rollback behavior, which is still **unverified**.
- **Images:** ARM64 builds for both the API and Memorycard.
- **Consent:** every player who appears publicly has an approved public name and visibility record.

**Scope:**
- An end-to-end local run: bot, API, database, dashboard, recaps.
- The security and privacy review.
- A release checklist with rollback steps.

**Checkpoint:** the owner's go/no-go.

### Phase 8: Production deployment (explicit approval at every step)
**Steps:**
1. Database backup.
2. Publish the API image and switch its tag.
3. Update the Caddyfile.
4. Add the ingestion token to the production `.env` (append; never overwrite).
5. Deliver the Memorycard image, and set its production `.env` (Discord token, ingestion token).
6. Start the bot with live features off. Run the main-channel import, verify its counts against the dry-run report, **freeze** the history channel, and **revoke** main-channel access (confirm with `check-access`).
7. Import the games-channel backlog (no reactions).
8. Set `reactions_since` and enable the live reactions and the daily recaps.
9. Publish `/memorycard`, once the consent records are complete.

## Inputs

**Received for Phase 1:**
- example messages for each game;
- channel facts: the main channel from 2026-10-23, then the dedicated games channel; no threads; players post only their own results;
- the players' timezones;
- confirmation of Discord administration rights;
- agreement to separate development and production applications;
- Cherry Dog as the design reference.

Anonymized examples are kept only in the private repository.

**Still needed:**
- Before Phase 3: confirmation of the group's authorization for processing the historical channel.
- Before publishing: each player's public name and visibility.
- For D1: any further design inspiration.
