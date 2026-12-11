# Release runbook: Memorycard and the website (Milestones 4–5)

The procedure for the first production release of the Memorycard work and for later releases like it. It is public: it contains no hostnames beyond the site's own, no Discord IDs, no player names and no secrets. Memorycard's private repository holds the bot's own production runbook (`docs/discord-operations.md` §9) and the owner keeps the consent register outside both repositories.

Status (2026-12-06): Checkpoints A (local release candidate), B (real-data dress rehearsal, D97), C (production-host rehearsal on the Pi, D99) D (the website and API release, D101) and E (the Memorycard launch and frontend release, D102) are complete. Memorycard is live: the bot runs on the Pi, `/memorycard` is public, reactions apply to new posts and the silent daily recap is scheduled for 08:00 New York. The Memorycard visual refinement (D109–D119) was released on 2026-12-08 as a frontend-only release (below) at `f742f7d`: verified `dist` backup, `--apply`, production smoke test, and every built asset compared byte for byte through Cloudflare; no container restarted. The Medal Chest and server-computed medals (D121–D124) were released on 2026-12-08: the API, then Memorycard's bot, then the frontend (section 13). Every production step needs the owner's explicit approval at the time.

Conventions used below, on the Pi in the website checkout (`/home/<user>/app`, Compose project `app`):

```bash
C='docker compose -f docker-compose.yml -f docker-compose.prod.yml'   # always both files
```

Never run plain `$C config` (it prints `.env` values): use `$C config --quiet` or `$C config --images`.

## 1. Principles

- **Website first, Memorycard later.** The website release (Checkpoint D) and the Memorycard launch (Checkpoint E) are separate approvals, possibly days apart. Production can stay indefinitely at the end of D: the only public change is empty `/api/games` endpoints.
- **The API before the bot, always.** The bot sends each scores-channel author's Discord name (`authorName`, D83), and the internal API reads requests strictly (design §8.1: unknown properties are a 400), so an API older than D83 refuses every such message. So the API release (Checkpoint D) is live and checked before Memorycard sends anything, and the API is never rolled back past D83 while the bot runs: stop the bot first (section 8). The reverse is safe: the current API accepts an older bot, because `authorName` is optional.
- **The internal API is blocked at Caddy before any image that contains it runs**, and stays blocked through every deployment and rollback (section 5).
- **Only reviewed, identifiable commits are rehearsed and released** (section 2).
- **A verified backup comes before every migration.** Reverting an image never reverses a migration; only the backup does.
- **Players are public by default, and the owner's decisions always win** (section 9, D83). A participant's first valid result in the scores channel makes them public under their Discord nickname; an opt-out, a custom name or an erasure is never overridden by anything the bot sends.
- **Secrets are never displayed**, typed on a command line, logged or copied into the repository (section 6).

## 2. Publishing and merging order

The image that is rehearsed must be the image that is released, built from the commit the Pi checks out.

1. The owner reviews the release branches (website and Memorycard).
2. With approval, push the website release branch (not merged yet), so the commit exists on GitHub.
3. `bash scripts/deploy-backend.sh --publish` (approval; GHCR push) builds `git archive HEAD:services/api` for linux/arm64 and labels the image with the commit (`org.opencontainers.image.revision`). Record `IMAGE_TAG` and the commit.
4. Memorycard: build from `git archive HEAD` for linux/arm64 with the commit in the label and the tag (`memorycard:<release>-<sha12>`); never published to a registry ([D66](decisions.md)); delivered with `docker save | gzip | ssh <pi> docker load` (approval).
5. Rehearse those exact images on the Pi (Checkpoint C).
6. With approval, fast-forward `trunk` to the rehearsed commit and push. The Pi later runs `git pull --ff-only`; confirm `git rev-parse HEAD` on the Pi equals the image's revision label (`docker image inspect -f '{{index .Config.Labels "org.opencontainers.image.revision"}}'`).
7. Any change after the rehearsal means a new image, a new tag and a new rehearsal of what changed. Tags are never reused or overwritten.
8. Before delivery, scan both release images and the public images production runs: `bash scripts/scan-images.sh <api image> <memorycard image>` and `bash scripts/scan-images.sh --platform linux/arm64 caddy:2-alpine postgres:15-alpine cloudflare/cloudflared:<pinned>`. Trivy runs without network during the scan (only its public databases are downloaded first), so nothing about the images leaves the machine; reports stay in `~/website-scans` (700). Assess every critical and high finding for applicability (tech-debt, section A).

## 3. Backups

`scripts/backup-prod-db.sh --prod [--verify]` dumps the database with `pg_dump -Fc` using the postgres container's own credentials (nothing secret is read or printed), writes `pw-<database>-<UTC time>.dump` and its `.sha256` into `~/website-backups` (directory 700, files 600), and deletes only its own dumps older than 14 days, never the 3 newest good ones. A failed run changes nothing: a failed `pg_dump` or an archive that does not read back (`pg_restore --list`) leaves no file, and a dump that fails `--verify` is renamed `*.dump.unverified`, so the last good backup always keeps its place (tested by injecting each failure, 2026-12-04). `--verify` restores the new dump into a throwaway `postgres:15-alpine` container with no network and tmpfs storage, then compares `scripts/db-fingerprints.sql` (per-table counts and hashes; never rows) with the live database, bounding the append-only `page_views` at the dump's newest row. Stop Memorycard first when an exact comparison is needed, because its tables change while it runs.

- **Before every release or migration:** a verified backup (`--verify`), plus copies of `.env` (`cp -p .env ~/website-backups/env-<UTC time>`, mode 600) and of `client/dist` (`tar -czf ~/website-backups/dist-<UTC time>.tgz -C client dist`).
- **Nightly** (enabled at Checkpoint D, 2026-12-06): the user's crontab runs `15 4 * * * cd /home/<user>/app && bash scripts/backup-prod-db.sh --prod >> ~/website-backups/backup.log 2>&1` (04:15 Pi time, Eastern). It does not use `--verify`: once Memorycard runs, its tables change during the comparison and every night's dump would be set aside as unverified; each dump is still read back with `pg_restore --list`. Check it with `crontab -l` and `tail ~/website-backups/backup.log`; run a `--verify` backup by hand before any release. 14-day retention applies to dumps only: the `env-*`, `config-*` and `dist-*` copies from releases are removed by hand once a release is accepted (they hold secrets or old builds). Off-Pi copies are deferred until after launch.
- **Restoring** into production is a last resort (section 8): restore into a new database, check fingerprints, then swap names, so the failed database is kept for inspection.
- **Dumps are private:** they hold visitor IPs and Discord user IDs. Retention is what bounds how long erased player data survives (section 10). After any restore, re-apply every recorded erasure **before** the API serves the public site or Memorycard runs (section 10).

## 4. Website release (Checkpoint D)

Each step is approved separately; stop at any failure and use section 8.

1. **Read-only pre-checks:** `chmod 600 .env` first (it was 644 at Checkpoint C; the only change in this step); `$C ps`; record the running `IMAGE_TAG` (`grep -c '^IMAGE_TAG=' .env` must be 1); `df -h`, `free -m`; the cloudflared version (`$C exec cloudflared cloudflared --version`); `systemctl is-enabled docker`.
2. **Backups** as in section 3. Until this release the Pi's checkout has no `backup-prod-db.sh`: run it from a `git archive` of the release commit with `COMPOSE_PROJECT_NAME=app` and a symlink to `~/app/.env`, as rehearsed in Checkpoint C. After step 3 it runs from `~/app` as written.
3. **Source:** `git fetch && git pull --ff-only`; check the commit (section 2). Nothing restarts yet.
4. **Caddy:** recreate it explicitly, because the Caddyfile is a single-file bind mount and a running container keeps the old file: `$C up -d --no-deps --no-build caddy`. Confirm the block is loaded (`$C exec caddy cat /etc/caddy/Caddyfile | grep -c 'handle /api/internal'` is 1), copy the loaded file out and run `CADDYFILE=<copy> bash scripts/check-caddy-internal-block.sh`, then `bash scripts/check-internal-block-live.sh http://127.0.0.1:<port>` on the Pi and `bash scripts/check-internal-block-live.sh https://jakemarten.dev` from outside.
5. **API with the internal API still disabled:** set `IMAGE_TAG` to the new tag (one line; edit in place), leave `MEMORYCARD_INGEST_TOKEN` unset or empty, `$C pull site_api && $C up -d --no-deps --no-build site_api`. Flyway applies the pending migrations (V4–V6 for the first release). Check `/api/actuator/health`, the Flyway history (all `success`), the fingerprints of the existing tables against the backup, `SMOKE_BASE_URL=https://jakemarten.dev bash scripts/smoke-local.sh` (read-only; never `--track` against production), and the live block check again.
6. **Token:** `bash scripts/env-set-secret.sh MEMORYCARD_INGEST_TOKEN .env <path to Memorycard's .env.prod>` (section 6), then `$C up -d --no-deps --no-build site_api`. Through Caddy and Cloudflare every internal path still answers Caddy's empty 404 (live block check); on the Docker network an unauthenticated request answers 401.
7. **Frontend** (may wait for Checkpoint E): `bash scripts/deploy-frontend.sh --dry-run` (read-only SSH), then `--apply` with approval; check every page, `AnalyticsPing`, and the browser console.

**Frontend-only releases** (no API rebuild, no migration, no restart; Caddy serves `client/dist` through a read-only bind mount, so files go live as they are written):

1. On the desktop, from a clean, pushed commit: `(cd client && npm ci && npm run build && npm run lint && npm test)`, then `bash scripts/deploy-frontend.sh --dry-run` (builds, then `rsync -n`; read-only SSH; review the list).
2. On the Pi: `cd ~/app && tar -czf ~/website-backups/dist-$(date -u +%Y%m%dT%H%M%SZ).tgz -C client dist`, and `tar -tzf` it to check it reads back.
3. With approval: `bash scripts/deploy-frontend.sh --apply`. Hashed assets go first, `index.html` last, and nothing is deleted.
4. Verify: `SMOKE_BASE_URL=https://jakemarten.dev bash scripts/smoke-local.sh` (never `--track`), then every page in a browser with the console open and `AnalyticsPing` firing once per navigation (a real visit; no screenshot runs against production).
5. Rollback: the previous assets are still on the Pi (nothing is deleted), so restoring the previous `index.html` reverts the release: `tar -xzf ~/website-backups/dist-<UTC time>.tgz -C ~/app/client dist/index.html`. For an exact copy of the old tree, extract the archive into a scratch directory and `rsync -a --delete <scratch>/dist/ ~/app/client/dist/`.
6. The Pi's checkout needs no `git pull` for a frontend-only release (the files come from the desktop build), but pull before the next backend release.

**Lessons from Checkpoint D (2026-12-06):**
- Run multi-step remote work as a script file (`scp`, then `ssh host 'bash file </dev/null'`): in a heredoc piped to `ssh … bash -s`, `docker compose exec -T` reads the rest of the script from stdin and the remaining steps silently never run.
- An image referenced as `name:tag@sha256:…` is pulled without a plain tag: inspect it by the full reference from `$C config --images`.
- Comparing images across hosts: compare `docker image inspect -f '{{json .RootFS.Layers}}'`, not IDs (the desktop's containerd store reports the index digest).
- `/api/system/current` and `/api/system/history` are the metrics routes.

Image refresh (Checkpoint C): `caddy:2-alpine` and `postgres:15-alpine` are unpinned tags, and the Pi's copies were 13–15 months old. Run `$C pull caddy postgres` before step 4, so the recreations below use current images. PostgreSQL 15.14 → 15.20 is a minor update on the same data directory, rehearsed with identical fingerprints. Never pull or recreate `site_api` outside step 5.

Log rotation (D73): every service's Compose definition bounds its log to 3 json-file files of 10 MB. A running container keeps the settings it was created with, so the limits apply only once each container is recreated: Caddy and `site_api` are recreated in steps 4–6; recreate `postgres` (a brief database restart; the data is in its volume) and `cloudflared` (after it is pinned, Checkpoint C; a brief tunnel interruption) in the same window with `$C up -d --no-deps --no-build <service>`. Check with `docker inspect -f '{{.HostConfig.LogConfig}}' <container>`. The Docker daemon's own configuration is not changed.

Loopback-only Caddy (decision D67): if the tunnel reaches Caddy over the Docker network and nothing on the LAN uses the site port, set `CADDY_PORT=127.0.0.1:<port>` in the Pi's `.env` (validated: it publishes on loopback only) and recreate Caddy. `CADDY_PORT` must always be set: unset, the merged Compose files publish two ports.

## 5. Caddy rules

- `handle /api/internal* { respond 404 }` comes before `handle_path /api/*` and must be present in every Caddyfile that runs while an API image with the internal endpoints runs and has a token.
- After any Caddyfile change: recreate Caddy (not `reload`), then the throwaway check and the live check (step 4 above).
- **Rolling Caddy back:** only to a Caddyfile that still contains the block. If none works, first disable the internal API (empty `MEMORYCARD_INGEST_TOKEN`, recreate `site_api`: every internal path then answers 404 from the API itself), then revert Caddy.
- The API independently refuses any internal request that carries proxy headers (Caddy always adds `X-Forwarded-For`), so a missing block still fails closed while the token is set. The live check reports that case as a failure because it is the second layer, not the first.

## 6. Credentials

- `scripts/env-set-secret.sh KEY FILE [FILE...]` generates 32 random bytes (hex) and writes the same value into every file. It refuses a key that already has a value (nothing changes; exit 3) unless `--replace`, keeps one line per key, writes through a temporary file and leaves each file mode 600. `--status` reports whether the key is set without its value; `--stdin` reads a value without echo (for a Discord token pasted from the developer portal).
- The ingestion token lives only in the website's `.env` and Memorycard's `.env.prod` on the Pi.
- The production Discord token is **reset at launch** (D66): the new token goes only into the Pi's Memorycard `.env.prod` via `--stdin --replace`; the desktop copy is removed.
- Before editing any env file: a mode-600 backup copy. Never `cat`, `grep` without `-c`, or `config` an env file.

## 7. Memorycard launch (Checkpoint E)

The bot's own commands are in Memorycard's private runbook. It starts only after Checkpoint D: the API image from this release (D83 or later) must be serving on the Pi before Memorycard sends anything (section 1). In outline, each step approved: a fresh verified backup; reset the Discord token; deliver the image, `compose.yaml` and `.env.prod` (recaps off, legacy channel unset); `check-access`; register the channels; grant temporary legacy access, dry run, import, `import verify` (zero differences), freeze, revoke and `check-access`; pin the notice in the scores channel (results appear publicly; ask for another name or to opt out) and record any opt-outs already known, before the bot starts; start the bot with reactions off until the scores backlog has caught up and no failures are open (this enrolls everyone with a result in the scores channel, section 9); the owner's spot check, including the enrolled names; the players who posted only in the legacy channel are made public by ID with their current Discord names (section 9); frontend release; go-live (`reactions-since` now); then recaps (Send Messages granted, `RECAPS_ENABLED=true`, `DASHBOARD_URL=https://jakemarten.dev/memorycard`, silent, 08:00 New York; D68).

**Prepared at Checkpoint D (2026-12-06; nothing started, no Discord connection):**
- The bot image `memorycard:m4-rc-08e73bf1c26e` (ARM64, the winners recap of D100) is loaded on the Pi; its layers match the desktop build.
- `~/memorycard` (700) holds `compose.yaml` from that commit, `reports/` (700) and `.env.prod` (600): `MEMORYCARD_ENV=prod`, `MEMORYCARD_MODE=dry-run`, `RECAPS_ENABLED=false`, an empty `DASHBOARD_URL`, `API_BASE_URL=http://site-api:8080`, and the ingestion token. The Discord token and the server and channel IDs are still the template's placeholders.
- Memorycard's `status` authenticated against the production API from a one-off container on `app_default` (0 results, 0 failures).
- The release frontend is built and dry-run against the Pi (`deploy-frontend.sh --dry-run` at `ad763cb`); it is applied in Checkpoint E, after the import and spot check, so the public dashboard is never empty.

**Done at Checkpoint E (2026-12-06, D102):** in the order above, except that the owner chose not to wait for the pinned notice (no known opt-outs or name overrides). Legacy import verified with zero differences, frozen, and legacy access revoked and checked; the bot started with reactions off and caught up the scores backlog without reactions; all 7 players public; frontend released (`dist` backup kept); `reactions-since` set to the exact time of go-live, not a date; recaps enabled. Posts made after Add Reactions was granted but before `reactions-since` was set got no reaction. That is by design, so set it promptly once the permission is granted. Details in Memorycard's private runbook.

On the Pi, owner commands run in a one-off container on the website's network (production publishes no API port): `docker compose run --rm memorycard <command>` with `MEMORYCARD_ENV_FILE=.env.prod`, `WEBSITE_NETWORK=app_default` and `MEMORYCARD_IMAGE=memorycard:<tag>`, always with `--no-build` for `up`.

## 8. Rollback

| Failure | Action |
| --- | --- |
| Caddy change | Section 5. Never restore a Caddyfile without the internal block while the API has a token. |
| New API image misbehaves, migrations succeeded | If Memorycard is running and the previous image predates D83 (the first release's previous image has no Memorycard API at all), stop the bot first (`docker compose stop memorycard`) and keep it stopped until an API at D83 or later is back. Set `IMAGE_TAG` back to the recorded tag, `$C up -d --no-deps --no-build site_api`. The previous image was rehearsed against the new schema (Flyway ignores newer applied migrations). Never prune images during a release. |
| A migration fails | PostgreSQL runs each migration in a transaction: the schema and the Flyway history are unchanged (rehearsed with a deliberately failing migration, 2026-12-04). Roll the image back as above. If a `success = false` row or a partial object ever appears: stop `site_api` and Memorycard, restore the pre-release dump into a new database, check fingerprints, rename the databases, start the previous image. Visitor rows written since the dump are lost unless copied over. |
| Import wrong | The legacy import publishes no one (only scores-channel results enroll players). Exclude results, or restore the dump taken just before the import; Discord is the source of truth and the import is idempotent. |
| Bot misbehaves | `docker compose stop memorycard` (the kill switch); previous image tag; `RECAPS_ENABLED=false`; remove Send Messages. |
| Publication problem | `players set <id> --hidden` takes effect immediately (`no-store`); frontend rollback from the `dist` backup. |

## 9. Players, names and privacy (D83)

Memorycard is a scoreboard for a small group of friends. Taking part is public by default, and a notice pinned in the scores channel says so: submitted results appear publicly on Memorycard, and anyone can ask for another display name or to opt out. The workflow maintains itself; nobody has to be registered when they join (D83, superseding the hidden-by-default rule of D82 for new participants).

- **Identity:** players are keyed by Discord user ID, taken from each message's author and fixed per message. Names come from Discord's own author and member data for that ID, never inferred from results. Public responses never contain Discord IDs.
- **Automatic enrollment:** a participant's first valid result in the scores channel makes them public. The name is their server nickname, else their display name, else their username, as Memorycard reads it when it sends the result; whitespace is collapsed, control and format characters are removed, it is cut to 40 characters, and "Player" is used if nothing is left. A name another player already shows gets " (2)", " (3)", … The slug (profile URL) is generated from it: lowercase letters and digits joined by hyphens, at most 40 characters, `player` if nothing is left, `-2`, `-3`, … if taken. Ordinary messages, posts with only errors, rejected results and the legacy channel never enroll anyone.
- **Once only:** enrollment records the time (`consent_updated_at`), and from then on nothing the bot sends changes the player's name or visibility: not a nickname change, an edit, a re-import, a retry or `reprocess`.
- **The owner's decisions always win**, and automatic enrollment never republishes a hidden or erased player:
  - **Rename:** `players set <id> --public --name N` (the slug and profile link stay; `--slug S` changes it, and the old link then 404s).
  - **Publish someone by ID**, for example a player who posted only in the legacy channel or one who opted back in: `players set <id> --public` uses their current Discord name, looked up read-only by ID.
  - **Hide (opt out):** `players set <id> --hidden` clears the name and slug and hides the player from every public statistic at once. It can be recorded before someone ever posts, so they are never enrolled.
  - **Erase:** section 10.
- **Statistics:** results are kept whatever the visibility, so hiding, renaming or republishing never changes anyone's history.
- **The exceptions register** (owner's private file, mode 600, outside both repositories): only opt-outs, custom names or slugs and erasures, each with its Discord ID and the date applied. Someone who joins needs no entry.
- **After a database restore**, before the API serves the site or the bot runs, re-apply the register in this order: erasures, then opt-outs (`--hidden`), then custom names and slugs. A dump may predate any of them, and the bot's catch-up would otherwise enroll or keep a player against a later decision. Players who first posted after the dump are enrolled again automatically when the bot catches up.

## 10. Erasure (D65)

`players erase <id>` (Memorycard; asks for the ID to be typed again) calls `POST /internal/memorycard/players/{id}/erase`. In one transaction, serialized with ingestion on the player's row, it deletes the player's results, their messages and those messages' failure records, clears the public name, slug and consent time, and keeps only the Discord ID with `erased_at`, so that nothing of theirs is stored again: new posts, edits, imports, `reprocess` and forced imports are all answered `ignored`, and `players set` refuses to republish the ID (`player_erased`). Repeating it changes nothing. It cannot be undone through any command.

**Procedure:** note the erasure in the exceptions register; take a backup if one is due; run `players erase <id>` and keep the printed counts in the register (counts only); check `players list` (shows `erased`) and the public directory; delete any private Memorycard reports and import summaries that include the player (section 11).

**What it does not reach, and what to tell the player:**
- Discord itself: their own messages stay in the channel, under their control; the bot's reactions on them stay.
- Recaps already posted in Discord, screenshots and other people's copies. Memorycard never edits or deletes posted recaps.
- Backups: dumps taken before the erasure keep the data until they expire (14 days nightly; release-time backups must be deleted by the same deadline). After a restore, re-apply every erasure in the register before the API serves the site or the bot runs.
- Deletion tombstones (bare message IDs from deleted messages) hold no author and stay.
- Failure records of messages that were never stored hold no author; a retry answers `ignored`.
- The erased marker itself: the Discord ID and the erasure time, kept to refuse re-ingestion. Removing it would let the next import bring the data back.

## 11. Retention of backups and reports

- Database dumps: 14 days (`backup-prod-db.sh`); release-time dumps, `.env` copies and `dist` archives are deleted once the release is accepted and no later than 14 days after it.
- Memorycard dry-run reports (display names unless anonymized, parsed results, message links) and import summaries (Discord IDs) in `reports/` (directory 700, files 600, gitignored): kept until the import they describe is verified, then deleted; never copied off the machine that made them. Any that include an erased player are deleted at erasure.
- Disposable rehearsal and drill databases hold real data: they are removed, with their storage, as soon as the rehearsal is accepted. `scripts/rehearsal-stack.sh` keeps its database in tmpfs, so `down` removes everything. Memorycard's `drill_api.sh` keeps an anonymous volume after `down` (a known limitation, D97): remove it by hand (`docker volume ls --filter dangling=true`).
- The exceptions register: kept for as long as Memorycard runs; it holds only what section 9 lists.
- Container logs hold IDs and codes only, never message content or tokens.

## 12. Cloudflare

- `/api/games*` is served with `Cache-Control: no-store`; `check-internal-block-live.sh` fails if Cloudflare reports `HIT`, `STALE`, `UPDATING` or `REVALIDATED` for it. Confirm no Cache Rule overrides origin headers for `/api/*` (Checkpoint C), so a withdrawn player cannot be served from a cache.
- `cloudflared` is pinned by tag and digest in `docker-compose.prod.yml`. Checkpoint C pinned the running `2026.6.1` (D99). Checkpoint D upgrades it to the rehearsed `2026.12.0` (D101), after checking provenance (Docker Hub digest, Cloudflare's GitHub release) and its scan. The previous pin, kept in the file's comment, is the rollback. A later upgrade is the same one-line change, checked the same way.
- No Cache Rule overrides the origin for `/api/*`: at Checkpoint C every `/api/*` response, repeated, was `cf-cache-status: DYNAMIC`.

## 13. Release record: D121–D124 (2026-12-08)

The Medal Chest, server-computed medals (D121), the 2026-12-08 eligibility cutoff (D122), the 3/5/7/10/15/20-day streak thresholds (D123) and the chest's final look (D124), approved by the owner and released in the order of section 1: the API, then Memorycard's bot, then the frontend, each verified before the next. No migration; Caddy, the Compose files, `.env` (apart from `IMAGE_TAG`), Memorycard's `.env.prod` and `compose.yaml`, PostgreSQL and the tunnel were not changed.

- **Before (desktop):** the API's full suite (474 tests, Testcontainers), the client's tests (62), build, build guard and lint (the 14 baseline problems), `smoke-local.sh`; Memorycard's `pytest` (803 passed; the contract copies match this repository) and `ruff`, and its `scripts/e2e_local.sh` against an API built from the release commit (6 passed, including the fixed-date milestone scenario). `trunk` fast-forwarded to `9af5225` and pushed; Memorycard's `main` to `4b6d7d5` and pushed. Both release images scanned (`scan-images.sh`): exactly the findings already assessed (API: the two Spring Framework 6.2.19 criticals assessed in [`tech-debt.md`](tech-debt.md) and 9 high; bot: 0 critical, 59 high), none new.
- **Backups (Pi):** `backup-prod-db.sh --prod --verify` wrote `pw-pwPROD-20261208T183944Z.dump`, restored and fingerprint-matched with the bot running; `.env` copied to `env-20261208T183943Z` and `client/dist` archived to `dist-20261208T183943Z.tgz` (read back: 368 entries), all in `~/website-backups`.
- **API (18:40Z):** the Pi's checkout fast-forwarded from `ad763cb` to `9af5225` (no Caddyfile, Compose or migration changes), `IMAGE_TAG=sha-9af52256511a-20261208T183244Z` (was `sha-ad763cb971f8-20261207T012207Z`), `site_api` pulled and recreated. Checked: health 200; the running image's revision label equals the checkout; arm64; Flyway 6 of 6 successful (no new version); no API errors in the log; the internal block live on the Pi and through Cloudflare; an internal request without a token on the Docker network answers 401; `/api/games/medals` is `no-store` and `cf-cache-status: DYNAMIC`, lists the 7 public players by slug with no IDs, and counts one Triple Kill (2026-12-08) and nothing earlier; `SMOKE_BASE_URL=https://jakemarten.dev bash scripts/smoke-local.sh` passed.
- **Memorycard (18:42Z):** `memorycard:medal-chest-4b6d7d59a89b` (arm64, labelled `4b6d7d5`) delivered with `docker save | ssh | docker load` (layers equal to the desktop build). With it, before deploying: `status` (0 open failures), `check-access` (least privilege; 9 of 9 medal emojis), and read-only `recap preview` for 2026-12-01, 12-04, 12-07 and 12-08 with both the running cutoff bot and the new one: identical text for every date (no medals before the cutoff; one Triple Kill on 12-08). After `up -d --no-build`: connected to its one guild, `recaps at 08:00:00 America/New_York`, `recap 2026-12-07 already posted` (nothing re-sent), a sync pass with no failures, `status` unchanged; same restart policy, read-only root and bounded logs.
- **Frontend (18:44Z):** the frontend-only procedure of section 4 from `9af5225` (`npm ci`, build, lint, tests, `--dry-run`, then `--apply`); `smoke-local.sh` against production passed and all 204 built files (the nine medal images included) were byte-identical through Cloudflare; the live bundle has the "Multiwins" label and the emerald laurels and none of the exploration's preview switches.
- **Not verified live:** a reaction on a new post (none arrived during the release; the reactions setting is unchanged), the first recap with server-computed medals (2026-12-09 08:00 New York, for 2026-12-08), and a browser visit to the profiles (the owner's own visit: no automated browser runs against production, so analytics stay clean).
- **Rollback, in reverse order:** the frontend alone: `tar -xzf ~/website-backups/dist-20261208T183943Z.tgz -C ~/app/client dist/index.html`. The bot: `MEMORYCARD_IMAGE=memorycard:medal-cutoff-9f37749e17d8 docker compose up -d --no-build` in `~/memorycard` with the usual exports (Memorycard runbook §9); never `memorycard:medals-65c42e96a8e0`, which counts medals from before 2026-12-08. The API only after the bot: `IMAGE_TAG=sha-ad763cb971f8-20261207T012207Z`, then `$C up -d --no-deps --no-build site_api`; the Medal Chest then shows its error state until the API returns. No database restore is needed for any of these (nothing was migrated or stored).
- **Retention:** the release-time `env-*` and `dist-*` copies and the dump are removed by hand once the release is accepted, and no later than 2026-12-22 (section 11).

## 14. Release record: D125–D126 (2026-12-08)

Selectable leaderboard ranking, Win Rate by default or Average (D125), and its four presentation refinements (D126), approved by the owner and released API first, then the frontend, each verified before the next. This release closes the current Memorycard development cycle. No migration. Memorycard's bot (image and configuration), PostgreSQL, Caddy, the Compose files, the tunnel and `.env` (apart from `IMAGE_TAG`) were not changed or restarted.

- **Before (desktop):** the API's full suite (489 tests, Testcontainers), the client's `npm ci`, tests (68), build, build guard and lint (the 14 baseline problems), and `smoke-local.sh`. Memorycard's `main` (`826fe00`, unchanged by this release): `pytest` 803 passed and 6 skipped (the contract copies match), and `ruff` clean. `memorycard-ranking-methods` pushed; `trunk` fast-forwarded from `3fec7e5` to `8229420` and pushed. `deploy-backend.sh --publish` built `ghcr.io/jwbmarten/site-api:sha-8229420565d4-20261208T195657Z` (linux/arm64, labelled `8229420565d4…`). `scan-images.sh`: 2 critical and 9 high, the same findings as section 13 and all already assessed in [`tech-debt.md`](tech-debt.md) (the Spring Framework 6.2.19 pair; the BusyBox and OpenSSL QUIC highs); none new. The D125 and D126 review screenshots and capture scripts are kept in `.baseline/review/d125-d126/` (gitignored).
- **Backups (Pi, 20:04Z):** `backup-prod-db.sh --prod --verify` wrote `pw-pwPROD-20261208T200406Z.dump`, then restored it and matched its fingerprints with the live database. `.env` was copied to `env-20261208T200406Z` (identical, mode 600) and `client/dist` archived to `dist-20261208T200406Z.tgz`: 374 files, extracted and byte-identical to the live directory. All three are in `~/website-backups`.
- **API (20:05Z):** the Pi's checkout fast-forwarded from `9af5225` to `8229420` (no Caddyfile, Compose, migration or backup-script changes). `IMAGE_TAG=sha-8229420565d4-20261208T195657Z` (was `sha-9af52256511a-20261208T183244Z`; still one line). `site_api` was pulled and recreated with `--no-deps --no-build` and was healthy after about 12 seconds. Checked:
  - The running image's revision label equals the checkout; it is arm64, and its `RootFS.Layers` equal the desktop build's.
  - Flyway is still 6 of 6 successful ("No migration necessary"), and the log has no errors. Its only warnings are the two invalid `limit` requests that `smoke-local.sh` sends on purpose.
  - 43 public responses were captured on the Docker network (not through Caddy, so no analytics) before and after the swap:
    - Every non-leaderboard endpoint is byte-identical: `/games`, players, medals, two days of daily results, and every game's records, puzzles and rounds.
    - Without `ranking`, all nine leaderboards (three games, all time, 30 days, 7 days) equal `?ranking=average` and carry `"ranking":"average"`.
    - Eight of the nine equal the old response apart from that field. The ninth, Tradle over 30 days, splits two players who both showed 4.9 guesses: exact averages of 4.900 and about 4.905 now place them 3rd and 4th, where they had shared 3rd. This is D125's approved exact comparison.
    - Under `?ranking=win-rate` the order differs from Average where the figures disagree (MapTap all time, GeoHistory all time and 30 days, Tradle all time and 30 days).
    - `ranking=bogus` and an empty `ranking` return 400 `invalid_parameter`.
  - Through Cloudflare, all three forms are `no-store` and `cf-cache-status: DYNAMIC`, and the bad value returns the JSON 400.
  - The internal block holds on the Pi (`http://127.0.0.1:8088`) and through Cloudflare. Internal requests without a token on the Docker network get 401, including the leaderboard with `ranking`.
  - `/api/games/medals` is byte-identical to its pre-release response: no IDs, one Triple Kill on 2026-12-08 and nothing earlier.
  - `SMOKE_BASE_URL=https://jakemarten.dev bash scripts/smoke-local.sh` passed.
- **Frontend (20:07Z):** `deploy-frontend.sh --dry-run`, then `--apply`, from `8229420` with a clean tree. Checked:
  - All 204 built files are byte-identical through Cloudflare, and the Pi's `index.html` equals the build.
  - The live Memorycard chunk has the ranking selector, the `memorycard.ranking` preference and the "participation required to qualify" footer, and no longer has the all-time cards' "Out of 1,000 points" note. Its stylesheet has the trophy, Overview controls and active-metric rules.
  - `smoke-local.sh` against production passed again.
- **Not verified live:**
  - The owner's browser visit, where no automated browser runs against production, so analytics stay clean. That visit should cover:
    - A fresh browser opening on Win Rate.
    - The Leaderboards, Overview and profile selectors sharing one choice.
    - The Tradle standings with winners and trophies.
    - The cards without the note.
    - The checklist items for D125 and D126.
  - The next recap (2026-12-09 08:00 New York). The bot is unchanged, and its internal leaderboard without `ranking` still ranks by average.
  - The items left open in section 13: a reaction on a new post, and the first recap with server-computed medals.
- **Rollback.** No database restore is needed for either step; nothing was migrated or stored.
  - **Frontend alone:** `tar -xzf ~/website-backups/dist-20261208T200406Z.tgz -C ~/app/client dist/index.html`. The previous hashed assets are still on disk; the deploy never deletes. The old frontend sends no `ranking`, so the new API serves it the average ranking it always had.
  - **API, after the frontend:** set `IMAGE_TAG=sha-9af52256511a-20261208T183244Z` (one line, edited in place), then `$C up -d --no-deps --no-build site_api`. Then check health, the revision label, `check-internal-block-live.sh` on the Pi and through Cloudflare, and the medals.
  - **Bot:** unchanged; section 13's rollback targets still apply.
- **Retention:** the section 13 and section 14 release-time `env-*` and `dist-*` copies and dumps are removed by hand once the release is accepted, no later than 2026-12-22 (section 11).
- **Remaining maintenance (no feature work):**
  - Retention cleanup, as above.
  - Optionally deleting the merged remote branches `memorycard-frontend-refinement`, `memorycard-m4-release-prep` and `memorycard-ranking-methods` (all contained in `trunk`).
  - The planned, separately approved move to a supported Spring Boot line for the Spring Framework 6.2 advisories, and base-image refreshes for the BusyBox and OpenSSL highs ([`tech-debt.md`](tech-debt.md)).
  - Re-running the OSV query and `scan-images.sh` before any later release.

## 15. Release record: D127–D141 (2026-12-09)

Memorycard as a standalone app with its own sticky navigation (D127), the quieter phone layout and the first-screen winners panel (D128–D134), the muted MapTap and GeoHistory palettes and the small Overview refinements (D134–D141), all approved by the owner and released together as a frontend-only release (§4). This release closes the current development cycle. The API, Memorycard's bot, PostgreSQL, Caddy, the Compose files, the tunnel and `.env` were not changed, rebuilt or restarted.

- **Before (desktop):** `npm ci`, `tsc -b`, `npm run build`, lint (the 14 baseline problems), `npm test` (68 passed), `check-memorycard-build.mjs` (OK) and `smoke-local.sh` (all passed). `memorycard-standalone-nav` pushed; `trunk` fast-forwarded from `798fd7c` to `7ed51b2` and pushed. The review screenshots are kept in `.baseline/review/` (gitignored). Memorycard's `main` is unchanged and in sync with GitHub.
- **Backup (Pi, 05:35Z):** `client/dist` archived to `~/website-backups/dist-20261209T053523Z.tgz` (mode 600): 377 files, extracted and byte-identical to the live directory.
- **Frontend:** `deploy-frontend.sh --dry-run`, then `--apply`, from `7ed51b2` with a clean tree (assets first, then `index.html`; nothing deleted). Checked:
  - All 204 built files, `index.html` included, are byte-identical through Cloudflare (`https://jakemarten.dev`).
  - `SMOKE_BASE_URL=https://jakemarten.dev bash scripts/smoke-local.sh` passed (without `--track`).
- **Not verified live:** the owner's browser visit (no automated browser runs against production, so analytics stay clean). It should cover the Memorycard navigation and footer links, the phone winners panel in both layouts, and the MapTap and GeoHistory colours.
- **Rollback (frontend only; no database, API or bot step):** `tar -xzf ~/website-backups/dist-20261209T053523Z.tgz -C ~/app/client dist/index.html`. The previous hashed assets are still on disk because the deploy never deletes. For an exact tree, extract the archive into a scratch directory and `rsync -a --delete` its `dist/` over `~/app/client/dist/`.
- **Retention:** remove this release's `dist-*` copy by hand with sections 13 and 14's copies once the release is accepted, no later than 2026-12-23 (section 11).
- **Remaining maintenance (no feature work):** as in section 14, plus optionally deleting the merged remote branch `memorycard-standalone-nav`.

## 16. Release record: D142 (2026-12-09)

The phones' Overview refinements from the owner's production review on a Pixel 8 (D142): the stacked winner screens shrink moderately before falling back to the compact layout, the compact rows no longer spread apart, and the Back to today / Follow today status is a small text button closer under the masthead. Approved by the owner and released as a frontend-only release (§4). The API, Memorycard's bot, PostgreSQL, Caddy, the Compose files, the tunnel and `.env` were not changed, rebuilt or restarted.

- **Before (desktop):** `npm ci`, `tsc -b`, `npm run build`, lint (the 14 baseline problems), `npm test` (68 passed) and `check-memorycard-build.mjs` (OK). The local stack was already shut down, so the SPA routes were checked by the production smoke run below instead of `smoke-local.sh` locally. `memorycard-standalone-nav` pushed; `trunk` fast-forwarded from `413f74d` to `3eb664c` and pushed. The review screenshots (before and after at 412 × 807, 375 × 667 and 412 × 760) are kept in `.baseline/review/d142/` (gitignored).
- **Backup (Pi, 12:43Z):** `client/dist` archived to `~/website-backups/dist-20261209T124358Z.tgz` (mode 600): 381 files, extracted and byte-identical to the live directory.
- **Frontend:** `deploy-frontend.sh --dry-run`, then `--apply`, from `3eb664c` with a clean tree (nothing deleted). Checked:
  - All 204 built files, `index.html` included, are byte-identical through Cloudflare, and the live Memorycard stylesheet has the D142 compact-panel rule.
  - `SMOKE_BASE_URL=https://jakemarten.dev bash scripts/smoke-local.sh` passed (without `--track`).
- **Not verified live:** the owner's browser visit on the Pixel 8: the stacked layout today and on a pinned date, the status button's touch target, and the layout unchanged as the toolbar collapses.
- **Rollback (frontend only):** `tar -xzf ~/website-backups/dist-20261209T124358Z.tgz -C ~/app/client dist/index.html` returns to the D127–D141 release (`7ed51b2`); the previous hashed assets are still on disk. For an exact tree, extract the archive into a scratch directory and `rsync -a --delete` its `dist/` over `~/app/client/dist/`. Section 15's archive is the step before that.
- **Retention:** remove this archive with sections 13–15's once the release is accepted, no later than 2026-12-23 (section 11).

## 17. Release record: D143–D144 (2026-12-09)

The Overview's default date follows the latest results (D143): without `?date=`, it shows the latest New York date on or before today with a public result. A game already on a later-dated puzzle is resolved from its puzzle list (D144, a 90-day lookback). Approved by the owner and released as a frontend-only release (§4). The API, Memorycard's bot, PostgreSQL, Caddy, the Compose files, the tunnel and `.env` were not changed, rebuilt or restarted; no API change was needed.

- **Before (desktop):** `npm ci`, `tsc -b`, `npm run build`, lint (the 14 baseline problems), `npm test` (68 passed) and `check-memorycard-build.mjs` (OK). `memorycard-standalone-nav` pushed; `trunk` fast-forwarded from `6cfcb55` to `fe42b23` and pushed. The D143 review screenshots (the latest-results default and the stepped-to empty today) are kept in `.baseline/review/d143/` (gitignored).
- **Backup (Pi, 12:58Z):** `client/dist` archived to `~/website-backups/dist-20261209T125842Z.tgz` (mode 600): 384 files, extracted and byte-identical to the live directory.
- **Frontend:** `deploy-frontend.sh --dry-run`, then `--apply`, from `fe42b23` with a clean tree (nothing deleted). Checked:
  - All 204 built files, `index.html` included, are byte-identical through Cloudflare, and the live Memorycard chunk has D144's loading state.
  - `SMOKE_BASE_URL=https://jakemarten.dev bash scripts/smoke-local.sh` passed (without `--track`).
  - **Default date, from the public API:** at release, New York today was 2026-12-09 with no results (`/api/games/daily?date=2026-12-09`: 0 boards), and every game's latest result was 2026-12-08 (3 boards), none later-dated, so `/memorycard` opens on 2026-12-08 with "Latest results".
- **Not verified live:** the owner's browser visit (no automated browser runs against production): the 2026-12-08 default and its "Latest results" label, stepping to today's empty state, and the move to today, with "Live · Today", within about a minute of today's first result.
- **Rollback (frontend only):** `tar -xzf ~/website-backups/dist-20261209T125842Z.tgz -C ~/app/client dist/index.html` returns to the D142 release (`3eb664c`); the previous hashed assets are still on disk. For an exact tree, extract the archive into a scratch directory and `rsync -a --delete` its `dist/` over `~/app/client/dist/`.
- **Retention:** remove this archive with sections 13–16's once the release is accepted, no later than 2026-12-23 (section 11).

## 18. Release record: the recap's medals divider (bot only, 2026-12-09)

A thin divider above the recap's *Medals Earned* section, only when medals were earned: a short line of `─` in Discord subtext (`-#`), since Discord has no horizontal rule (Memorycard `9a6ad8b`, `discord-operations.md` §7). Approved by the owner and released as a bot-only release (Memorycard's `discord-operations.md` §9). The website (frontend and API), PostgreSQL, Caddy, the tunnel, `.env` and Memorycard's `.env.prod` and `compose.yaml` were not changed; no database write.

- **Before (desktop):** Memorycard's `pytest` (803 passed, 6 skipped: the end-to-end flow tests, which need `scripts/e2e_local.sh`, not run for this formatting-only change) and `ruff`; the recap tests check the divider's place and its absence without medals. `main` pushed (`9a6ad8b`). Image `memorycard:medal-divider-9a6ad8bf8db0` built for linux/arm64 and labelled with the commit; `scan-images.sh`: 0 critical and 59 high, exactly the running image's findings, none new.
- **Delivery and checks (Pi):** `docker save | ssh | docker load`; layers equal to the desktop build. With the new image, before switching: `status` (0 open failures), `check-access` (least privilege; 9 of 9 medal emojis) and a read-only `recap preview --date 2026-12-08` (one divider, directly above the medals heading; the marker last).
- **Bot (13:05Z):** `up -d --no-build` with the new image: connected to its one guild, `recaps at 08:00:00 America/New_York`, `recap 2026-12-08 already posted` (nothing re-sent), a sync pass with no failures; same restart policy, read-only root and bounded logs; no restarts.
- **One-time edit of the 2026-12-08 recap (13:06Z):** a throwaway script, not committed, run once from a one-off container of the new image with the bot's own credentials (never printed): it found the only message after 12:50Z whose last line is the 2026-12-08 marker, confirmed its author is the bot, and replaced its content with the divider inserted above the medals heading, mentions disabled (no pings). Dry run first; after the edit the message ID, timestamp, flags (silent, no embeds), mentions and reactions were unchanged, the marker still last and the divider present once; a second run found it and changed nothing. Discord shows the message as edited. The scheduler was not rerun and nothing was posted or deleted; the bot logged nothing for the edit. The script was deleted from the Pi and the desktop.
- **Not verified live:** the divider's look in the Discord clients (the owner's check), and the next recap with medals.
- **Rollback (bot only):** in `~/memorycard` with the usual exports, `MEMORYCARD_IMAGE=memorycard:medal-chest-4b6d7d59a89b docker compose up -d --no-build` (still on the Pi; the permanent fallback stays `memorycard:medal-cutoff-9f37749e17d8`, section 13). The edited recap needs no rollback; if ever wanted, the same kind of one-off content edit would remove the divider line.
- **Follow-up, the same morning (13:10Z):** a blank line between the divider and the medals heading (Memorycard `c1c440f`), released the same way as `memorycard:medal-divider-c1c440f51ffc` (`pytest` 803 passed; layers equal on the Pi; `status`, `check-access` and the 2026-12-08 preview checked first; connected, `recap 2026-12-08 already posted`, a clean sync pass). Its scan adds one glibc high (CVE-2026-136270, `libc-bin`/`libc6`, fixed in `2.41-12+deb13u6`), from a vulnerability-database update, not this release: the running image rescanned shows the same 61 findings, and both share the base layer; it goes with the planned base-image refresh. The 2026-12-08 recap was edited again with the same script safeguards (dry run, one marker match, the bot's own message, mentions off, idempotent second run): ID, timestamp, flags, mentions and reactions unchanged. Rollback: `memorycard:medal-divider-9a6ad8bf8db0`, then `memorycard:medal-chest-4b6d7d59a89b`.
- **Second follow-up (13:16Z):** *Medals Earned* as a `#` heading, the title's level, with a blank line under it (Memorycard `2368eaf`, `memorycard:medal-divider-2368eaf4d252`), released and checked the same way (`pytest` 803 passed; scan unchanged from the running image's 61 findings; layers equal; `status`, `check-access` and the 2026-12-08 preview first; connected, `recap 2026-12-08 already posted`, a clean sync pass). The 2026-12-08 recap was edited a third time with the same safeguards; ID, timestamp, flags, mentions and reactions unchanged, idempotent second run. Rollback: `memorycard:medal-divider-c1c440f51ffc`, then the earlier tags above.
- **Third follow-up (13:22Z):** the layout the owner approved on the edited recap: the divider directly above the `#` *Medals Earned* heading (whose own margin gives the room), and a line holding only a zero-width space (U+200B) under it, since Discord drops a plain blank line after a heading (Memorycard `acc2c5d`, `memorycard:medal-divider-acc2c5d2b1f0`; `pytest` 803 passed; scan unchanged; layers equal; `status`, `check-access` and the 2026-12-08 preview first; connected, `recap 2026-12-08 already posted`, a clean sync pass). The 2026-12-08 recap had already been edited to this layout for the owner's review (same safeguards), so it was not edited again. Rollback: `memorycard:medal-divider-2368eaf4d252`, then the earlier tags above.

## 19. Release record: D145–D149 (2026-12-11)

The new logo intro (D145, with the corrected line work of D148), the Daily winners as standalone CRT screens from 640 px with pixel type and lined game names (D145–D146), and the masthead logo matching the intro, with heavier joining lines (D147, D149). Approved by the owner in the preview and released as a frontend-only release (§4). The API, Memorycard's bot, PostgreSQL, Caddy, the Compose files, the tunnel and `.env` were not changed, rebuilt or restarted.

- **Before (desktop):** `npm ci`, `tsc -b`, `npm run build`, lint (the 14 baseline problems), `npm test` (68 passed) and `check-memorycard-build.mjs` (OK, 204 files, no preview data). `memorycard-standalone-nav` pushed; `trunk` fast-forwarded from `7b62910` to `e643482` and pushed. Review screenshots are in `.baseline/review/winners-crt/` (gitignored).
- **Backup (Pi, 03:27Z):** `client/dist` archived to `~/website-backups/dist-20261211T032719Z.tgz` (mode 600): 386 files, extracted and byte-identical to the live directory.
- **Frontend:** `deploy-frontend.sh --dry-run`, then `--apply`, from `e643482` with a clean tree (nothing deleted). Checked:
  - All 204 built files, `index.html` included, are byte-identical through Cloudflare. `/memorycard` serves `index-BwwYp28x.js`, and the intro is served as `memorycard-logo-intro-D93Q7V1F.webp` (`image/webp`, 47,346 bytes).
  - The live Memorycard chunk has the 3,320 ms splash timing and the equal-height screens; its stylesheet has the screens' sizes and the game name's lines.
  - `SMOKE_BASE_URL=https://jakemarten.dev bash scripts/smoke-local.sh` passed (without `--track`).
- **Not verified live:** the owner's browser visit (no automated browser runs against production): the splash in a new tab (it plays once per tab), the Daily winners screens at desktop, tablet and phone widths, and the masthead logo.
- **Rollback (frontend only):** `tar -xzf ~/website-backups/dist-20261211T032719Z.tgz -C ~/app/client dist/index.html` returns to the D143–D144 release (`fe42b23`); the previous hashed assets are still on disk. For an exact tree, extract the archive into a scratch directory and `rsync -a --delete` its `dist/` over `~/app/client/dist/`.
- **Retention:** remove this archive with sections 13–17's once the release is accepted, no later than 2026-12-25 (section 11).
- **Note:** the deploy scripts' SSH needs the Pi agent: `export SSH_AUTH_SOCK=~/.ssh/agent-mypi.sock` (without it, SSH falls back to a password and fails).

## 20. Release record: D150 (2026-12-11)

The new logo intro and masthead logo (D150; artwork only). Approved by the owner in the preview, including the intro's final frame differing from the masthead logo. Released as a frontend-only release (§4). The API, Memorycard's bot, PostgreSQL, Caddy, the Compose files, the tunnel and `.env` were not changed, rebuilt or restarted. The shelved section-scroll experiment (`experiment/mobile-section-scroll`) is not in the release: none of its commits or files are in `09f74c0`.

- **Before (desktop):** `npm ci`, `tsc -b`, `npm run build`, lint (the 14 baseline problems), `npm test` (68 passed) and `check-memorycard-build.mjs` (OK, 204 files). `memorycard-standalone-nav` pushed; `trunk` fast-forwarded from `63d6166` to `09f74c0` and pushed.
- **Backup (Pi, 23:09Z):** `client/dist` archived to `~/website-backups/dist-20261211T230913Z.tgz` (mode 600): 391 files, extracted and byte-identical to the live directory.
- **Frontend:** `deploy-frontend.sh --dry-run` (by checksum, only the four new hashed assets and `index.html` differ), then `--apply` from `09f74c0` with a clean tree (nothing deleted). Checked:
  - All 204 built files are byte-identical through Cloudflare. `/memorycard` serves `index-Bo8ooz40.js`, the intro `memorycard-logo-intro-CrSdpJSr.webp` (`image/webp`, 55,764 bytes) and the logo `memorycard-logo-wwiZEfX7.png` (33,384 bytes).
  - The live Memorycard chunk has the 2,950 ms splash timing.
  - `SMOKE_BASE_URL=https://jakemarten.dev bash scripts/smoke-local.sh` passed (without `--track`).
  - `/api/games/daily` for 2026-12-11 returns real boards for all three games.
- **Not verified live:** the owner's browser visit. The splash plays once per tab, so check it in a new tab.
- **Rollback (frontend only):** `tar -xzf ~/website-backups/dist-20261211T230913Z.tgz -C ~/app/client dist/index.html` returns to the D145–D149 release (`e643482`). The previous hashed assets are still on disk. For an exact tree, use the scratch-directory `rsync -a --delete` of §19.
- **Retention:** remove this archive with sections 13–19's once the release is accepted, no later than 2026-12-25 (section 11).
