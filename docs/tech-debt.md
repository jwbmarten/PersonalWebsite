# Technical debt and known issues

Triaged in Phase 0 (2026-12-02). Fix items in focused, separately approved changes, not bundled into unrelated work. "Confirmed" means it was reproduced locally; other items come from reading the code.

## A. Needs attention before any production deploy

| Issue | Details | Suggested handling |
| --- | --- | --- |
| npm audit: 22 client findings (1 critical, 14 high, 4 moderate, 3 low) | Unchanged by the Recharts move (see [`baseline.md`](baseline.md)). **Shipped to browsers:** `react-router`/`react-router-dom` 7.3.0 (open-redirect XSS and DoS advisories; mostly framework/SSR modes, but upgrade anyway), `turbo-stream` (via react-router), `mdast-util-to-hast` (via `react-markdown`; posts are author-controlled). **Build/dev tooling only:** the critical `cross-spawn` (Windows batch-file injection), `vite` 6.2, `rollup`, `postcss`, `nanoid`, `source-map-js`, ESLint/Babel transitive packages. | One dedicated, tested upgrade change (react-router minor, vite 6.x patch, then `npm audit fix` without `--force`). Rebuild, lint, run the smoke script and screenshots. Do this in Phase 7 at the latest. |
| Deploy scripts never run against the Pi or GHCR | `deploy-frontend.sh` (any mode) and `deploy-backend.sh --build/--publish` are unexercised. | An optional rehearsal with a no-op release (decision 15), or careful first use in Phase 8. |
| Production database backup and restore untested | The README's `pg_dump` command is marked untested, and there is no restore procedure. | Write and test backup and restore (restore into a scratch local container) before the first Flyway migration reaches production. |

## B. Fix in, or just before, the phase that touches it

| Issue | Where | Notes |
| --- | --- | --- |
| **Analytics date labels off by one day** (confirmed in screenshots: today's visits are labeled the previous day) | `client/src/components/analytics/SiteStats.tsx` `formatDateLabel` (line 117): parses `YYYY-MM-DD` as UTC midnight, then formats with local-time `getDate()`/`toLocaleString`. `PostTemplate.tsx` line 30: `new Date('2025-10-01').toLocaleDateString()` has the same problem. | Small isolated fix: format with `timeZone: 'UTC'`. The server also buckets `/stats/traffic-by-day` by **UTC** day (the JVM runs in UTC), so a "day" is a UTC day. Decide whether that's acceptable when fixing. New date code (the games dashboard) must avoid this pattern. Timing: decision 16. |
| `POST /api/track` returns 500 without `path` (confirmed) | `TrackingController.java` lines 17–35 → `page_views.path NOT NULL`. Happens when `path` is missing and the referer is absent or from another host. | Return 400 (or ignore) instead of 500. Do this with backend work (Phase 4). |
| Unbounded stats parameters (confirmed: `limit=-1` → 500) | `StatsController` `limit`/`days` params | Clamp or validate. Phase 4 adds validation for the new endpoints; apply the same to these. |
| Caddy proxies every `/api/*` path | `caddy/Caddyfile` | Required before ingestion exists: block `/api/internal/*` (Phase 4). |
| Tailwind 4.0.12: some classes generate no CSS | `text-shadow-*` (Tailwind 4.1+), `prose`/`prose-invert` (no typography plugin), `text-md`, `shadow-inset-*`, `font-paragraph`, `text-skin-base`, `r-4` | Resolve during the redesign (Phase 5/6); a Tailwind upgrade is decision 10. |
| Duplicate polling | `ServerStatusCard` and `ServerPingCard` each poll every 30 s; `/status` adds 3 more fetches every 30 s | Consolidate during the `/status` and Home redesign, without changing the visible behavior. |
| No `prefers-reduced-motion` handling | Motion fades, marquee, nav animations | Required by the new design system (Phase 5/6). |
| Single 1.1 MB JS bundle | No route-level code splitting; Recharts ships on every page | Route `lazy()` for chart pages (Phase 5 prep, decision 10). |
| Touch devices get no chart tooltips | `MetricChart`/`SiteStats` set `pointerEvents: none` on coarse pointers (the scroll fix) | Keep the scroll fix. Consider tap-friendly alternatives during the redesign. |
| Backend tests need the live dev database | The only test is `ApiApplicationTests.contextLoads` against `pwDEV` | Testcontainers in Phase 4 (decision 8). |
| No frontend unit tests | n/a | Vitest for pure helpers if approved (decision 10). |
| Invisible Home nav still intercepts clicks | `Home.tsx`: the nav fades to opacity 0 but stays fixed at `z-50` | Fix in the shell redesign (Phase 6). |
| Mobile nav focuses the hamburger on every page load | `NavBar.tsx` lines 59–66 (the close-focus effect runs on mount) | Phase 6. |

## C. Later or opportunistic

| Issue | Notes |
| --- | --- |
| `Visit.ip` entity declares `inet`, but the column is `TEXT` | Harmless while `ddl-auto` is unset; would fail if validation were turned on. |
| Unpinned `cloudflare/cloudflared:latest` | Pin a version in a reviewed infrastructure change. |
| Local Postgres published on `0.0.0.0:5432` | Bind to `127.0.0.1` locally. |
| API image: no `.dockerignore`, no Maven dependency cache layer, runs as root | Slow QEMU builds; harden later. |
| No Compose healthchecks | The API relies on `restart: unless-stopped` while Postgres starts. |
| Cloudflare headers trusted as-is | Anyone reaching Caddy directly on the LAN can spoof `CF-Connecting-IP`/`CF-IPCountry`. |
| `SystemMetricSample.timestamp` is a `LocalDateTime` without an offset (confirmed) | The container runs in UTC, and the client parses the timestamp as local time. In the baseline screenshots, `/status` charts show 19:21 when the local time was 14:21 EST. Fix by sending an `Instant`, during the `/status` redesign or with backend work. |
| `/stats/recent` returns the full referrer URL | Not an IP, but it can contain query strings. Review in the Phase 7 privacy review. |
| Dead code and assets | `MovieRecCard`, `NameCard`, `ProgrammingLogos`, unused CSS (`.btn`, `.typing`), unused fonts and images in `src/assets`, `Projects` placeholder (decision 12). |
| Pre-existing lint problems (12 errors, 2 warnings) | Listed in [`baseline.md`](baseline.md). Fix opportunistically when touching those files; don't add new ones. |
| `esbuild` postinstall not run by npm 11 (`allowScripts` warning) | Builds work. If it ever breaks, review it with `npm install-scripts ls`. |
| Production `client/dist` may still contain old `*:Zone.Identifier` files from earlier deploys | Check, and optionally remove by hand, during a deploy; the deploy script never deletes remote files. |
| Hard-coded Raspberry Pi spec card | `/status` hard-codes the model and specs, and the image alt says "Raspberry Pi 4" while the card says Pi 5. |
