# Integration plan: Memorycard games dashboard

Living roadmap for Memorycard and its `/memorycard` page on this site. (It originally also covered a site redesign, which is now deferred: see [Scope revision](#scope-revision-2026-12-03).) Read this, [`decisions.md`](decisions.md) and [`memorycard-design.md`](memorycard-design.md) at the start of every session, work only on the **current phase**, and stop at its review checkpoint. Nothing is committed, pushed, published, or deployed without the owner's explicit approval.

**Status (2026-12-08): the current Memorycard development cycle is concluded with the D125–D126 release; only maintenance remains (the bullets below and [`release-runbook.md`](release-runbook.md) §14).**

**Current phase: Milestone 4 (Phase 7, production preparation), Checkpoint A (the local release candidate) is approved, and the hardening requested with it is complete (2026-12-04, D73); Checkpoint B (real-data dress rehearsal) is complete: the owner approved the dashboard and the rehearsal was closed and cleaned up on 2026-12-06 (D97; avatars and further visual refinement wait until after launch); Checkpoint C (production-host rehearsal on the Pi) is complete (2026-12-06, D99); Checkpoint D (the production website and API release) is complete (2026-12-06, D101); Checkpoint E (Memorycard launch and the frontend release) is complete (2026-12-06, D102): Memorycard is live in production, with `/memorycard` public, reactions on new posts and the silent 08:00 recap. Remaining: the release-time backups' retention and merging the release branches.** **Post-launch frontend refinement (D103, 2026-12-06; D104 to D107, 2026-12-07):** featured Daily winners, profile personal bests and horizontal all-time cards, then the owner's arcade artwork on the Daily results, Daily winners and Personal bests (revised to the owner's mockup the same day, then corrected so the Daily results and desktop personal bests show the whole cabinet artwork with its base, uncropped), then D105: the phone Historical stats end with Recent performance, and the desktop personal bests read as high-score screens; then D106: the owner's pixel-art trophy on the Daily winners; then D107: inset panels for the Daily results' group statistics and Tradle guesses, on `memorycard-frontend-refinement` (from `memorycard-m4-release-prep` at `0764f75`, whose client code is the released `ad763cb`); approved by the owner and released to production on 2026-12-07 with the frontend-only workflow (runbook §4) at `8784c9d` (`trunk` fast-forwarded; no backend, database, bot or infrastructure changes); then D108, fixes from the owner's production review: the Daily winners' names always go under the game chip on phones and always inside the screen from 640 px, shipped the same way (the phone part first, at `7123feb`). Then, on the same branch: D109–D111 (the Daily winners' names lead; restrained Leaderboard and Streaks; simplified Historical stats), and the first two groups of a broader visual refinement, approved by the owner on 2026-12-07: D112 (Paper retired, one dark theme), D113 (shared visual restraint) and D114 (restrained Daily results); then the third group, D115 (restrained remaining pages: Leaderboards tables, Historical stats polish, softer featured-card shadows, Analysis and profile details), approved by the owner; and D116 (lighter navigation: the primary bar's one-pixel outline, flat game-bar segments); then D117 (the phones' Daily winners on the owner's wide CRT screen, phosphor-green winner names, the navigation under the logo) D118 (soft game-colour washes on the Daily results banners) and D119 (the same wash on the Leaderboards and profile summary banners; Win % beside the average on the Leaderboards), all approved by the owner and released together on 2026-12-08 as a frontend-only release at `f742f7d` (`trunk` fast-forwarded and pushed; the live `client/dist` backed up first; nothing else restarted). Milestone 3 (Phase 5, the `/memorycard` dashboard) was approved on 2026-12-04. Local commits only, on `memorycard-m4-release-prep` here (stacked on `memorycard-m3-dashboard`, `memorycard-m2-stats-recaps` and `memorycard-m1-ingestion`) and `m4-release-prep` in Memorycard (stacked on `m2-import-recaps` and `m1-live-bot`); nothing pushed, merged or deployed. V6 (erasure) is applied to the local pwDEV (after a verified backup and an isolated rehearsal); pwDEV holds no Memorycard data. The release procedure is [`release-runbook.md`](release-runbook.md).
- **Phase 0:** complete and merged into `trunk` on 2026-12-02.
- **Phase 1:** approved with amendments on 2026-12-02; its documentation is final.
- **Phases 2, 3a and 3b:** complete on 2026-12-02, in the private Memorycard repository. The parsers needed no change after the real-history dry run (summary under Phase 3 below; details in [`decisions.md`](decisions.md)).
- **Phase 4a** was split into five checkpoints, 4a.1–4a.5. 4a.1 is complete; the rest follow the milestone cadence below.
- **The site redesign (D1, Phase 6) is deferred indefinitely** (2026-12-03).
- **Deployed:** the website and API release (Checkpoint D) and the Memorycard launch (Checkpoint E) on 2026-12-06, the D109–D119 frontend release on 2026-12-08 at `f742f7d`, the D122–D123 bot patch on 2026-12-08, the D121–D124 release (API, bot and frontend) on 2026-12-08 at `9af5225` (Memorycard `4b6d7d5`), the D125–D126 release (API and frontend) on 2026-12-08 at `8229420`, the D127–D141 frontend release on 2026-12-09 at `7ed51b2`, the D142 frontend release on 2026-12-09 at `3eb664c`, the D143–D144 frontend release on 2026-12-09 at `fe42b23`, and the recap medals-divider bot release on 2026-12-09 (Memorycard `9a6ad8b`); see [`release-runbook.md`](release-runbook.md).
- **D121 (the Medal Chest, server-computed medals):** released on 2026-12-08 with D122–D124 (API, then Memorycard's bot, then the frontend); `memorycard-medal-chest` fast-forwarded into `trunk` and Memorycard's `medal-chest` into `main`. Record in [`release-runbook.md`](release-runbook.md) §13.
- **D122 (medals count from 2026-12-08):** released on 2026-12-08: in the bot patch (`memorycard:medal-cutoff-9f37749e17d8`, 17:48Z, the bot's permanent rollback target), then in the API with D121 (18:40Z).
- **D123 (streak medals at 3, 5, 7, 10, 15 and 20 days):** released on 2026-12-08 in the bot patch (17:48Z), then in the API with D121 (18:40Z).
- **D124 (the Medal Chest's final look: emerald laurels, "Multiwins"):** approved and released on 2026-12-08 with D121 (frontend at 18:44Z).
- **D125 (selectable leaderboard ranking, Win Rate by default, or Average) and D126 (its presentation refinements):** approved and released on 2026-12-08, the API at 20:05Z (`sha-8229420565d4-20261208T195657Z`), then the frontend at 20:07Z, both from `8229420` (`memorycard-ranking-methods` fast-forwarded into `trunk`); no migration; the bot unchanged. Record in [`release-runbook.md`](release-runbook.md) §14.
- **D127 (Memorycard as a standalone app: no site navbar, a sticky view navigation above the logo, "← jakemarten.dev" links at the top and in a new footer):** frontend only; implemented and committed locally on `memorycard-standalone-nav` (from `trunk` at `798fd7c`) on 2026-12-08, awaiting the owner's review; not pushed or deployed. When approved, it ships with the frontend-only workflow (runbook §4).
- **D128 (a quieter phone layout below 640 px: one row of tab navigation, a 200 px logo, plain section headings, "Today" beside the Daily winners heading, a flat date bar):** frontend only; committed locally on the same branch after the owner's review of D127 on 2026-12-08, awaiting the owner's review; not pushed or deployed; ships with D127.
- **D129 (the phone Overview's first screen: the Daily winners reach the bottom of the visible viewport, closed by a "Daily results ⌄" button that scrolls to Daily results):** frontend only; committed locally on the same branch on 2026-12-08, awaiting the owner's review; not pushed or deployed; ships with D127–D128.
- **D130 (experiment: phone winners cards that grow with the screen, a restrained gold tint, a sticky "Daily results" pointer that fades on scroll):** frontend only; committed locally on the same branch on 2026-12-08 for the owner's review; not pushed or deployed; to be kept or reverted (to D129) after review.
- **D131 (one shared phone winners panel with the Medal Chest gradient; rows share the first screen's height; Daily results below the first screen; 60 px pointer fade):** frontend only; supersedes D130; committed locally on the same branch on 2026-12-08 for the owner's review; not pushed or deployed.
- **D132 (stacked, centred CRT winner screens in the shared phone panel: the game's name in pixel type, the winners, the result beside a small trophy and the context line; no trophy column or chips):** frontend only; committed locally on the same branch on 2026-12-08 for the owner's review; not pushed or deployed.
- **D133 (phones: no games line under the logo; larger stacked winner screens where the first screen fits them, otherwise the D128 compact cards, chosen by the small viewport's height):** frontend only; committed locally on the same branch on 2026-12-08 for the owner's review; not pushed or deployed.
- **D134 (phones: cream masthead subtitle, the Daily winners heading inside the stacked panel or centred in the compact heading row, centred section headings; everywhere: the owner's muted MapTap heat palette):** frontend only; committed locally on the same branch on 2026-12-09 for the owner's review before the production release; not pushed or deployed.
- **D127–D141 (the standalone Memorycard navigation, the phone layout and winners panel, the muted MapTap and GeoHistory palettes, and the Overview refinements):** approved and released on 2026-12-09 as a frontend-only release from `7ed51b2` (`memorycard-standalone-nav` fast-forwarded into `trunk`); the D127–D134 entries above describe each step. Record in [`release-runbook.md`](release-runbook.md) §15.
- **The current Memorycard development cycle is concluded (2026-12-09).** Only maintenance remains: the release-time backups' retention (by 2026-12-23), the owner's browser checks of D125–D144, and the items in [`tech-debt.md`](tech-debt.md) (runbook §18, "Remaining maintenance").

| Phase | Status |
| --- | --- |
| 0 Baseline (+ correctness pass) | **Complete** 2026-12-02; merged into `trunk`; not deployed |
| 1 Requirements and architecture | **Approved** 2026-12-02 (with amendments) |
| 2 Memorycard foundation (parsers) | **Complete** 2026-12-02 (private repository) |
| 3a Discord read path, test-server drills | **Complete** 2026-12-02 (private repository) |
| 3b Real-history dry run (read-only) | **Complete** 2026-12-02; legacy-channel access revoked afterwards |
| D1 Design exploration | **Deferred** indefinitely with the redesign |
| 4a.1 Database schema and persistence | **Complete** 2026-12-03; V4 applied to local pwDEV only; not deployed |
| 4a.2 Internal ingestion API and reconciliation | **Implemented and verified** 2026-12-03 (Milestone 1, approved); test-server drills passed |
| 4a.3 Python API client, live events, reactions | **Implemented and verified** 2026-12-03 (Milestone 1, approved); test-server drills passed |
| 4a.4 Checkpoints, retries, catch-up, recovery | **Implemented and verified** 2026-12-03 (Milestone 1, approved); test-server drills passed |
| 4a.5 Local integration test and import rehearsal | **Complete** 2026-12-03: synthetic e2e rehearsal, then the real legacy rehearsal into the disposable drill database (matched the dry run; idempotent); access revoked again |
| 4b Statistics API and daily recaps | **Complete** 2026-12-03: recap drills passed on the test server, the owner's statistics spot check passed, eligibility set (D39), V5 applied to pwDEV |
| 5 `/memorycard` dashboard (within the existing site) | **Complete** 2026-12-04 (Milestone 3): designs approved, final verification passed (D64); not deployed |
| 6 Site redesign | **Deferred** indefinitely; not a Memorycard dependency |
| 7 Full local system test and release prep (Milestone 4) | **Checkpoint A approved** 2026-12-04, hardening done (D65–D73); **Checkpoint B closed** 2026-12-06 (D97); **Checkpoint C complete** 2026-12-06 (D98, D99); **Checkpoint D complete** 2026-12-06 (D100, D101) |
| 8 Production deployment | Not started (explicit approval per step) |

## Goals

1. **Memorycard**: a Discord bot, in its own **private** repository (`~/dev/discord-memorycard`).
   - It records friends' daily geography-game results (MapTap, GeoHistory, Tradle; more later) from a dedicated **scores channel**, plus a one-time import of earlier results from the **legacy channel** (the original conversation channel).
   - `scores` and `legacy` are Memorycard's **role names** for the two channels, not their Discord names. Real channel names and IDs are never published in this repository.
   - It confirms each recorded game with a game-specific reaction.
   - It posts a daily recap.
   - It feeds a public statistics dashboard at **`/memorycard`** on this site.
2. **Redesign** (*deferred indefinitely*, 2026-12-03): a new design system for this site, related to the owner's Cherry Dog site (`~/dev/cherry-dog`, a strictly read-only reference). It is no longer a dependency or deliverable of Memorycard.

### Scope revision (2026-12-03)

- **Finish line:** a fully functioning Discord bot, the historical import, statistics and recaps, and a polished `/memorycard` page integrated into the existing website.
- **Deferred:** the site redesign (D1 and Phase 6). Existing pages keep their current design.
- **Way of working:** larger functional milestones, concise plans, fewer intermediate reviews, and more autonomy over routine implementation decisions (see Working agreements).
- **Unchanged:** engineering quality, meaningful automated tests, privacy protections and production safeguards.

Memorycard is also a portfolio project. The design should stay proportionate, reliable and explainable: no infrastructure without a demonstrated need, and no speculative abstraction.

This repository is **public**. Its docs, tests, and fixtures must never contain Discord IDs, channel IDs, friends' names, real messages, tokens, or visitor data. Examples here are synthetic.

## Architecture (agreed)

```
Discord scores channel ─▶ Memorycard (Python, uv, discord.py) ──HTTP + bearer token──▶ site_api /internal/memorycard/** (Spring Boot)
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
- **Networking:** Memorycard's own Compose file joins the website's default network as an external network (`app_default` on the Pi, `personalwebsite_default` locally) and calls `http://site-api:8080/internal/...`, the API's hyphenated network alias (D98: Tomcat refuses `site_api` in a Host header).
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

- **Milestones (from 2026-12-03):** larger functional milestones, each with a concise plan, focused changes, meaningful tests, and a summary (what changed, how it was tested, what remains). The review happens at the end of the milestone, not at every internal step. Routine implementation decisions within an approved plan don't need separate approval; meaningful deviations from the design are still flagged.
- Git branches per milestone with logical commits. The owner approves every commit, push, image publish, migration applied to pwDEV, Pi connection, Discord connection, and deploy.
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
- **Visual design:** `/memorycard` fits the existing site's look; a site-wide redesign is deferred. The owner takes part in major aesthetic decisions for `/memorycard`.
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

**Checkpoint (done 2026-12-02):** the owner reviewed these docs and approved the documentation commits.

### Phase 2: Memorycard foundation (complete 2026-12-02; private repo; no Discord, no API)
**Outcome:** delivered and accepted as specified below. Python 3.13 (Docker `python:3.13-slim`); dependencies `discord.py`, `aiohttp` and `regex`, with `pytest` and `ruff` for development; the CLI uses `argparse`.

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

### Phase 3: Discord read path and real-history dry run (complete 2026-12-02)
Run as two checkpoints, both complete on 2026-12-02:
- **3a:** the Discord read path, `check-access`, dry-run tooling, and read-only drills on the private test server with the development application.
- **3b:** the authorized, read-only dry run of the real server's history with the production application, after the owner confirmed the group's authorization (2026-12-02).

**Outcome (3b):**
- 695 messages scanned; 364 valid results (MapTap 167, GeoHistory 123, Tradle 74) over 41 consecutive puzzle dates.
- Zero malformed shares, internal parser errors or warnings. **No parser change was needed.**
- Game facts and their remaining uncertainty are recorded in [`decisions.md`](decisions.md) (open item 18) and [`memorycard-design.md`](memorycard-design.md) §3.
- Real history did not exercise duplicates or deletions enough to replace synthetic and integration tests.
- The bot's legacy-channel access was **revoked** after the dry run. Any future access (the Phase 4a.5 rehearsal, the Phase 8 import) needs separate approval.

The original deliverables and acceptance criteria follow.

**Deliverables:**
- **Discord applications:** a development application on a private test server. Then, after the owner confirms the group's authorization, the production application with **read-only** access to the scores channel and, temporarily, the legacy channel.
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
- No unexplained failures in the legacy- and scores-channel dry runs; the owner has spot-checked the totals.
- The Tradle epoch has been checked against real data. *Outcome:* the formula (#1 = 2022-03-07) is verified for #1696–#1733; extrapolation beyond that range stays provisional, and the epoch remains correctable in the catalog.
- Read-path drills on the test server pass.

### D1: Design exploration (deferred indefinitely, 2026-12-03)
Kept for reference; not scheduled.

**Deliverables:**
- 2–3 contrasting style-tile directions, as static pages or a hidden route, covering palette, light/dark, type pairing, rules and dividers, buttons, nav, a stat block, and a sample chart. One tile also shows a Memorycard daily board.
- No direction is assumed.

**Checkpoint:** the owner chooses and refines a direction. Then `docs/design-system.md` is written.

### Phase 4a: Backend ingestion and live bot (five checkpoints)
Phase 4a is split into five checkpoints that together deliver the original Phase 4a scope. Each commit needs the owner's approval. From 2026-12-03, 4a.2–4a.5 are reviewed at the end of the milestones listed after 4a.1, not one by one.

#### 4a.1 Database and persistence foundation (complete 2026-12-03)
- **Website only:**
  - Flyway `V4__games.sql`: additive only; never edit V1–V3. It is finalized from the Phase 3 findings and holds:
    - the game catalog seeds (MapTap, GeoHistory, Tradle);
    - the tables, constraints and indexes;
    - the latest-wins and round views.
  - Java persistence records and focused `JdbcTemplate` repositories, using explicit SQL.
  - Testcontainers PostgreSQL tests (decision 8), including moving the existing context test off the development database.
- **Internal checkpoints:**
  - **A:** documentation sync and the test foundation (complete 2026-12-03).
  - **B:** the V4 migration and its tests (complete 2026-12-03: reviewed, approved and committed; not yet applied to pwDEV). The schema clarifications are D24.
  - **C:** the persistence layer and its tests (complete 2026-12-03: reviewed, approved and committed). The decisions are D25.
  - **Final verification** (complete 2026-12-03, each gate separately authorized):
    - a verified `pg_dump` backup of pwDEV, restored into an isolated disposable database whose fingerprints matched;
    - a rehearsal on a disposable restored copy: V4 applied; the **previous API image started and served reads against the V4 schema** (Flyway warned that the schema is newer and skipped migration); rolling forward again was a no-op;
    - V4 applied to pwDEV through normal Flyway startup of the committed image. Flyway history V1–V4 with unchanged V1–V3 checksums; exactly 7 tables and 3 views added; 3 catalog rows; the other game tables empty;
    - existing website data and schema unchanged (privacy-safe aggregate fingerprints); smoke, frontend build, lint (baseline 14), frontend tests, all 168 backend tests, screenshots and AnalyticsPing passed. The only new analytics rows were the expected local test visits;
    - no new endpoints: `/api/games*`, `/api/internal/*` and unexposed actuator paths return 404.
- Applying a new migration to pwDEV (rebuilding or recreating `site_api`) still needs explicit authorization and a verified backup first.
- **Not included:** endpoints, authentication, validation of game details, reconciliation logic, Caddy or Compose changes.

#### Remaining Memorycard milestones (from 2026-12-03)
Phase numbers are kept so that existing references stay valid; the remaining work is grouped into larger milestones, each reviewed at its end:
1. **Backend ingestion and live bot:** 4a.2–4a.4.
2. **Import rehearsal, statistics and recaps:** 4a.5 and 4b.
3. **`/memorycard` page:** Phase 5.
4. **Release:** Phases 7–8, with explicit approval at every production step.

#### 4a.2 Internal ingestion API, authentication, validation and reconciliation
- **Authentication:** the token filter, with `MEMORYCARD_INGEST_TOKEN` passed through Compose, and the Caddy `/api/internal/*` block. The block lands before any ingestion endpoint can reach a deployed image.
- **Endpoints** (simplified where possible): messages, deletions, channel registration, players and visibility, exclusion, and the game catalog.
- **Validation** (D24: V4's database checks are basic safeguards only, so these are required here):
  - **Per-game metrics:**
    - each game uses its catalog metric (score or attempts);
    - integers must fit `INTEGER`;
    - Tradle `#0` is rejected with a reason code;
    - Tradle `max_attempts` is 1–9;
    - every rejection is a reason code, never a database error.
  - **Per-game `details` shapes:**
    - MapTap: 5 rounds, each a score of 0–100 and one bounded-length emoji;
    - GeoHistory: 5 symbols, each with a known tier or `null`;
    - Tradle: grid rows of 5 squares.
    - Payloads with the wrong shape are rejected, because the round views assume valid shapes.
  - **Privacy-safe issue and failure contracts:**
    - `parse_issues` entries are exactly `{game, position, severity, reason}`, with reasons from a known set of codes;
    - raw text, commentary and Memorycard's local-only `detail` are never accepted;
    - processing-failure codes are codes only.
  - **Public names:** the owner's player endpoint normalizes and validates them, for example NFC and Unicode whitespace trimming. The database rejects only ASCII whitespace and the no-break space at either end.
- **Reconciliation:** transactional whole-message reconciliation (R1–R8, including the amendments for confirmed sets and several puzzles of one game), built on the Checkpoint C repositories (D25). Requirements carried over from D25:
  - **One transaction per message:** lock the message (`findByIdForUpdate`), then apply the stale guard against the locked `revision_at`.
  - **Run under READ COMMITTED**, which player creation assumes.
  - **Deadlocks and serialization failures:** the consistent lock order reduces deadlock risk but does not rule deadlocks out, so these failures need handling, for example a bounded retry of the whole message.
  - **Concurrent handling of the same message** (for example a live event and a catch-up pass): serialize on the message lock, and make the outcome reflect the committed state.
  - **The tombstone race:** a deletion can commit while the same message is being reconciled. Resolve how deletion events, ingestion outcomes and confirmation reactions interact; the counted view's suppression alone does not make the response correct.
  - **Correct ingestion outcomes and confirmation reactions:** the response and the confirmed-game set must match what was actually committed.
  - **Timestamps:** DB `now()` is the transaction start time. Never use it for precedence or stale-revision decisions.
  - **Revision precision:** PostgreSQL stores microseconds. Stale-guard comparisons must use the stored precision.
  - **Privacy-safe logging:** errors are logged with sanitized diagnostics only, without payloads, message content or Discord user IDs.
    - Java records' generated `toString()` prints every field, so persistence records and request DTOs are never logged wholesale.
    - JDBC/PostgreSQL exceptions and their nested causes can contain database values, so raw database exception messages and exception chains that may hold private data are not logged indiscriminately.
- **Tests:** MockMvc for authentication, validation and the absence of IDs; Testcontainers for R1–R8, idempotency and tombstones.

#### Milestone 1 as built (4a.2–4a.4, 2026-12-03)
- **Website** (branch `memorycard-m1-ingestion`): the internal API, validation and reconciliation ([`memorycard-design.md`](memorycard-design.md) §8.1; D26–D28), the Caddy block and its check script, the token in Compose, and the dev-only loopback port. No new migration.
- **Memorycard** (branch `m1-live-bot`): live mode and its Discord allowlist guard, the API client, live events, reactions, sync passes (catch-up, reconciliation, failure retries), `run`, `reprocess` and the owner commands, and `compose.yaml` (validated with `config --quiet`, never started).
- **Contract:** synthetic fixtures generated by Memorycard's real parser are committed in both repositories; each side tests against them and `check_contract_sync.py` keeps the copies identical.
- **Verified locally:**
  - website: the full backend suite (Testcontainers), including concurrency (both orders of the tombstone race), retries, log privacy and the contract;
  - Caddy: `scripts/check-caddy-internal-block.sh` (throwaway container) passes; against the previous Caddyfile it fails with 13 leaks;
  - Memorycard: pytest, ruff, and Memorycard's `scripts/e2e_local.sh`, which runs fake Discord objects through the real parser, client and API on a disposable PostgreSQL and API on 127.0.0.1. It shows creation with 3 confirmations, a duplicate (`unchanged`), a corrupt edit (Tradle retained, 💵 withdrawn) and its fix, a `stale` revision, a newer post and its deletion, and catch-up after an outage with the checkpoint held, then advanced. Counted rows match.
- **Verified with the owner's authorization (2026-12-03):**
  - **Local stack:** `site_api` and `caddy` recreated with the new image, a development token and the loopback port; Flyway history unchanged (V1–V4). Smoke passed. Directly, the internal API answers 200 with the token, 401 without it or with a wrong one, and 404 with a forwarding header. Through the running Caddy, every internal variant answers 404, even with the token. The token is absent from the logs.
  - **Caddy check:** the stub upstream now logs every request, and the script fails unless it received only the expected public requests. That proves blocked requests never reach it.
  - **Test-server drills** (Memorycard's private `docs/discord-operations.md` §8), run against a disposable API and database, never pwDEV. Covered: reactions, a corrupt edit and its fix, removing and re-adding a game by edit, another user's reaction kept, a deletion restoring the earlier submission, catch-up after the bot was offline, a database outage, and a reaction-permission failure. All passed, with no message text in either log. Not exercised by hand (automated tests only): bulk delete, and a kill in the middle of a backlog.
  - **Fix found during review:** permanently refused messages were re-sent every sync pass. They are now held until the message is edited or reprocessed; transient failures are still retried.
- **Not done here:** the import rehearsal (4a.5), statistics, recaps and the dashboard.

#### 4a.3 Memorycard API client, live events and reactions
- **Memorycard:**
  - the API client with retry and backoff;
  - live processing of creates, edits, deletes and bulk deletes in the scores channel;
  - confirmed-set reaction reconciliation;
  - its own Compose file on the external network.
- **Website:** a dev-only loopback port, so the bot can run on the host.
- **Tests and drills:** bot tests with fakes. The test-server drills pass, including a corrupt edit and its fix (the reaction is removed and then restored).

#### 4a.4 Checkpoints, retries, catch-up and recovery
- **Website:** the server-side checkpoint, failure ledger and status endpoints, plus the stored-message listing used for reconciliation.
- **Memorycard:**
  - catch-up on each gateway session;
  - the hourly 72 h reconciliation of edits, deletions and reactions;
  - failure retries;
  - `reprocess`.

#### 4a.5 Full local integration test and historical import rehearsal
- **End-to-end:** bot, API and database run locally.
- **Rehearsal:** the real legacy-channel import into the **disposable drill database** (D37; originally the local database). This needs separate approval and temporary access, which is revoked again afterwards.
- **Acceptance:**
  - the rehearsal matches the Phase 3b report, and a re-run is a no-op;
  - `/api/internal/*` returns 404 through Caddy, including path variants;
  - the existing endpoints are unchanged (smoke script).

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

#### Milestone 2 as built (4a.5 and 4b, 2026-12-03)
- **Website** (branch `memorycard-m2-stats-recaps`, decisions D29–D38):
  - `V5__game_recaps.sql` (additive; the only migration) and its fresh and V4-with-data upgrade tests;
  - `gamestats/`: the Clock and reporting zone, the pure `StatsCalculator`, `GameStatsService`, and the public `/games/**` API with strict validation, fixed error bodies and `no-store` ([`memorycard-design.md`](memorycard-design.md) §9.1, §13.1);
  - internal recap data, claim, sending and completion; the channel summary for import verification; an all-players leaderboard; unresolved recaps and the reporting zone in the owner endpoints (§11.1);
  - recap contract fixtures (`recap-data.json`, `recap-claim.json`) shared with Memorycard;
  - the Caddy check also covers the new internal paths and expects `/api/games/**` to reach the API.
- **Memorycard** (branch `m2-import-recaps`): the resumable `import --channel legacy`, the private dry-run summary and `import verify`, history read-only on Discord with reactions disabled in code, the recap scheduler, formatter and runner (fail-closed recovery, nonce, strict transport guard), and the owner's `stats leaderboard` and `recap preview` (its private `docs/discord-operations.md` §7 and §13).
- **Verified locally (2026-12-03):**
  - website: `./mvnw test` 321 tests, 0 failures (Testcontainers); `*ControllerTest` 28; client `npm run build` and `npm test`; `scripts/check-caddy-internal-block.sh`; `scripts/smoke-local.sh` against the existing stack (unchanged: still the Milestone 1 image, pwDEV at V4);
  - Memorycard: pytest (740), ruff, the contract sync, and `scripts/e2e_local.sh`, which now also runs a synthetic 208-message legacy rehearsal (interrupted, resumed, verified with zero differences, reprocessed unchanged, frozen, no reactions) and a recap whose post succeeds but whose response is lost (recovered by a takeover's marker search: exactly one post).
- **Completion (2026-12-03, each step authorized by the owner):**
  - **V5 on pwDEV:** a fresh `pg_dump` backup (private, checksummed) restored into an isolated container with matching fingerprints; a rehearsal on a restored copy (the Milestone 2 image applied V5; the **previous image started and served every read against V5**, `/games` 404 there; rolling forward again was a no-op); then V5 applied to pwDEV through normal startup. V1–V4 checksums and all pre-existing data and schema fingerprints unchanged; `game_recaps` empty; smoke, screenshots and AnalyticsPing (11 expected local rows), client build, tests and lint (baseline 14) passed; `/api/games*` answers through Caddy with `no-store`, `/api/internal/*` and other actuator paths 404. The previous image is kept locally (`personalwebsite-site_api:m1-8c9f570`).
  - **Recap drills** on the test server with the development application and the disposable drill API (details in Memorycard's `docs/discord-operations.md` §8): crash after posting (a loopback proxy dropped the confirmation; the restarted bot waited for the lease, found the marker and recorded the same message, no second post), restart after posting, a scheduled silent post (no notification, no ping), an empty day (`skipped_empty`), a start after the cutoff (`missed`), DST on a simulated clock, and the server's refusal of every date but New York yesterday. No message text or tokens in either log.
  - **Real legacy rehearsal** into a fresh drill database with temporary read-only access (production application): the fresh dry run matched Phase 3b (615 messages, 357 counted: MapTap 163, GeoHistory 120, Tradle 74); the live import stored 341 messages with no failures; `import verify` found no differences; a re-run scanned nothing new and a full reprocess returned all 341 `unchanged`; freezing refused further imports. No reactions or posts; all players hidden by default, so the public endpoints showed nothing; pwDEV untouched. Access was revoked and `check-access` passed; the drill environment was removed.
  - **Statistics spot check** by the owner (participation, averages, tied ranks, Tradle failures): correct. **Eligibility** was reviewed against real participation and changed to a floor of 3, now configurable (D39).

### Phase 5: `/memorycard` dashboard
A polished page integrated into the **existing** site design. Design tokens and primitives are added only as far as `/memorycard` needs them; no site-wide design system or restyling of other pages.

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

#### Milestone 3 as built (Phase 5, 2026-12-04; designs approved, final verification passed)
- **Scope** (approved 2026-12-03 with the owner's refinements; decisions D40–D46): the four-view dashboard ([`memorycard-design.md`](memorycard-design.md) §14.1) following the owner's mockup and logo; the scoped paper/night theme with promotable tokens; four read-only API additions (§9.1); the development preview recorded from the real API; no migration; Memorycard unchanged.
- **Commits** on `memorycard-m3-dashboard`: the API additions and their tests; the preview fixture generator and fixtures; the data layer and preview; the dashboard; the smoke, screenshot and build-guard scripts; a night-theme contrast fix; these docs.
- **Verified locally (2026-12-04):**
  - `./mvnw test` (full suite, Testcontainers), including the fixture drift check; client `npm run build`, `npm test` (27 tests), `npm run lint` (exactly the baseline's 14 problems), `scripts/check-memorycard-build.mjs` (no preview data in `dist`);
  - the local `site_api` rebuilt with the API additions (Flyway still V5, no data inserted; the previous image remains tagged `personalwebsite-site_api:m2-eligibility`); `scripts/smoke-local.sh`, now with the games endpoints (shape, no IDs, 400/404) and the `/memorycard` routes; `scripts/check-caddy-internal-block.sh`;
  - `capture-screenshots.mjs` against the built site: existing pages unchanged apart from the new navigation link, AnalyticsPing on every page, no console errors, and `/memorycard` showing its empty states on the real (empty) API;
  - the preview captures at 1920 (added in the Overview refinement pass), 1440, 768, 390 and 320 px in both themes (overview, a tie day, leaderboards, players, a profile, analysis per game, empty and error states): no page wider than the viewport, no console errors besides a pre-existing dev-only React warning from `NavSocials`;
  - keyboard and focus (tabs, controls, sortable headers, expandable rows, theme toggle), chart data tables, reduced motion, and contrast of the text pairs in both themes (a night-theme shortfall was found and fixed).
- **Refinement passes (2026-12-04, D47–D63):** the owner's visual review ran as a series of refinement passes over all four views, each verified and committed locally; the designs were approved on 2026-12-04. Later API additions, all read-only and additive: per-player perfect rounds and weighted loss, and per-player GeoHistory round tiers (D62); Tradle's guesses by player reuse the leaderboard's per-player distributions (D63).
- **Final verification (2026-12-04, D64)**, one consolidated pass against the Milestone 2 baseline (`memorycard-m2-stats-recaps`):
  - **Tests:** `./mvnw test` 360 passed (Testcontainers, including the fixture drift check); client `npm test` 37 passed, `tsc` clean, `npm run lint` at exactly the baseline's 14 problems, `npm run build` and `check-memorycard-build.mjs` passed. Memorycard's suite: 740 passed and 3 end-to-end tests skipped by design, which then passed through its `scripts/e2e_local.sh` against a disposable API built from this branch, with no changes to that repository.
  - **Live behaviour, on the production-style build (Caddy `:8088`, the real empty API):** the smoke and Caddy internal-block scripts; the Overview's midnight rollover in New York with a fake clock (a following tab moves to the new day, pinned and recap dates stay); refresh polling stopping while hidden and after leaving; the catalog refresh; `?preview` ignored; the existing pages' screenshots, AnalyticsPing and console.
  - **With data:** the preview, and the production build fed the recorded fixtures through request interception (with 40-character names). All four views and their game variants at 320, 390, 768, 1,024, 1,440 and 1,920 px in both themes had no page-level horizontal overflow (wide leaderboards scroll inside their panels by design).
  - **Interactions and accessibility:** game history expansion and "Show more", game and timeframe switching with Back and Forward, independent leaderboard sorts in the URL, custom-range validation, invalid parameters, the player directory, switching and game navigation, the forced empty, error, partial and slow states on every view, logo playback and reduced motion, keyboard focus on every control, and segment contrast.
  - **Statistics:** the per-player GeoHistory round tiers and Tradle distributions sum exactly to the overall figures in every recorded range, with no scores in the GeoHistory breakdown.
  - **Fixes:** listed in D64.
- **Not yet done:** a check on the rehearsal dataset (pwDEV has no game data, and synthetic or real results are not to be inserted there; the preview is the stand-in); Phase 5's categorical player palette (deferred, D46).

### Phase 6: Site redesign, page by page (deferred indefinitely, 2026-12-03)
Not a Memorycard dependency or deliverable. Kept for reference; not scheduled.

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
- **Database:** a tested backup and restore, and an actual test of Flyway rollback behavior in production conditions (verified locally for V4 only) and a rehearsed failing migration.
- **Images:** ARM64 builds for both the API and Memorycard.
- **Identities:** players are enrolled automatically on their first valid scores-channel result under their Discord nickname (D83); the owner's renames, opt-outs and erasures always win and are re-applied after any restore.

**Scope:**
- An end-to-end local run: bot, API, database, dashboard, recaps.
- The security and privacy review.
- A release checklist with rollback steps.

**Checkpoint:** the owner's go/no-go.

#### Milestone 4 plan (approved 2026-12-04)

Three checkpoints, each stopping for the owner's review: **A**, the local release candidate (no production, Discord or registry access); **B**, a real-data dress rehearsal in a disposable database with the release-candidate API, the real legacy import, the proposed public names and the production-build dashboard behind a throwaway Caddy (temporary read-only legacy access, revoked afterwards); **C**, a production-host rehearsal on the Pi: read-only inventory, a verified production backup, the migrations on an isolated restored copy with the ARM64 images, the current production image against the migrated copy, the cloudflared version, GHCR publishing from a pushed commit, and `deploy-frontend.sh --dry-run`, ending in the go/no-go for Milestone 5. Then `trunk` is fast-forwarded to the rehearsed commit (runbook §2). Decisions D65–D72.

#### Checkpoint A as built (2026-12-04)

- **Dependencies:** `npm audit fix` without `--force` (0 findings; D71). Java advisories reviewed and reported (tech-debt, section A; an upgrade awaits the owner's decision); no Python advisories.
- **Privacy:** referrer origins and bare paths in the public analytics (D70); erasure through V6, the internal endpoint and Memorycard's `players erase`, serialized with ingestion and never undone by any ingestion path (D65); persisted data reviewed for personal data (design §12).
- **Scripts:** `check-internal-block-live.sh`, `env-set-secret.sh`, `backup-prod-db.sh` with `db-fingerprints.sql`, each tested locally.
- **Rehearsals on restored copies of pwDEV, isolated on an internal network:** the release candidate applied V6 with every existing table's fingerprint unchanged; the Milestone 3 image started and served against V6; rolling forward was a no-op; a deliberately failing migration stopped the API and left no history row or partial object, and the previous image served again. V6 was then applied to pwDEV after a verified backup.
- **Builds and configuration:** ARM64 images of the API (`deploy-backend.sh --build`) and Memorycard from committed source; Memorycard's image tag parameterized; the merged production Compose files validated with a dummy env (loopback Caddy publish, the token and eligibility variables reaching `site_api`).
- **Hardening before Checkpoint B** (owner's request after approving Checkpoint A, 2026-12-04; D73): Spring Boot 3.5.16 with Tomcat 10.1.62 (no remaining Tomcat advisories; the rest assessed in tech-debt); bounded json-file logs for every container; an end-to-end erasure test through the CLI; backups that never let a failed run displace the last good one; an offline Trivy procedure and scan of the release and production images. Referrers were confirmed to be returned as origins only (D70); the `path` field of `/stats/recent` is the visited page on this site, without query or fragment.
- **Not done here, by design:** anything on the Pi, Discord, GHCR, pushes and merges.
- **Checkpoint B, real-data dress rehearsal (2026-12-05 to 2026-12-06, closed 2026-12-06, D97; disposable stack `scripts/rehearsal-stack.sh`, tmpfs database, loopback only):** least privilege confirmed with `check-access`; the legacy import matched its dry run with zero differences (`import verify`), re-import and `reprocess` changed nothing, the channel was frozen, and temporary legacy access was revoked and verified; the scores backlog was sent without reactions and verified against its dry run, and a re-run changed nothing. Automatic enrollment (D83) was implemented, then rehearsed by refreshing the API at the new commit with the database kept and re-sending the scores backlog: every scores-channel poster was enrolled under their server nickname, the legacy-only players were published by ID with their current Discord names, and every player's identity was checked by Discord user ID against the private mapping. Public and internal leaderboards are identical (all players public), directory counts and averages match the database, the recap preview matches the public daily board, a scan of every public games endpoint found no Discord IDs and `no-store` throughout, and the internal routes are blocked at the rehearsal Caddy. No messages posted and no reactions sent. The dashboard refinements that followed, through D96, were reviewed on this data, with the stack refreshed after each one.
- **Checkpoint B closure (2026-12-06, D97):** the owner approved the real-data dashboard review. A final read-only review at the closing commit confirmed: all 7 players public with names, slugs and an enrollment time; the 35% rule (D84) on every game over all time and three shorter ranges (`minPlayed = ceil(0.35 × available)`, only eligible players ranked); recap previews for three days rendered from the API alone, matching the public daily boards; 47 public games responses with `no-store` and no ID-like keys or 17+-digit numbers; the internal routes blocked at the rehearsal Caddy. Then the stack was taken down (containers, network, tmpfs database, frontend snapshot, `.env.rehearsal`), and Memorycard's real-data dry-run reports were shredded under the retention rule (runbook §11). Four drill databases left on disk by Memorycard's `drill_api.sh` were found and removed, among them the Milestone 2 real legacy rehearsal: its `down` keeps the anonymous data volume. That is recorded as a Memorycard known limitation. pwDEV and its only backup hold no Memorycard rows. Legacy-channel access stays revoked: it was revoked and verified with `check-access` during the rehearsal and has not been granted since. The closure made no Discord connection, and production's `.env.prod` has no legacy channel. Neither repository tracks player names, Discord IDs or secrets, in its files or its history. Consolidated checks and refreshed ARM64 release candidates and scans are recorded in D97 and tech-debt.
- **Checkpoint C scope, updated at B's closure (D97; not started; the owner's approval at every step):**
  - A read-only inventory of the Pi: Compose files, image tags, volumes, disk and memory, the running cloudflared version, and the Caddy port binding.
  - A verified production backup (`backup-prod-db.sh --verify`).
  - V4–V6 applied on an isolated restored copy with the ARM64 API candidate, and the current production image started against the migrated copy.
  - Pin cloudflared to the version read (runbook §12) and confirm D67's loopback Caddy binding against the tunnel's target.
  - With approval, push the release branches, then `deploy-backend.sh --publish` from the pushed commit (GHCR pull authentication on the Pi) and `deploy-frontend.sh --dry-run`.
  - Transfer the Memorycard image (`docker save | ssh docker load`), then `--help` and `check-access` on the Pi, and rescan the images actually present there.
  - Review the Discord channel permissions; the production token is reset only at launch (D66).
  - Confirm the order: the API (D83 or later) live and checked before the bot sends anything (runbook §1).
  - The automatic enrollment and exceptions-register workflow (D83) needs nothing on the Pi beyond the private register.
  - It ends in the go/no-go for Milestone 5. `trunk` is fast-forwarded to the rehearsed commit afterwards (runbook §2).
- **Checkpoint C as run (2026-12-06, D99; on the Pi over SSH from the desktop; nothing in production changed):**
  - **Inventory (read-only):**
    - Raspberry Pi 5, 4 GB RAM (about 3 GB available), 200 MB swap, 4 cores, and 101 GB free on the SD card. Docker 28.5.1 and Compose 2.40.1. The memory cgroup is disabled, so containers have no memory limits (tech-debt).
    - Production runs project `app` (Caddy, `site_api` `V742026`, postgres 15.14, cloudflared 2026.6.1), up 84 days. The checkout is at `9b0f0b5`, 7 commits behind `origin/trunk`, so it fast-forwards to the release. The database is V1–V3 with 957 page views.
    - The tunnel reaches `http://caddy:80` over the Docker network, and Caddy publishes 8088 on all interfaces. The internal path reaches the old API, which has no such route (404).
    - There were no backups and no cron. GHCR pulls are anonymous, and `.env` was mode 644.
  - **Backup:** `backup-prod-db.sh --prod --verify` gave a verified dump with matching fingerprints.
  - **Isolated rehearsal**, on networks `m4r-int` (internal) and `m4r-edge`, volume `m4r-pgdata`, containers `m4r-*`, with CPU limits and a 512 MB JVM heap cap; production's containers, volumes and network were never attached:
    - Restored copy: fingerprints identical to the backup.
    - Release API (ARM64 candidate): V4–V6 in 0.25 s, existing tables unchanged; serving after 15 s, 260–290 MB RSS; an unauthenticated internal request answered 401.
    - Release Caddyfile and frontend on Pi loopback, through an SSH tunnel: smoke test (53 checks), live block check, every page with `AnalyticsPing` and no console errors, and a synthetic contract message enrolling 2 players with no IDs in public responses.
    - Rollback: the production image ran against V6 and migrated nothing; its endpoints answered 200.
    - Roll-forward: a no-op.
    - postgres 15.20 on the same volume (identical fingerprints) and Caddy 2.11.9 also rehearsed.
    - Memorycard ran on the Pi in dry-run mode against the rehearsal API, directly and through `compose.yaml`; about 50 MB RSS with discord.py loaded.
  - **Found and fixed:** Tomcat refused the bot's `http://site_api:8080` with 400 (an underscore in the Host header). The API now has the alias `site-api` (D98).
  - **Resources:** projected production use is the current about 430 MB of containers, plus about 0–30 MB for the new API and 50–100 MB for the bot, against about 3 GB available. Disk grows by about 450 MB of images, and the database stays in megabytes.
  - **Afterwards:** every rehearsal container, network, volume, image and file was removed. Production's start times, image IDs, checkout, web root and `.env` were unchanged, and the live site answered 200 throughout (polled from outside every 30 s).
- **Checkpoint D as run (2026-12-06, D101; on the Pi over SSH from the desktop):**
  - **Release:** the recap was redesigned first as a winners announcement (D100; Memorycard `08e73bf`, final bot image rebuilt and scanned: the same 59 high findings as before, all in the base image). The website release commit `ad763cb` (cloudflared pinned to 2026.12.0 by digest after checking provenance and its scan) was pushed, the API image published as `sha-ad763cb971f8-20261207T012207Z` (layers identical to the rehearsed image), and `trunk` fast-forwarded to it.
  - **Backups:** `.env` set to 600 first; a fresh `--verify` backup (fingerprints matched: V1–V3, 957 page views); copies of `.env`, the Compose files and Caddyfile, and `client/dist`.
  - **Order:** `git pull --ff-only` to `ad763cb`; Caddy 2.11.9, PostgreSQL 15.20 and cloudflared 2026.12.0 pulled (image IDs equal to the rehearsed ones); `CADDY_PORT=127.0.0.1:8088`; Caddy recreated (block loaded, throwaway and live checks passed on the Pi and through Cloudflare, only loopback listening); the API recreated with no token (healthy after 16 s; V4–V6 `success`; existing tables identical to the backup; `site-api` 200 and `site_api` 400 on the Docker network; smoke test, Pi metrics and stats endpoints passed); PostgreSQL recreated (identical fingerprints; the API reconnected by itself); cloudflared recreated (4 tunnel connections; every page 200).
  - **Token:** set in both env files only after the public block was verified; then the API was recreated: 401 without or with a wrong token on the Docker network, Caddy's empty 404 through Caddy and Cloudflare (every live check passed again), Memorycard's `status` authenticated from a one-off dry-run container, and the token is absent from the API logs.
  - **Nightly backups** enabled (runbook §3), tested in a cron-like environment.
  - **Resources afterwards:** API about 295 MB RSS, Caddy 47 MB, cloudflared 40 MB; about 2.9 GB of memory available, 100 GB of disk free.
  - **Not done (Checkpoint E):** the frontend `--apply` (dry run only), Discord, the bot, the import and recaps. No rollback was needed; `V742026` and the pre-release backups stay on the Pi.
- **Checkpoint E as run (2026-12-06, D102; on the Pi over SSH from the desktop; times UTC, the evening of 2026-12-06 in New York):**
  - **Token and access:** the owner reset the production Discord token and entered it on the Pi; the desktop's old copy was removed. View Channel and Read Message History in both channels, nothing else; `check-access` confirmed least privilege.
  - **Legacy import:** registered, dry run, import and `import verify` with zero differences, frozen; legacy access revoked by the owner and confirmed with `check-access`; the temporary channel ID removed from the Pi. History never gets reactions.
  - **Scores backlog:** a read-only dry run, then the bot started live with reactions off (01:47Z) and caught up the same messages with no failures and no reactions.
  - **Players:** scores-channel posters enrolled under their server nicknames (D83); legacy-only players published by ID; all 7 public. The owner did not wait for the pinned notice.
  - **Frontend:** `deploy-frontend.sh --apply` from the pushed release commit, after a `dist` backup; every page loaded the new build in a headless browser with no console or HTTP errors and exactly one `AnalyticsPing` each (answered inside the browser, so no test rows reached the analytics). Smoke test and Caddy internal block passed; a scan of every public games endpoint found no Discord IDs and `no-store` throughout.
  - **Go-live:** Add Reactions and Send Messages granted in the scores channel only; `reactions-since` set to the exact go-live time (03:18:19Z); recaps enabled (silent, mentions off, 08:00 New York, the dashboard link). The startup catch-up for the day before the cutoff was refused, so nothing was posted. Two posts made between the permission grant and the cutoff have no reaction, as intended.
  - **Cleanup:** the temporary command wrapper and the production dry-run reports were removed from the Pi. Release-time backups (`.env` copies, `dist` archives, pre-release dumps) are deleted by 2026-12-21 (runbook §11).
  - **To observe:** the first reaction on a new post and the first recap at 08:00 New York on 2026-12-07.

### Phase 8: Production deployment (explicit approval at every step)
The detailed order is [`release-runbook.md`](release-runbook.md). The API (steps 1–4, Checkpoint D) is live and checked before the bot sends anything: an API older than D83 refuses the bot's `authorName` field (runbook §1).

**Steps:**
1. Database backup.
2. Publish the API image and switch its tag.
3. Update the Caddyfile.
4. Add the ingestion token to the production `.env` (append; never overwrite).
5. Deliver the Memorycard image, and set its production `.env` (Discord token, ingestion token).
6. Start the bot with live features off. Grant temporary legacy-channel access (with approval), run the legacy-channel import, verify its counts against the dry-run report, **freeze** the legacy channel, and **revoke** legacy-channel access (confirm with `check-access`).
7. Import the scores-channel backlog (no reactions).
8. Set `reactions_since` and enable the live reactions and the daily recaps.
9. Publish `/memorycard` after the owner's spot check of the enrolled names and the legacy-only players are published by ID (D83).

## Inputs

**Received for Phase 1:**
- example messages for each game;
- channel facts: the legacy channel from 2026-10-23, then the dedicated scores channel; no threads; players post only their own results;
- the players' timezones;
- confirmation of Discord administration rights;
- agreement to separate development and production applications;
- Cherry Dog as the design reference.

Anonymized examples are kept only in the private repository.

**Received since:** the group's authorization for processing the legacy-channel history, confirmed by the owner on 2026-12-02 before the Phase 3b dry run.

**Still needed:**
- Before publishing: each player's public name and visibility.
- For `/memorycard` (Phase 5): any design inspiration.
