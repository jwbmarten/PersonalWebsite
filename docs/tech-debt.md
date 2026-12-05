# Technical debt and known issues

Triaged in Phase 0 (2026-12-02) and updated after the baseline correctness pass the same day. Fix items in focused, separately approved changes, not bundled into unrelated work. "Confirmed" means it was reproduced locally; other items come from reading the code.

## A. Prerequisites for a future production release

None of these block local development. **All of them must be done, or explicitly waived by the owner, before the next production release** (Phases 7–8 in [`integration-plan.md`](integration-plan.md)).

### Security

| Issue | Details | Handling |
| --- | --- | --- |
| npm audit: 22 client findings (1 critical, 14 high, 4 moderate, 3 low) | Unchanged by the Recharts move (see [`baseline.md`](baseline.md)). **Shipped to browsers:** `react-router`/`react-router-dom` 7.3.0 (open-redirect XSS and DoS advisories, mostly in framework/SSR modes, but upgrade anyway), `turbo-stream` (via react-router), and `mdast-util-to-hast` (via `react-markdown`; posts are author-controlled). **Build and dev tooling only:** the critical `cross-spawn` (Windows batch-file injection), `vite` 6.2, `rollup`, `postcss`, `nanoid`, `source-map-js`, and transitive ESLint/Babel packages. | One dedicated, tested upgrade change: react-router minor, vite 6.x patch, then `npm audit fix` without `--force`. Afterwards rebuild, lint, test, and run the smoke and screenshot scripts. |
| Caddy proxies every `/api/*` path publicly | `caddy/Caddyfile` | **Fixed in the repository (Milestone 1, 2026-12-03; not deployed):** `handle /api/internal*` answers 404 before `/api/*` is proxied. `scripts/check-caddy-internal-block.sh` checks 13 path variants against a throwaway Caddy, and the API also refuses any internal request carrying proxy headers (404). **Remaining:** deploy this Caddyfile with, or before, the first image that contains the internal endpoints, and repeat the check through the production Caddy. |
| Ingestion token handling | Not yet created (`MEMORYCARD_INGEST_TOKEN`). Compose passes it to `site_api`; empty or shorter than 32 characters disables the internal API (404). | Generate a strong random token (`openssl rand -hex 32`). Store it only in the Pi's production `.env` (append, never overwrite) and in Memorycard's own `.env`. Never commit it, log it, or show it. |
| Discord bot tokens | Not yet created. Development and production applications are separate (decision D16). | Each token lives only in the matching Memorycard `.env`. Never commit, log, or show it. Reset it in the Discord developer portal if it is exposed. |
| Discord channel permissions | Not yet configured. The bot inherits @everyone's access. | Before release, review the bot role's overwrites. It needs the scores channel only (View, Read History, Add Reactions, Send Messages; Send Messages only once recaps are enabled). Legacy-channel access is granted only for an authorized scan or import and revoked afterwards (it was revoked after the Phase 3b dry run). Every other channel visible to @everyone has an explicit deny. Confirm with Memorycard's `check-access`. |
| Player consent records | Not yet collected (open decision 13) | Every player who appears publicly has an approved public name and visibility record before `/memorycard` is published. Hidden is the default. |
| Privacy review | `/stats/recent` returns full referrer URLs, which can contain query strings. Games data adds player identities. | Phase 7 privacy review. Verify that public `/api/games/**` responses contain no Discord IDs or source metadata and exclude hidden players from every aggregate ([`memorycard-design.md`](memorycard-design.md) §12). **Automated since Milestone 2 (2026-12-03):** Testcontainers tests check hidden-player isolation in every endpoint's aggregates, consent withdrawal, the identical 404 for hidden and unknown slugs, `no-store`, and scan every public response for ID-like keys and 17+-digit numbers. The Phase 7 review repeats this through the production Caddy. |
| Cloudflare headers trusted as-is | Anyone who reaches Caddy directly on the LAN can spoof `CF-Connecting-IP`/`CF-IPCountry`. | Assess, and accept or mitigate, in the Phase 7 security review. |
| Unpinned `cloudflare/cloudflared:latest` | An unscoped pull could silently change the tunnel binary. | Pin a version in a reviewed infrastructure change. |

### Deployment

| Issue | Details | Handling |
| --- | --- | --- |
| Deploy scripts never run against the Pi or GHCR | `deploy-frontend.sh` (any mode) and `deploy-backend.sh --build`/`--publish` have never been exercised. GHCR push and Pi pull authentication are unverified. | Optionally rehearse with a no-op release (decision 15). Otherwise first use comes in Phase 8, with a dry run reviewed first. |
| Release ordering and compatibility | Backend and frontend deploy separately. | Each release states which half goes first. The 2026-12 date fixes work with either order. **Milestone 3:** the backend goes first. The dashboard needs the Milestone 2 statistics API and the Milestone 3 read-only additions (`/games/players`, `/games/{game}/records`, `?player=` on `/rounds`, per-player MapTap and GeoHistory rounds); an older API would leave its panels in their error state. Neither needs a migration beyond V5. |
| Memorycard delivery to the Pi | Not yet designed | Decision 14 (`docker save \| ssh` vs private GHCR). Requires an ARM64 image and a Compose external-network setup on the Pi (`app_default`; Memorycard's `compose.yaml` takes it as `WEBSITE_NETWORK`). The release order is in [`integration-plan.md`](integration-plan.md) Phase 8: import, then freeze, then revoke, then live features. |

### Database

| Issue | Details | Handling |
| --- | --- | --- |
| Production backup and restore untested | **Locally verified 2026-12-03** (Phase 4a.1): a `pg_dump -Fc` of pwDEV through `docker compose exec`, checksummed, then restored into an isolated disposable container with matching fingerprints (README). The production command on the Pi and any restore there are still untested. | Before the first new Flyway migration reaches production, run the same backup and restore drill against a production backup, restoring into a scratch container that cannot reach the live database. |
| V5 (`game_recaps`) not yet applied to production | **Applied to pwDEV on 2026-12-03** after a verified backup and a rehearsal on a restored copy (integration plan, Milestone 2 completion). Production still runs without it; starting a Milestone 2 image there applies it. | For production: the same backup, rehearsal and previous-image start as below. |
| **Flyway rollback behavior unverified in production** | **Verified locally for V4 and V5 on 2026-12-03:** on a disposable copy of pwDEV, the previous API image started and served reads against the V4 schema. Flyway 11.7.2 warned that the schema is newer than its latest migration and skipped migrating, which is the default `*:future` handling. Rolling forward again was a no-op. Not verified: the ARM64 production image, production data, and future migrations (a non-additive one could break an older image). A deliberately failing migration has not been rehearsed. | Before each production release with a migration: back up, and rehearse the migration plus a start of the previous image on a restored copy. Rehearse a failing migration in Phase 7. |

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
