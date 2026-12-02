# Phase 0 baseline (2026-12-02)

A verified record of the local development state before the Memorycard and redesign work. Branch `chore/phase-0-baseline` off `trunk` at `9b0f0b5`. Use it to tell new regressions from pre-existing problems.

## Environment

| Component | Version |
| --- | --- |
| Host | Windows desktop, WSL2 Ubuntu (timezone America/New_York), Docker Desktop |
| Node / npm | 24.22.1 / 11.19.1 |
| Java (host, for `./mvnw test`) | OpenJDK 21.0.13 |
| Docker / Compose | 29.9.2 / v5.6.1 |
| Images | `caddy:2-alpine`, `postgres:15-alpine` (PostgreSQL 15.20), `site_api` built locally (`eclipse-temurin:21`) |
| Backend | Spring Boot 3.5.6, Flyway 11.7.2, schema version 3 (V1–V3) |
| Frontend | React 19.0.0, Vite 6.2.1, TypeScript 5.7.3, Tailwind 4.0.12, motion 12.4.10, react-router-dom 7.3.0, Recharts 3.3.0, ESLint 9.22.0 |
| Screenshot browser | Chrome for Testing 156 headless shell (Playwright cache; nothing installed) |

## Changes made in Phase 0 that affect the baseline

- **Recharts moved into `client/`.** Previously Recharts 3.3.0 was the only dependency of a root `package.json` and was resolved through Node's parent-directory lookup. The root `node_modules` also held a second React (19.2.0), while the client uses 19.0.0.
  - `npm install recharts@3.3.0` in `client/` added 40 packages (Recharts and its transitive dependencies) and **changed no existing package version**. The lockfile diff was checked package by package.
  - Recharts' transitive dependencies were resolved fresh, so some are newer than the old root copies. For example, `@reduxjs/toolkit` went from 2.9.2 to 2.16.0, `react-redux` from 9.2.0 to 9.3.1, and `react-is` (a peer dependency) is 19.3.1.
  - The root `package.json`, `package-lock.json` and `node_modules` were removed.
  - Result: `npm ls react` shows one React, 19.0.0. The built bundle contains only the `19.0.0` version string.
- **`*:Zone.Identifier` sidecars removed:** 165 tracked and 156 untracked or build-output files. They contained only `[ZoneTransfer]` metadata (`ZoneId`, `HostUrl`, `ReferrerUrl`). Four sidecars had no primary file (`icons/link.svg`, `visits.svg`, `cup_color.svg`, `topPages.svg`), and nothing references those paths. Sidecars are now gitignored.

## Results

| Check | Command | Result |
| --- | --- | --- |
| Compose config | `docker compose config --quiet` | OK |
| Stack | `docker compose up -d --build` | OK. Health `{"status":"UP"}` about 12 s after the API was recreated |
| Clean install | `(cd client && npm ci)` | OK. npm 11 warns that the `esbuild` postinstall is not in `allowScripts`; the build works regardless |
| Build | `(cd client && npm run build)` | OK. One JS chunk of 1,122 kB (350 kB gzip) triggers Vite's >500 kB warning (pre-existing) |
| Lint | `(cd client && npm run lint)` | **14 pre-existing problems (12 errors, 2 warnings)**, listed below. Exit code 1 |
| Backend test | `./mvnw test` with the README's dev datasource | **1 test, 0 failures.** Flyway validated 3 migrations; no migration needed |
| API smoke | `bash scripts/smoke-local.sh` | All 17 checks passed: 13 API endpoints, including the no-IP assertion on `/api/stats/*`, plus 4 SPA routes |
| Smoke guards | Fake server returning `"ip"`; `--track` against a non-local URL | The IP check fails as intended, and `--track` refuses to run |
| Pages and analytics | `node scripts/capture-screenshots.mjs` | `/`, `/stats` and `/status` at 1440×900, 390×844 and 320×568: **0 console errors**. `/api/track` fired on every load and on client-side navigation from `/` to `/stats`. The new `page_views` rows were confirmed in the local database (path and count only; no IPs selected) |
| Charts | Screenshots (gitignored `.baseline/screenshots/`) | `/stats` area and bar charts and the `/status` line charts render with data |
| Script syntax | `bash -n scripts/*.sh`, `node --check scripts/capture-screenshots.mjs` | OK |
| Backend publish dry run | `bash scripts/deploy-backend.sh --dry-run` | OK. It warns about the uncommitted tree, prints the arm64 buildx command and builds nothing |
| Env example | Key names compared with the Compose files | Match. `IMAGE_TAG` and `TUNNEL_TOKEN` are production-only, as documented |
| Flyway rollback default | Inspected `FlywayModel` in `flyway-core-11.7.2.jar` | **Unverified.** The default `ignoreMigrationPatterns` is `*:future`, which suggests an older API image would still start after a newer additive migration. Nothing has been tested yet; it is a release prerequisite ([`tech-debt.md`](tech-debt.md) A) |

**Not run, by design:** `scripts/deploy-frontend.sh` in any mode (it SSHes to the Pi), `deploy-backend.sh --build`/`--publish`, and anything on the Pi or GHCR.

**Confirmed pre-existing bugs**, all fixed afterwards in the correctness pass below:
- `POST /api/track` without `path` returns 500.
- `GET /api/stats/top-pages?limit=-1` returns 500.
- The `/stats` "Visits per day" chart labels today's visits with the previous day.
- `/status` chart times show UTC labeled as local time.

## Baseline correctness pass (2026-12-02)

These are focused fixes on top of the Phase 0 commits, committed separately. Details are in [`tech-debt.md`](tech-debt.md) D, and the conventions they follow are in [`date-time-conventions.md`](date-time-conventions.md).

| Check | Result |
| --- | --- |
| Backend tests, `./mvnw test` with the dev datasource | **29 tests, 0 failures:** `StatsControllerTest` 20, `TrackingControllerTest` 5, `SystemMetricsControllerTest` 3, `ApiApplicationTests` 1. The three `*ControllerTest` classes are `@WebMvcTest` slices and need no database |
| Do the tests detect the bugs? | Yes, checked against the original `StatsController`: 10 of its 20 tests fail (8 failures, 2 errors) and pass with the fix. The original frontend logic, run with Node in America/New_York, reproduced "Dec 1", "19:21" and "9/30/2025"; the new helpers give "Dec 2", "14:21" and "10/1/2025" |
| Frontend tests, `(cd client && npm test)` | **11 tests, 0 failures** (Node's built-in runner, run in 6 timezones from UTC−11 to UTC+14) |
| Build and lint | Build OK. Lint shows the **same 14 pre-existing problems**, none in new files |
| Smoke, `bash scripts/smoke-local.sh --track` | **All 25 checks passed**: 6 new input-validation checks, the metrics-timestamp offset check, and the invalid-country tracking check. Against the old API, the new checks failed as expected (6 failures) |
| Rebuilt local API | `/api/system/history` timestamps look like `2026-12-02T19:39:26.086Z`. `traffic-by-day` still returns `2026-12-02`. The invalid `CF-IPCountry` visit was stored with `country = null` |
| Pages, `node scripts/capture-screenshots.mjs .baseline/screenshots-after-fixes` | 0 console errors at all sizes; AnalyticsPing OK. `/stats` labels today "Dec 2". `/status` axis times match local time (14:39–14:40 EST) |

API behavior changes (all invalid input that the frontend never sends):
- `limit` outside 1–100 and `days` outside 1–365 return 400 instead of a 500 or a silently accepted value.
- `POST /track` without a usable path returns 400.
- A malformed country header is stored as unknown.

## Lint baseline (pre-existing; don't add to it)

```
client/src/components/HomeSections/PostsSection.tsx   10:91  error   no-explicit-any
client/src/components/analytics/MetricChart.tsx       14:32  error   no-explicit-any
client/src/components/analytics/SiteStats.tsx        105:3   warning react-hooks/exhaustive-deps (pageLabels)
client/src/components/layout/MovieRecCard.tsx         44:19  error   no-explicit-any
                                                      75:13  error   unknown rule @next/next/no-img-element
                                                     134:12  error   unknown rule @next/next/no-img-element
                                                     150:12  error   unknown rule @next/next/no-img-element
client/src/components/layout/MusicRecCard.tsx         32:17  warning unused eslint-disable directive
                                                      48:25  error   no-explicit-any
                                                      73:25  error   unknown rule @next/next/no-img-element
client/src/components/layout/PostTemplate.tsx         53:33, 60:33, 67:33  error  no-explicit-any
client/src/components/layout/TextMarquee.tsx          40:24  error   no-explicit-any
```

## npm audit (client)

Identical before and after the Recharts move. The old root package had 0 findings.

- **Totals:** 22. 1 critical, 14 high, 4 moderate, 3 low.
- **`--omit=dev` view:** 9 findings. This includes build tooling, because `vite` and `@tailwindcss/vite` are listed under `dependencies`.
- **Packages that actually ship to browsers:** `react-router` / `react-router-dom` 7.3.0 and `turbo-stream` (high), and `mdast-util-to-hast` (moderate).
- **Critical:** `cross-spawn` 7.0.0–7.0.6 (dev tooling; a command injection that only affects Windows batch files).

Fixes are available for all of them. Triage and plan are in [`tech-debt.md`](tech-debt.md) section A.

## Local artifacts (gitignored, not committed)

`.baseline/` holds:
- the screenshots (`<page>-<w>x<h>.png` and `-full.png`);
- the raw audit JSON (`audit-*-before/after.json`);
- the lint output.

Regenerate them with the commands above. Running the capture script writes `/api/track` rows to the local development database only; it refuses non-localhost URLs.
