# Technical debt and known issues

Triaged in Phase 0 (2026-12-02) and updated after the baseline correctness pass the same day. Fix items in focused, separately approved changes, not bundled into unrelated work. "Confirmed" means it was reproduced locally; other items come from reading the code.

## A. Prerequisites for a future production release

None of these block local development. **All of them must be done, or explicitly waived by the owner, before the next production release** (Phases 7–8 in [`integration-plan.md`](integration-plan.md)).

### Security

| Issue | Details | Handling |
| --- | --- | --- |
| Caddy proxies every `/api/*` path publicly | `caddy/Caddyfile` | **Fixed in the repository (Milestone 1, 2026-12-03; not deployed):** `handle /api/internal*` answers 404 before `/api/*` is proxied. `scripts/check-caddy-internal-block.sh` checks 13 path variants against a throwaway Caddy, and the API also refuses any internal request carrying proxy headers (404). **Remaining:** deploy this Caddyfile with, or before, the first image that contains the internal endpoints, and repeat the check through the production Caddy. **Checkpoint A (2026-12-04):** `scripts/check-internal-block-live.sh BASE_URL` checks a running site read-only (15 variants must get Caddy's empty 404; a JSON 404 from the API counts as a missing block). The runbook ([`release-runbook.md`](release-runbook.md) §4–5) recreates Caddy explicitly and runs both checks; it never restores an unblocked Caddyfile while the API has a token. |
| Ingestion token handling | Not yet created on the Pi (`MEMORYCARD_INGEST_TOKEN`). Compose passes it to `site_api`; empty or shorter than 32 characters disables the internal API (404). | Generated on the Pi in Checkpoint D by `scripts/env-set-secret.sh` (Checkpoint A, 2026-12-04: tested on scratch files), which writes the same value to the website `.env` and Memorycard's `.env.prod`, refuses an existing value without `--replace`, keeps one line per key, mode 600, and never displays it. Never commit, log, or show it. |
| Discord bot tokens | Development and production applications exist (D16). The production token has been kept on the desktop since Phase 3b. | Reset the production token at launch and keep the new one only in the Pi's `.env.prod` (D66; runbook §6, `env-set-secret.sh --stdin --replace`). Never commit, log, or show a token; reset it if exposed. |
| Discord channel permissions | Not yet configured. The bot inherits @everyone's access. | Before release, review the bot role's overwrites. It needs the scores channel only (View, Read History, Add Reactions, Send Messages; Send Messages only once recaps are enabled). Legacy-channel access is granted only for an authorized scan or import and revoked afterwards (it was revoked after the Phase 3b dry run). Every other channel visible to @everyone has an explicit deny. Confirm with Memorycard's `check-access`. |
| Player consent records | Not yet collected (open decision 13) | Launch policy D69: existing players who agreed are public at launch, everyone else hidden. The owner supplies each record to a private register; procedure and fields in the runbook §9. Nothing is fabricated. |
| Privacy review | `/stats/recent` returns full referrer URLs, which can contain query strings. Games data adds player identities. | Phase 7 privacy review. Verify that public `/api/games/**` responses contain no Discord IDs or source metadata and exclude hidden players from every aggregate ([`memorycard-design.md`](memorycard-design.md) §12). **Automated since Milestone 2 (2026-12-03):** Testcontainers tests check hidden-player isolation in every endpoint's aggregates, consent withdrawal, the identical 404 for hidden and unknown slugs, `no-store`, and scan every public response for ID-like keys and 17+-digit numbers. The Phase 7 review repeats this through the production Caddy. **Checkpoint A (2026-12-04):** `/stats/recent` now returns referrer origins and bare paths, and the top-pages and top-referrers aggregates group by bare path and host (D70). The persisted data was reviewed for personal data and erasure added (D65; [`memorycard-design.md`](memorycard-design.md) §12). Remaining: the real-data review (Checkpoint B) and the production and Cloudflare checks (C, D). |
| Java dependency advisories (Spring Boot 3.5.6) | OSV review, 2026-12-04: Tomcat 10.1.46, Spring Framework 6.2.11, Jackson 2.19.2, Micrometer 1.15.4, Spring Data 3.5.4, PostgreSQL JDBC 42.7.7 and Logback 1.5.18 have published advisories (9 critical, 29 high). None of the critical ones concerns a feature the API uses (servlet security constraints, Tomcat authentication realms, HTTP/2, AJP, the rewrite valve, Server-Sent Events, XSLT views); the most relevant are a request-smuggling fix (Tomcat 10.1.52, behind Caddy) and Jackson parser DoS limits. Python dependencies: no advisories. Base images use floating tags. | Owner's decision: a patch upgrade to Spring Boot 3.5.16 (Tomcat 10.1.55, Spring Framework 6.2.19, Jackson 2.21.4, PostgreSQL JDBC 42.7.11) before Checkpoint C, optionally with a `tomcat.version` override to 10.1.58; otherwise accept and record. Run an image scanner (for example Trivy) over both ARM64 images in Checkpoint C. |
| Cloudflare headers trusted as-is | Anyone who reaches Caddy directly on the LAN can spoof `CF-Connecting-IP`/`CF-IPCountry`. | D67: bind Caddy to loopback with `CADDY_PORT=127.0.0.1:<port>` (validated locally with the merged Compose files, 2026-12-04) if the tunnel's target and LAN use allow it; confirmed in Checkpoint C, otherwise accepted and documented. |
| Unpinned `cloudflare/cloudflared:latest` | An unscoped pull could silently change the tunnel binary. | Read the running version in Checkpoint C, then pin it in `docker-compose.prod.yml` (runbook §12). |

### Deployment

| Issue | Details | Handling |
| --- | --- | --- |
| Deploy scripts never run against the Pi or GHCR | `deploy-backend.sh --build` ran locally on 2026-12-04 (ARM64 image from committed source; nothing pushed). `--publish`, GHCR pull authentication on the Pi and `deploy-frontend.sh` are still unexercised. | Checkpoint C, with approval: `--publish` from a pushed, reviewed commit (runbook §2), then `deploy-frontend.sh --dry-run`. `--apply` only in Checkpoint D. |
| Release ordering and compatibility | Backend and frontend deploy separately. | Each release states which half goes first. The 2026-12 date fixes work with either order. **Milestone 3:** the backend goes first. The dashboard needs the Milestone 2 statistics API and the Milestone 3 read-only additions (`/games/players`, `/games/{game}/records`, `?player=` on `/rounds`, per-player MapTap and GeoHistory rounds); an older API would leave its panels in their error state. Neither needs a migration beyond V5. |
| Memorycard delivery to the Pi | Decided (D66): `docker save \| ssh docker load`, no registry. Its `compose.yaml` takes the tag from `MEMORYCARD_IMAGE` (2026-12-04) and the Pi uses `--no-build` with `WEBSITE_NETWORK=app_default`; the ARM64 image builds locally from a commit. | First transfer and start on the Pi in Checkpoint C (`memorycard --help`, `check-access`), with approval. |

### Database

| Issue | Details | Handling |
| --- | --- | --- |
| Production backup and restore untested | `scripts/backup-prod-db.sh` (2026-12-04): dump with the container's own credentials, checksum, lock, 14-day pruning of its own files, and `--verify` (an isolated restore compared by `scripts/db-fingerprints.sql`). Verified locally against pwDEV, including pruning and the lock. Not yet run on the Pi. | Checkpoint C: a verified production backup with matching fingerprints; nightly scheduling with approval (D72). |
| V5 (`game_recaps`) and V6 (erasure) not yet applied to production | V5 applied to pwDEV on 2026-12-03 and V6 on 2026-12-04, each after a verified backup and a rehearsal on a restored copy. Production still runs without V4–V6; starting the release image there applies them. | The same backup, rehearsal and previous-image start, on the Pi with production data (Checkpoint C). |
| **Flyway rollback behavior unverified in production** | **Verified locally for V4 and V5 on 2026-12-03:** on a disposable copy of pwDEV, the previous API image started and served reads against the V4 schema. Flyway 11.7.2 warned that the schema is newer than its latest migration and skipped migrating, which is the default `*:future` handling. Rolling forward again was a no-op. Not verified: the ARM64 production image, production data, and future migrations (a non-additive one could break an older image). A deliberately failing migration has not been rehearsed. | Before each production release with a migration: back up, and rehearse the migration plus a start of the previous image on a restored copy. Rehearse a failing migration in Phase 7. **Checkpoint A (2026-12-04):** on a restored copy of pwDEV, the release candidate applied V6, the Milestone 3 image then started and served against V6, and rolling forward was a no-op. A deliberately failing migration (an uncommitted V7 that creates a table, adds a column, inserts and then divides by zero) stopped the API at startup and left no history row, table or column; the fingerprints were unchanged and the previous image served again. Remaining: the same on the Pi with ARM64 images and the actual production image (Checkpoint C). |

## B. Fix in, or just before, the phase that touches it

Items tied to the site redesign (Phase 5/6 below) are deferred with it (2026-12-03). Fix them opportunistically, or in Phase 5 when `/memorycard` touches the same code.

| Issue | Where | Notes |
| --- | --- | --- |
| Tailwind 4.0.12: some classes generate no CSS | `text-shadow-*` (Tailwind 4.1+), `prose`/`prose-invert` (no typography plugin), `text-md`, `shadow-inset-*`, `font-paragraph`, `text-skin-base`, `r-4` | Resolve during the redesign (Phase 5/6); a Tailwind upgrade is decision 10. |
| Duplicate polling | `ServerStatusCard` and `ServerPingCard` each poll every 30 s; `/status` adds 3 more fetches every 30 s | Consolidate during the `/status` and Home redesign, without changing the visible behavior. |
| No `prefers-reduced-motion` handling | Motion fades, marquee, nav animations | Required by the new design system (Phase 5/6). |
| Single 1.1 MB JS bundle | `/memorycard` is split into its own chunk (D41), but Recharts still ships in the main bundle for `/stats` and `/status` | Route `lazy()` for those pages too (decision 10). |
| Touch devices get no chart tooltips | `MetricChart`/`SiteStats` set `pointerEvents: none` on coarse pointers (the scroll fix) | Keep the scroll fix. Consider tap-friendly alternatives during the redesign. |
| Limited frontend tests | Pure helpers are tested with Node's built-in runner (`npm test`, no dependencies). There are no component or browser tests. | Vitest or Testing Library only if approved (decision 10). The screenshot and smoke scripts cover integration. |
| Invisible Home nav still intercepts clicks | `Home.tsx`: the nav fades to opacity 0 but stays fixed at `z-50` | Fix in the shell redesign (Phase 6). |
| Mobile nav focuses the hamburger on every page load | `NavBar.tsx` lines 59–66 (the close-focus effect runs on mount) | Phase 6. |

## C. Later or opportunistic

| Issue | Notes |
| --- | --- |
| `Visit.ip` entity declares `inet`, but the column is `TEXT` | Harmless while `ddl-auto` is unset; would fail if validation were turned on. |
| Local Postgres published on `0.0.0.0:5432` | Bind to `127.0.0.1` locally. |
| API image: no `.dockerignore`, no Maven dependency cache layer, runs as root | Slow QEMU builds; harden later. |
| No Compose healthchecks | The API relies on `restart: unless-stopped` while Postgres starts. |
| Dead code and assets | `MovieRecCard`, `NameCard`, `ProgrammingLogos`, unused CSS (`.btn`, `.typing`), unused fonts and images in `src/assets`, `Projects` placeholder (decision 12). |
| Testcontainers version override | `services/api/pom.xml` pins `testcontainers.version` to 1.21.4, because the 1.21.3 managed by Spring Boot 3.5.6 cannot talk to Docker Engine 29+. | Remove the override when Spring Boot is upgraded to 3.5.9 or later, which manages 1.21.4 itself. Not a reason to upgrade on its own. |
| Pre-existing lint problems (12 errors, 2 warnings) | Listed in [`baseline.md`](baseline.md). Fix opportunistically when touching those files; don't add new ones. |
| `esbuild` postinstall not run by npm 11 (`allowScripts` warning) | Builds work. If it ever breaks, review it with `npm install-scripts ls`. |
| Production `client/dist` may still contain old `*:Zone.Identifier` files from earlier deploys | Check, and optionally remove by hand, during a deploy; the deploy script never deletes remote files. |
| Dev-only React warning from `NavSocials` | `NavSocials.tsx` passes a stray boolean `shadow-xl` attribute to two `motion.img` elements; React warns in `npm run dev` on every page (production builds don't log it). The Memorycard preview capture reports it separately instead of counting it. Fix by removing the attribute (or moving it into `className`) when the nav is next touched. |
| Memorycard preview fixtures are 1.7 MB | Development only (a lazy chunk the production build never contains, checked by `check-memorycard-build.mjs`), but they make diffs to `fixtures.json` large. If they grow, trim the per-player history requests or gzip them. |
| Memorycard preview has only six-guess Tradle puzzles | The synthetic league never varies Tradle's attempt limit, so "Guesses by player" and the distribution are only exercised with larger limits by unit tests (`guessMix`, and the backend's distribution test). Add an eight-guess puzzle to the fixture generator if the preview should show it (this changes the recorded fixtures). |
| Memorycard calendars mostly empty | The player calendars span 365 days, so a league younger than a year (like the preview's) fills only their right edge. Consider starting them at the player's first result once real data exists. |
| Hard-coded Raspberry Pi spec card | `/status` hard-codes the model and specs, and the image alt says "Raspberry Pi 4" while the card says Pi 5. |

## D. Resolved

| Date | Issue | Fix |
| --- | --- | --- |
| 2026-12-04 | npm audit: 22 client findings (1 critical, 14 high, 4 moderate, 3 low), including React Router 7.3.0 shipped to browsers | `npm audit fix` without `--force` in its own commit (D71): React Router 7.18.7 and Vite 6.4.6, no major upgrades; `npm audit` reports 0. Build, lint (14), tests, the build guard, smoke and screenshots rechecked. |
| 2026-12-04 | Memorycard: the catalog was loaded once, so a puzzle dated after today stayed out of the date stepper's reach until a reload | The catalog is refetched with the live views' cadence (D64). Checked in the production build: polling stops while hidden and after leaving; a newly dated puzzle enables ▶ without a reload. |
| 2026-12-04 | Memorycard: a 40-character public name widened the Overview past a phone's screen | Player names in tables wrap within a capped width (D64). Checked at 320, 390 and 1,440 px with long spaced and unbroken names. |
| 2026-12-04 | Memorycard: the preview banner's markup was bundled into production (unreachable) | Compiled out with `import.meta.env.DEV`; `check-memorycard-build.mjs` fails if its wording returns (D64). |
| 2026-12-03 | Backend tests needed the live dev database: `ApiApplicationTests.contextLoads` ran Flyway against pwDEV | Testcontainers PostgreSQL (decision 8). The full `./mvnw test` uses a disposable container, and `@ServiceConnection` overrides any `SPRING_DATASOURCE_*` setting. Controller tests stay database- and Docker-free. |
| 2026-12-02 | `/stats` "Visits per day" labeled each day as the previous date west of UTC. The blog post date had the same bug. | `formatCalendarDate` in `client/src/lib/dates.ts` formats calendar dates in UTC. Tests: `client/tests/dates.test.ts`. |
| 2026-12-02 | `/status` charts showed UTC times labeled as local time | `SystemMetricSample.timestamp` is now an `Instant` (serialized `...Z`, millisecond precision). The frontend `parseInstant` also treats legacy zone-less values as UTC, so either half of the fix works on its own. Tests: `SystemMetricsControllerTest` and the frontend date tests. |
| 2026-12-02 | `/stats/traffic-by-day` bucketed by the JVM/session timezone (UTC in the container, America/New_York in local `./mvnw test`) | Explicit `at time zone 'UTC'` in the SQL. Test: `StatsControllerTest`. |
| 2026-12-02 | `POST /api/track` returned 500 without a usable `path` | Now returns 400. Test: `TrackingControllerTest`; smoke check. |
| 2026-12-02 | `POST /api/track` returned 500 when `CF-IPCountry` was longer than 2 characters (`CHAR(2)` overflow) | Invalid codes are stored as unknown (`null`), and the visit is still recorded. Test: `TrackingControllerTest`; smoke `--track`. |
| 2026-12-02 | Unbounded `limit`/`days` on `/stats/*` (`limit=-1` → 500; nonsense values accepted) | `limit` must be 1–100 and `days` 1–365. Anything else gets a 400 via Spring's built-in method validation. The frontend only uses values inside these ranges. Test: `StatsControllerTest`; smoke checks. |
