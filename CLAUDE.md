# Project instructions

- Read the root README.md before working. This is a personal portfolio site hosted on a Raspberry Pi; the local WSL stack is independent of production.
- Multi-phase work is in progress (Memorycard games dashboard + site redesign). Read `docs/integration-plan.md` (roadmap and current phase) and `docs/decisions.md` before starting; work only on the current phase and stop at its review checkpoint. Known issues are in `docs/tech-debt.md`; regression checks in `docs/regression-checklist.md`. These docs are public: never put Discord IDs, friends' names, real messages, or secrets in them.
- Inspect current source, Git status, and relevant configuration before changes. Do not assume earlier archive snapshots reflect the current commit. Preserve existing design and functionality unless requested otherwise.
- Frontend: `client/` (React 19, TypeScript, Vite, Tailwind CSS 4, React Router, Recharts); all frontend dependencies are in `client/package.json` (there is no root npm package). Backend: `services/api/` (Spring Boot 3.5.6, Java 21, Maven wrapper). Database: PostgreSQL 15, Flyway migrations under `services/api/src/main/resources/db/migration/`.
- Vite runs on 5173 and proxies `/api` through Caddy on 8088. Caddy strips `/api` before forwarding to the backend on 8080. Production Caddy serves `client/dist` and Cloudflare Tunnel exposes the website. Keep API routes compatible with both environments.
- Typical local checks: `(cd client && npm ci)` when dependencies change; `(cd client && npm run build)`; `(cd client && npm run lint)` where appropriate (14 pre-existing problems are recorded in `docs/baseline.md`; don't add new ones); `docker compose up -d --build site_api` for Java changes; `bash scripts/smoke-local.sh` for API/SPA regressions; `node scripts/capture-screenshots.mjs` for visual baselines and AnalyticsPing checks. Use actual endpoint tests for changes to controllers. Docker builds skip tests; don't claim tests passed merely because the build succeeds.
- Do not edit already-applied Flyway migrations; add new versioned migrations. Keep test data separate from production visitor analytics. CPU temperature is not necessarily available in WSL.
- Never expose `.env`, tokens, SSH private keys, database dumps, or visitor IPs. Use `.env.example` for local setup only. Do not read secret values unnecessarily. Do not commit generated dist, node_modules, or local credentials.
- Do not run SSH, rsync apply, registry pushes, production commands, or deploy scripts in apply/publish mode without explicit user approval. Never overwrite production `.env`, remove production volumes, or run `docker compose down -v` on production. Production uses both `docker-compose.yml` and `docker-compose.prod.yml` explicitly. Raspberry Pi images require ARM64.
- Prefer focused changes; do not bundle refactors, dependency upgrades, or cleanup into unrelated work. Review npm audit results separately. `*:Zone.Identifier` sidecars are gitignored; delete any that appear rather than committing them.
- Before finishing, summarize changes, checks actually performed, known limitations, and any deployment implications. Do not commit or push unless requested.

## Frontend conventions (`client/src/`)

- Run npm commands from `client/` (there is no frontend at the root). npm is the package manager; keep `package-lock.json` files authoritative. Don't change dependency versions or build tooling (`vite`, `typescript`, plugins, ESLint config) without asking.
- Tailwind 4 is wired through `@tailwindcss/vite` and `@import "tailwindcss"` in `index.css`; there is no `tailwind.config.*`. Keep the plugin order in `vite.config.ts` (`tailwindcss()`, then `react()`).
- `main.tsx` mounts `BrowserRouter`; routes are in `App.tsx` (`/`, `/stats`, `/projects`, `/status`). Add a page under `components/pages/` and register a `<Route>`. `AnalyticsPing` is mounted once in `App` and POSTs `/api/track` on every route change.
- Components: `components/HomeSections/` (home page sections, `motion/react` scroll animations), `components/layout/` (shared UI such as `ProjectCard`, `NameCard`, `NavBar`, `NavSocials`, recommendation cards), `components/analytics/` (stats/status widgets, Recharts charts). New home sections follow the `SectionWithProgress` pattern in `components/pages/Home.tsx`; nav links use the `NavText`/`NavLink` helper in `NavBar.tsx`.
- Content data: projects in `data/projects.ts`, posts in `data/posts.ts`.
- Fonts are declared with `@font-face` in `index.css` and used via the `.font-arvo` / `.font-spartan` classes; don't rename or move font files under `src/assets/` without updating those declarations.
- Images bundled with components are imported from `src/assets/` so Vite fingerprints them. Files in `client/public/` are served at fixed URLs. `music_art/` and `movie_art/` paths are stored in the database by Flyway seed data, so renaming them needs a new migration.
- API calls use relative `fetch("/api/...")` URLs (some helpers are in `lib/api.ts`); never hard-code hosts or ports.

## Backend and infrastructure notes

- Spring controllers map routes without the `/api` prefix (`/ping`, `/uptime`, `/track`, `/randomSong`, `/randomMovie`, `/stats/*`, `/system/*`). Actuator exposes only `/actuator/health` (via Caddy: `/api/actuator/health`), which is the readiness check.
- `application.properties` contains only the app name; all datasource settings come from Compose environment variables. There are no profile-specific properties files, so `SPRING_PROFILES_ACTIVE` currently changes nothing.
- `/track` stores path, `CF-IPCountry`, `CF-Connecting-IP`, referrer, user agent and Cloudflare ray in `page_views`; locally those headers are absent. Stats endpoints must never return IPs.
- System metrics are sampled every 30 s into an in-memory buffer (120 samples) from `/sys/class/thermal` and `/proc/meminfo`; history resets on restart.
- `./mvnw test` runs a single `@SpringBootTest` that needs `SPRING_DATASOURCE_URL/USERNAME/PASSWORD` pointed at the local dev DB (`localhost:5432/pwDEV`); Flyway runs against that DB. Never point it at production.
- Merged production Compose gives `site_api` both `image:` (GHCR, `IMAGE_TAG`) and the base `build:`; always use `--no-build` there. Production JDBC URL/user are hard-coded (`pwPROD`/`produser`); local JDBC DB `pwDEV` is hard-coded in both local Compose files.
- Plain `docker compose config` prints `.env` values: use `--quiet` or `--images`, and never run it on the Pi with output shared.
- Deployment scripts: `scripts/deploy-backend.sh` `--dry-run` and `--build` are local only (no push); `--publish` pushes to GHCR and needs approval. `scripts/deploy-frontend.sh --dry-run` still SSHes to the Pi (read-only), so ask before running it too; `--apply` needs approval.
