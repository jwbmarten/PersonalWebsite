# PersonalWebsite

Personal portfolio and recommendation/analytics site, hosted on a Raspberry Pi via Caddy and Cloudflare Tunnel. React 19 + TypeScript + Vite + Tailwind CSS 4 frontend; Spring Boot 3.5.6 / Java 21 API; PostgreSQL 15 with Flyway migrations.

## Layout

| Path | Purpose |
| --- | --- |
| `client/` | React/Vite frontend. `npm run build` writes `client/dist`, which Caddy serves. Routes: `/`, `/stats`, `/status`, `/projects`, and the lazy-loaded Memorycard dashboard `/memorycard/*` (`components/pages/Memorycard.tsx`, `components/memorycard/`, `lib/memorycard/`). |
| `services/api/` | Spring Boot API (Maven wrapper, `Dockerfile`). Flyway migrations in `src/main/resources/db/migration/`. V4 adds the Memorycard games schema; its JDBC persistence layer is in `model.games` and `repo.games`. The token-protected internal Memorycard API is in `memorycard` (`/internal/memorycard/**`, never served through Caddy; disabled unless `MEMORYCARD_INGEST_TOKEN` is set). The public, read-only games API (`/games/**`, public players only) is in `gamestats`. |
| `caddy/Caddyfile` | Serves `/srv` (= `client/dist`) as a SPA; `handle_path /api/*` strips `/api` and proxies to `site_api:8080`. |
| `docker-compose.yml` | Base services: `caddy`, `site_api`, `postgres`. |
| `docker-compose.override.yml` | Local development only (loaded automatically by plain `docker compose`). Publishes Postgres on 5432. |
| `docker-compose.prod.yml` | Production only: GHCR API image, `cloudflared`, `pgdata_prod` volume. |
| `scripts/` | Manual deployment helpers and local checks (see below). |
| `docs/` | Project roadmap, decisions, baseline record, regression checklist and technical debt (see [Project docs](#project-docs)). |

All frontend dependencies, including Recharts, live in `client/package.json`. There is no root npm package.

## Local development (WSL)

Prerequisites: Git, Node.js/npm (Node 24 worked in the desktop migration), Docker Desktop running with Ubuntu WSL integration, Docker Compose, VS Code WSL extension. Java 21 is needed to run backend tests outside Docker; the Maven wrapper downloads Maven itself. Keep repositories in the Linux filesystem (`~/dev`), not under `/mnt/c`. Files copied in from Windows can carry `*:Zone.Identifier` metadata sidecars; they are gitignored and should be deleted, never committed.

```bash
mkdir -p ~/dev
cd ~/dev
git clone git@github.com:jwbmarten/PersonalWebsite.git
cd PersonalWebsite
# Only create .env when it does not already exist.
if [ ! -e .env ]; then cp .env.example .env; chmod 600 .env; fi
(cd client && npm ci && npm run build)
docker compose config --quiet
docker compose up -d --build
curl -i http://localhost:8088/api/ping
```

`.env` is required locally: `CADDY_PORT` and `SERVER_PORT` have no defaults in `docker-compose.yml`. If an old checkout still has a root `node_modules/` from when Recharts lived in a root package, delete it: Node would otherwise resolve stale packages from the parent directory. Flyway creates and seeds the local database when the API starts: the site schema, the music/movie recommendations, and (V4) the empty games tables plus a three-game catalog. Starting a new API image applies any pending migration to pwDEV, so take a verified backup first (below). Never copy production secrets or data into local development. Use the default development credentials in `.env.example`. The JDBC database name `pwDEV` is hard-coded in both local Compose files, so keep `POSTGRES_DB=pwDEV`. Local PostgreSQL is published on host port 5432 on all interfaces, so check for conflicts with other projects. Avoid pasting plain `docker compose config` output: it prints `.env` values. Use `--quiet` or `--images`.

Everyday workflow (from repository root):

```bash
docker compose up -d
code .
```

In a second terminal: `cd ~/dev/PersonalWebsite/client && npm run dev`. Open http://localhost:5173 for Vite hot reload, or http://localhost:8088 for the built site via Caddy. Vite proxies `/api` to Caddy, which strips the prefix before routing to Spring Boot, so Spring controllers map `/ping`, not `/api/ping`. After changing Java, use `docker compose up -d --build site_api` from the repository root. Rebuild `client/dist` using `(cd client && npm run build)` to refresh the Caddy-served frontend. Stop Vite with Ctrl+C and containers with `docker compose stop`. This preserves the local database volume.

**Memorycard dashboard preview.** pwDEV holds no game results, so http://localhost:5173/memorycard shows its empty states. To review it populated, open http://localhost:5173/memorycard?preview=1 under `npm run dev`: a synthetic league (invented players, recorded from the real API by `MemorycardPreviewFixturesTest`) shown without a banner, as production would look. `?preview=empty|error|slow|partial` forces each state (under a "Preview · Synthetic data" banner) and `?preview=0` exits. The preview exists only in the dev server; production builds ignore `?preview` and contain no fixtures. After changing the public games API, regenerate the fixtures with `(cd services/api && ./mvnw test -Dtest=MemorycardPreviewFixturesTest -Dmemorycard.preview.write=true)`; without the flag the test fails if they drift.

Checks:

```bash
(cd client && npm run build)        # tsc -b + vite build
(cd client && npm run lint)         # may report existing issues
curl -i http://localhost:8088/api/ping
curl -s http://localhost:8088/api/actuator/health   # {"status":"UP"} once Spring and the DB are ready
(cd client && npm test)             # date/time and Memorycard helper tests; Node's built-in runner (Node 22.18+ runs TypeScript directly)
bash scripts/smoke-local.sh         # public API endpoints (including /api/games), input validation (no 500s), SPA routes;
                                    # asserts stats never return IPs and games responses never contain Discord IDs
node scripts/check-memorycard-build.mjs  # after npm run build: fails if client/dist contains Memorycard preview data
bash scripts/smoke-local.sh --track # also POSTs one /api/track row (refuses non-localhost URLs)

# Screenshots (viewport + full page at 1440/390/320 px) into the gitignored .baseline/screenshots,
# plus console-error and AnalyticsPing checks. Uses a local headless Chrome: set CHROME_PATH,
# or it finds a Playwright headless shell under ~/.cache/ms-playwright. Writes local /api/track rows.
node scripts/capture-screenshots.mjs
# The Memorycard synthetic preview (Vite dev server only), both themes, four widths; ONLY=<regex> limits a run:
BASE_URL=http://localhost:5173 MEMORYCARD_PREVIEW=1 node scripts/capture-screenshots.mjs .baseline/screenshots/memorycard

# Web-layer controller tests (@WebMvcTest) need no database and no Docker:
(cd services/api && ./mvnw test -Dtest='*ControllerTest')

# The full suite needs Docker. Database tests (including the @SpringBootTest context-load test) run
# Flyway against a disposable PostgreSQL 15 container started by Testcontainers. They never use the
# dev or production database, and SPRING_DATASOURCE_* variables are ignored.
(cd services/api && ./mvnw test)
```

Local database backup and restore drill (verified 2026-12-03, Phase 4a.1). Dumps contain visitor analytics, so keep them outside every Git repository with private permissions, and never upload or commit them. The same drill is scripted (2026-12-04): `bash scripts/backup-prod-db.sh --local --dir "$HOME/website-backups-dev" --keep-days 0 --verify` dumps, checksums, restores into an isolated container and compares fingerprints (`scripts/db-fingerprints.sql`). By hand:

```bash
B="$HOME/backups/personalwebsite/$(date -u +%Y%m%dT%H%M%SZ)"
(umask 077; mkdir -p "$B")   # outside every Git repository; mode 700
docker compose exec -T postgres sh -c 'exec pg_dump -U "$POSTGRES_USER" -d pwDEV -Fc' > "$B/pwDEV.dump.partial" \
  && mv "$B/pwDEV.dump.partial" "$B/pwDEV.dump" && (cd "$B" && sha256sum pwDEV.dump > pwDEV.dump.sha256)
# Restore drill: a disposable container with no network, no ports, data in memory only, and its own user and database.
docker run -d --name pw-restorecheck --network none --tmpfs /var/lib/postgresql/data \
  -e POSTGRES_USER=restorecheck -e POSTGRES_DB=restorecheck -e POSTGRES_PASSWORD="$(openssl rand -hex 16)" postgres:15-alpine
# Once `docker logs pw-restorecheck` shows "PostgreSQL init process complete":
docker exec -i pw-restorecheck pg_restore -U restorecheck -d restorecheck --no-owner --no-acl --exit-on-error --single-transaction < "$B/pwDEV.dump"
# Compare aggregate fingerprints (docs/regression-checklist.md, Database), then: docker rm -f pw-restorecheck
```

Docker builds skip tests (`-DskipTests`), so a successful image build does not mean tests passed. `./mvnw test` runs in the WSL host's timezone, while the API container runs in UTC. See `docs/regression-checklist.md` for the manual checks that go with UI or API changes. CPU temperature is unavailable under WSL/Docker Desktop (`/sys/class/thermal/thermal_zone0/temp` does not exist); the API logs this and continues.

## Production deployment (manual and explicit)

The Pi hosts the production application at `/home/jwb/app` with Compose project `app` (the directory name). That directory is a Git checkout. It supplies the Compose files and `Caddyfile` that production uses, plus the `client/dist` that Caddy bind-mounts. The API runs from a prebuilt GHCR image selected by `IMAGE_TAG` in the Pi's `.env`.

Desktop prerequisites:

- A local SSH alias `mypi` with the appropriate Pi key. The frontend script uses `StrictHostKeyChecking=yes`, so connect once manually first and verify the host key fingerprint. If the key has a passphrase, load it into `ssh-agent`, because the script opens several SSH connections.
- GHCR publishing: a classic PAT with `write:packages` (and `read:packages`). Run `docker login ghcr.io -u jwbmarten` and paste the PAT at the password prompt. Do not put the token in a command or project file. If the GHCR package is private, the Pi also needs its own read-only GHCR login to pull.
- Keep the private key, passphrase, PAT, production `.env` and visitor data outside Git. The public Git repository can be fetched on the Pi over HTTPS.

Production `.env` on the Pi (names only; never copy `.env.example` there): `CADDY_PORT`, `SERVER_PORT`, `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`, `TUNNEL_TOKEN`, `IMAGE_TAG`; from the Memorycard release, `MEMORYCARD_INGEST_TOKEN` (set only with `scripts/env-set-secret.sh`; see the runbook). `CADDY_PORT` must be set: `127.0.0.1:<port>` publishes on loopback only (D67); unset, the merged files publish two ports. Optional: `GAMES_LEADERBOARD_MIN_PERCENT` (leaderboard eligibility; blank means 35% of the available puzzles; see `.env.example` and `docs/decisions.md` D84). `GAMES_LEADERBOARD_MIN_PLAYED` was removed: if it is set, the API refuses to start. `docker-compose.prod.yml` hard-codes the API's JDBC URL to database `pwPROD` and user `produser`, so `POSTGRES_DB`/`POSTGRES_USER` must match those. `SERVER_PORT` falls back to a blank value if unset. `docker-compose.yml` publishes `${CADDY_PORT}`, so local checks on the Pi use that port. The commands below assume 8088; confirm with `grep '^CADDY_PORT=' .env`.

All releases should start from reviewed, tested, committed source. Push the source to GitHub independently; pushing Git does not deploy the site. Both scripts refuse `--apply`/`--publish` unless the working tree is clean and `HEAD` is on a remote-tracking branch. When a release changes both API and frontend, deploy the backend first, provided the API change is backward compatible with the live frontend. The scripts have not yet been executed against the real Pi or registry. Review dry runs first.

### The Memorycard release (Milestones 4–5)

The first release of the Memorycard work (migrations V4–V6, the internal API, the dashboard and the bot) follows [`docs/release-runbook.md`](docs/release-runbook.md): the publishing and merging order, verified backups (`scripts/backup-prod-db.sh`), the Caddy recreate and live internal-block checks (`scripts/check-internal-block-live.sh`), credentials (`scripts/env-set-secret.sh`), consent, erasure and rollback. The website release and the Memorycard launch are separate approvals.

The Caddyfile is a single-file bind mount: after `git pull` changes it, the running Caddy still serves the old file until the container is recreated (`$C up -d --no-deps --no-build caddy`); `caddy reload` is not enough.

### Frontend-only changes

From desktop repository root:

```bash
bash scripts/deploy-frontend.sh --dry-run
```

The dry run builds `client/dist` locally, then SSHes to the Pi (read-only) to check the destination and run `rsync -n`. If the result is correct, optionally back up the live frontend on the Pi before applying:

```bash
# On Pi only
cd /home/jwb/app
mkdir -p "$HOME/website-backups"
chmod 700 "$HOME/website-backups"
cp -a client/dist "$HOME/website-backups/dist-$(date +%Y%m%d-%H%M%S)"
```

Then from desktop:

```bash
bash scripts/deploy-frontend.sh --apply
```

The script builds the client, copies assets first and `index.html` last, and, as a safeguard, skips any stray `*:Zone.Identifier` files (Vite would copy them from `client/public`). It does not delete old assets or touch `.env`, Compose, containers, or the database. Caddy needs no restart, because it serves the bind-mounted directory directly. Each file is replaced atomically, but the release as a whole is not. It does not run `npm ci`; it warns if `client/package-lock.json` is newer than the installed `client/node_modules`. Verify the public website and API after transfer.

Frontend rollback, on the Pi after inspecting the backup (assets first, index last; nothing is deleted):

```bash
cd /home/jwb/app
B="$HOME/website-backups/dist-YYYYmmdd-HHMMSS"
rsync -a --exclude=/index.html "$B/" client/dist/
rsync -a "$B/index.html" client/dist/index.html
```

Do not delete and recreate `client/dist` itself while Caddy is running: the bind mount would keep pointing at the old, removed directory until Caddy is recreated.

### Backend changes

From desktop repository root:

```bash
bash scripts/deploy-backend.sh --dry-run   # local checks only; prints the publish command
bash scripts/deploy-backend.sh --build     # optional: full linux/arm64 build, kept local, not pushed
bash scripts/deploy-backend.sh --publish   # build and push a new unique tag to GHCR
```

The image is built from `git archive HEAD:services/api`, so it contains exactly the committed source. `--publish` pushes `ghcr.io/jwbmarten/site-api:sha-<commit>-<UTC time>`, with the commit in the `org.opencontainers.image.revision` label. It does not deploy the image or change the Pi. Record the printed `IMAGE_TAG`. The ARM64 build has been verified locally (QEMU emulation through the `default` buildx builder). Pushing to GHCR has not been exercised from this desktop yet.

On the Pi, separately and only when ready to deploy:

```bash
cd /home/jwb/app
C="docker compose -p app -f docker-compose.yml -f docker-compose.prod.yml"
NEW_TAG=sha-...          # the IMAGE_TAG printed by --publish
# 1. Verify current production services and record the existing tag (non-secret).
$C ps
grep '^IMAGE_TAG=' .env
# 2. Pull the exact image first. A plain `docker pull` fails loudly; `compose pull site_api`
#    may only warn, because the merged site_api service also has a build section.
docker pull "ghcr.io/jwbmarten/site-api:$NEW_TAG"
# 3. Securely back up the environment; do not copy it into Git or display it.
mkdir -p "$HOME/website-backups"
chmod 700 "$HOME/website-backups"
install -m 600 .env "$HOME/website-backups/env-$(date +%Y%m%d-%H%M%S)"
# 4. Edit IMAGE_TAG only, leaving all other production variables intact.
nano .env
# 5. Confirm the resolved image. Never run plain `config` here: it prints secrets.
$C config --images | grep site-api
# 6. Replace only the API container. --no-build stops Compose from building on the Pi.
$C up -d --no-deps --no-build site_api
curl -s http://localhost:8088/api/actuator/health
curl -i http://localhost:8088/api/ping
```

Spring Boot takes a while to start on the Pi; repeat the health check until it reports `UP` before judging the release. Inspect `$C logs --tail=80 site_api` if needed; redact secrets before sharing. Verify relevant public pages. For API rollback, set `IMAGE_TAG` back to the prior known-good tag and repeat steps 5–6. The old image is still on the Pi unless it was pruned, so no pull is normally needed.

Flyway runs automatically when the API starts. A release that contains a new migration therefore changes the production schema the moment step 6 runs. That can make image-only rollback unsafe, so back up the database first and plan recovery before any schema change. One way to take that backup on the Pi, untested; keep the file private and outside Git:

```bash
( umask 077; $C exec -T postgres pg_dump -U produser -d pwPROD -Fc \
    > "$HOME/website-backups/db-$(date +%Y%m%d-%H%M%S).dump" )
```

For compatible source updates on the Pi (Compose, Caddyfile, docs), use `git fetch` and `git pull --ff-only` only with a clean working tree, and review changes to production config before pulling. Git pulls alone do not replace the built frontend or API image. Config changes take effect only when the affected containers are recreated, which needs its own reviewed plan.

### Production safeguards

- Always use **both** explicit Compose files shown above on the Pi; never implicitly include the development override.
- Use `--no-build` and `--no-deps` for an API-only replacement. Do not run an unscoped `pull` or `up`. That would also update `caddy`, `postgres` and the unpinned `cloudflared:latest`. Never run `docker compose down -v`, remove production volumes, or overwrite production `.env`.
- Production PostgreSQL uses `pgdata_prod` (Docker volume `app_pgdata_prod`) and contains visitor analytics, including Cloudflare-provided visitor IPs in `page_views`. Back up the database securely before migrations; never commit dumps or expose visitor data. Production `.env` has credentials and the tunnel token.
- Changes to Caddy, Compose, Cloudflare, or database infrastructure require a separate reviewed deployment plan. Do not deploy just because a build succeeded.

## Follow-up maintenance

Known issues are triaged in [`docs/tech-debt.md`](docs/tech-debt.md). The client's npm audit findings were resolved on 2026-12-04 without major upgrades (D71); keep dependency upgrades in separate tested changes and never run `npm audit fix --force` blindly. The Java dependency advisories reviewed on 2026-12-04 await the owner's decision (tech-debt, section A).

## Project docs

| File | Purpose |
| --- | --- |
| [`docs/integration-plan.md`](docs/integration-plan.md) | Agreed roadmap for Memorycard and the `/memorycard` dashboard (the site redesign is deferred), with phase status. Start here in a new session. |
| [`docs/decisions.md`](docs/decisions.md) | Decision log: what was agreed, and what is still open and when it is due. |
| [`docs/baseline.md`](docs/baseline.md) | Verified local baseline (versions, commands, results) recorded in Phase 0. |
| [`docs/regression-checklist.md`](docs/regression-checklist.md) | Manual and scripted regression checks for features the upcoming work touches. |
| [`docs/tech-debt.md`](docs/tech-debt.md) | Known issues triaged by urgency, including the prerequisites for the next production release. |
| [`docs/date-time-conventions.md`](docs/date-time-conventions.md) | How instants, calendar dates, and timezones are stored, sent, and displayed (this site and Memorycard). |
| [`docs/release-runbook.md`](docs/release-runbook.md) | Production release procedure for the Memorycard work: order, backups, Caddy, credentials, consent, erasure, rollback, retention. |
| [`docs/memorycard-design.md`](docs/memorycard-design.md) | Approved Phase 1 design for Memorycard and the `/memorycard` dashboard: games, parsing, schema, reconciliation, API, Discord, recaps, privacy, statistics. |

### Verification status of this README

Verified locally on 2026-12-02 (Phase 0): the local setup and everyday commands, `docker compose config --quiet`, `docker compose up -d --build`, the health and ping checks, client `npm ci`/build/lint, backend `./mvnw test`, `bash -n` on all scripts, and `scripts/deploy-backend.sh --dry-run`. Verified locally on 2026-12-03 (Phase 4a.1): the Testcontainers backend suite, the database backup and restore drill above, and applying V4 to pwDEV through normal API startup; on the same day (Milestone 2), the same backup, rehearsal and previous-image check for V5, then V5 applied to pwDEV. Verified locally on 2026-12-04 (Milestone 4, Checkpoint A): `deploy-backend.sh --build` (ARM64, nothing pushed), `backup-prod-db.sh --local --verify` (including pruning and the lock), `env-set-secret.sh` on scratch files, `check-internal-block-live.sh` against the local Caddy (and failing against a Caddy without the block), the merged production Compose files with a dummy env in a scratch directory, and V6 applied to pwDEV after a verified backup and an isolated rehearsal. Not yet verified: everything that touches the Pi or GHCR (`deploy-frontend.sh` in any mode, `deploy-backend.sh --publish`, the Pi-side commands, production backups, and rollbacks).
