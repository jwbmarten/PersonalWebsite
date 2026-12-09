# Memorycard design

The approved Phase 1 design for Memorycard, the Discord bot that records friends' daily geography-game results, and for the statistics dashboard at `/memorycard` on this site. It was approved on 2026-12-02 with amendments. Roadmap and status: [`integration-plan.md`](integration-plan.md). Decision log: [`decisions.md`](decisions.md). Date rules: [`date-time-conventions.md`](date-time-conventions.md).

This repository is **public**. Every example here is **synthetic**: invented scores, placeholder IDs, no names. Real (anonymized) examples and the parser details live in the private Memorycard repository (`docs/parsers.md`, `docs/requirements.md`, `docs/discord-operations.md`).

**Channel terminology.** Memorycard knows two channel **roles**:
- **`scores`:** the dedicated channel for results, monitored continuously.
- **`legacy`:** the original conversation channel, used only for the one-time historical import.

These are role names, not the channels' Discord names. Real channel names and IDs are never published in this repository. Earlier drafts called the roles `live`/`history`, or the "games" and "main" channels.

**How to read this document.** Each statement is one of:

| Label | Meaning |
| --- | --- |
| **Requirement** | Confirmed by the owner |
| **Decision** | Approved design choice (D-numbers in [`decisions.md`](decisions.md)) |
| **Provisional** | An assumption that the available evidence does not establish (see §3 for what the Phase 3b dry run settled) |
| **Deferred** | Deliberately left for a later phase or release |

The schema and API below are an approved **design direction**, not a contract to implement word for word. A simpler implementation that meets the requirements is preferred, and meaningful deviations are flagged for review.

## 1. Scope and principles

**Requirements:**
- About 5–6 regular players.
- Initial games: MapTap, GeoHistory, Tradle. Adding a game must be straightforward.
- A dedicated scores channel is monitored continuously.
- A one-time import covers the earlier results in the legacy channel (the original conversation channel).
- Game-specific confirmation reactions.
- Automated daily Discord recaps.
- A public dashboard showing player-approved nicknames only.

**Principles:**
- **Proportionate.** No message queue, cache, extra database, or generic framework without a demonstrated need.
- **Understandable code** with meaningful tests.
- **The dry run informs the design.** The real-history dry run may simplify the model or the parsers.
- **Assumptions are validated, not locked in.**

## 2. Architecture

```
Discord scores channel ─▶ Memorycard (Python, uv, discord.py)
                            │  parse, react, recap
                            │  HTTP + bearer token, Docker network only
                            ▼
                         site_api /internal/memorycard/**  (Spring Boot)
                            │  validate, reconcile, compute stats
                            ▼
                         PostgreSQL (existing DB, Flyway V4+)
                            ▲
React /memorycard ◀── public /api/games/** (public players only)
```

| Component | Owns | Never does |
| --- | --- | --- |
| Memorycard (private repo) | Discord access, history scans, game detection and parsing, reactions, recap posting, the owner CLI | Hold database credentials, compute rankings, or store state locally |
| Spring Boot | Validation, persistence, reconciliation, processing state (checkpoints, failures, recap records), and **all** statistics and rankings | Talk to Discord |
| React | Presentation | Rank or aggregate on its own |

**Decision D1: state lives on the server.** Bot processing state lives in PostgreSQL behind the internal API, so Memorycard needs no database or volume of its own.

**Single source of statistics.** `GameStatsService` (Spring) computes every ranking and aggregate. It takes a population parameter: `PUBLIC` for the website and `ALL` for Discord recaps.

## 3. The games

Labels:
- **confirmed:** from the game's own site;
- **verified:** against the owner's examples and, from Phase 3b, against every real result in the historical dry run;
- **observed:** real evidence points strongly one way, but the fact itself was not observed directly;
- **provisional:** an assumption that the available data cannot establish.

| | MapTap | GeoHistory | Tradle |
| --- | --- | --- | --- |
| Scoring | **Confirmed:** 5 rounds, each 0–100 by distance, weighted ×1, ×1, ×2, ×3, ×3, maximum 1,000. **Verified:** the reported final score equals the weighted sum in every example and in all 167 real results of the Phase 3b dry run. | **Confirmed:** 5 questions, each 0–100 by distance, weighted ×1, ×1, ×2, ×3, ×3, maximum 1,000, no time bonus. | **Confirmed:** guess a country from its export treemap in at most 6 guesses. Fewer is better. X/6 is a failure. |
| Share symbols | Each round has an emoji. **Undocumented.** **Verified** in Phase 3b to be overlapping score bands, so an emoji never implies a fixed score. Stored as received, never interpreted. | **Confirmed tiers:** 🟢 90–100, 🟡 50–89, 🔴 1–49, ⚫ 0 (⚫ not yet seen). **Provisional:** 📜 may mean a perfect 100. Every real result is consistent with that, but the tier ranges are too wide to establish it, so it remains unresolved. Unknown symbols are kept, with no tier. | **Verified:** each guess row has 5 squares; 🟩 🟨 ⬜ seen. ⬛ (Worldle's dark-mode square) is still accepted but has never been seen. |
| Daily reset | **Confirmed:** the player's **local** midnight | **Confirmed:** midnight **Eastern Time**; everyone gets the same questions | **Observed:** midnight UTC. Strongly supported by the Phase 3b data, but the exact rollover has not been directly observed. |
| Identity in the share | Month and day, no year | Month abbreviation and ordinal, no year | Puzzle number. **Verified** for #1696–#1733: #n = 2022-03-07 + (n − 1) days, one number per day with no gaps. Extrapolation beyond that range is provisional. |
| Late play | Paid replays of the last 90 days exist | Past days are browsable or Pro | Unknown |

**Requirement:** players rarely replay old puzzles, but late posts happen.

**Players' timezones:** America/Denver, America/New_York, Europe/Berlin. Players in Berlin can be on the next MapTap day while US players are still on the previous one.

Synthetic share examples. The values are invented; MapTap's is consistent with the weighting.

```
www.maptap.gg March 3
90🔥 75👏 100🎯 88🎓 64🤨
Final score: 821

GeoHistory · Mar 3rd
742 / 1,000
🟢🟡📜🟡🔴
www.geohistory.gg

#Tradle #1100 X/6
🟩🟨⬜⬜⬜
🟩🟩🟨⬜⬜
🟩🟩🟩⬜⬜
🟩🟩🟩🟨⬜
🟩🟩🟩🟩⬜
🟩🟩🟩🟩🟨
https://oec.world/en/games/tradle
```

## 4. Parsing (Memorycard)

Full details, the real-format notes, and the test matrix are in the private repo's `docs/parsers.md`. Summary:

- **Registry.** Each game is a small module that declares:
  - `slug`, `display_name` and `version` (for example `tradle/1`);
  - `reaction_emoji`;
  - a header regex;
  - a `parse(header, body_lines, ctx)` function that returns a `ParsedResult` or a `ParseFailure(reason_code)`.
  The core message-processing logic never names a specific game.
- **Segmentation.**
  1. Normalize the text: newlines, NFC, non-breaking spaces. Emoji are compared with variation selectors (U+FE0F) removed.
  2. Find **every** game header **anywhere in a line**, so commentary before a header on the same line is allowed.
  3. Each block runs from its header to the next header or the end of the message.
  4. The game's parser reads its expected lines. Anything after them is commentary and is ignored.
- **The header is the only trigger.** Casual mentions ("my coworker got 900 today"), bare game URLs, discussion of a puzzle, attachments, link previews and unsupported games produce nothing.
- **A header followed by an invalid body** is a `ParseFailure`, an **error** issue (§7): the player's share is malformed.
- **A parser crash** is an **internal** error with the reason code `parser_exception`. It is a Memorycard bug to fix and reprocess, and is kept distinct from a malformed share. It never counts as a player's mistake.
- **Warnings** do not block a result. Examples:
  - a MapTap final score that differs from the weighted sum (the reported score is kept);
  - a GeoHistory score outside the range implied by its tiers;
  - an unknown round symbol;
  - a Tradle number far from its expected date.
- **Several results of the same game in one message** are separate results, keyed by puzzle. If the same game and puzzle appear twice, the last occurrence wins.
- **Ignored authors and content:** Memorycard's own messages, other bots and webhooks (configurable), system messages, threads, and forwarded snapshots.

## 5. Puzzle identity and dates

**Decisions D2 and D5.** These rules follow [`date-time-conventions.md`](date-time-conventions.md):

| Concept | Type | Source |
| --- | --- | --- |
| Canonical puzzle identity (`puzzle_key`) | text | MapTap and GeoHistory: the puzzle date `YYYY-MM-DD`. Tradle: the puzzle number. |
| Puzzle date | `DATE` | MapTap and GeoHistory: from the share, with the year inferred. Tradle: derived at read time from the number and the catalog epoch. |
| Submission time | `TIMESTAMPTZ` | Discord `posted_at`: ordering and audit only |
| Edit time | `TIMESTAMPTZ` | Discord `edited_at`: stale-revision detection only |
| Ingestion time | `TIMESTAMPTZ` | Server `created_at`/`updated_at`: audit only |

- **Year inference (MapTap, GeoHistory).** This is a pure function of the month, the day, and the message's `posted_at`:
  - The candidates are the years before, of and after `posted_at`'s UTC year.
  - Accept a candidate D when `−LATE_WINDOW_DAYS ≤ D − utc_date(posted_at) ≤ +1`. The +1 covers players ahead of UTC, such as Berlin after midnight.
  - Choose the closest candidate. Feb 29 is invalid in non-leap years.
  - No candidate is an **error** issue (`puzzle_date_out_of_window`): nothing is assigned to a guessed puzzle.
  - `LATE_WINDOW_DAYS` is configurable on the bot (default 120). The Phase 3b dry run found no late submissions, so the 120-day default is retained; the data does not show that a shorter window would be enough.
  - Never uses the current or ingestion date, so reprocessing is deterministic.
  - The server checks only that the puzzle date is not in the future: at most `utc_date(posted_at) + 1`.
- **Tradle (amendment A3).**
  - The puzzle **number** is the identity, and results are never rejected because of their number-to-date relationship.
  - `games.puzzle_epoch` holds the date of puzzle #1, 2022-03-07.
    - The formula is **verified for #1696–#1733**: all 74 Tradle results in the Phase 3b dry run, plus the owner's own later results.
    - Extrapolation beyond that range stays **provisional**.
    - `epoch_status` is `assumed`, `observed` or `confirmed`. Tradle's is `observed`: it fits every real result, but the game does not publish it.
  - The date is **derived when read**, so correcting the epoch is a one-row change that touches no results.
  - A post far from the mapped date gets a warning issue for review.
  - Without an epoch, Tradle results stay on number-keyed boards and all-time stats, but are left off date-keyed views.
  - **Rollover:** the number changes at midnight UTC. This is strongly supported by the Phase 3b data, but the exact rollover has not been directly observed. A Tradle puzzle date is therefore a UTC calendar day.
- **Reporting zone.** "Today", "yesterday", date ranges, streak currency and the recap day use **America/New_York**. Puzzle dates themselves never pass through a timezone. Site analytics stay UTC.

## 6. Data model

**Decision D6:** relational common columns plus validated JSONB per-game details, in one additive migration, `V4__games.sql`. V1–V3 are never edited. Discord IDs are positive `BIGINT`s in the database and **strings** in JSON, because they exceed JavaScript's safe integers.

**As built in Phase 4a.1 Checkpoint B** ([`decisions.md`](decisions.md) D21–D24). The migration itself is authoritative. Changes from the Phase 1 direction:
- deletions are a separate tombstone table instead of `deleted_at`;
- `revision_at` is a generated column;
- composite foreign keys keep each message consistent with its player, and each game with its puzzle kind;
- `submitted_at` and `label` are dropped;
- `retained_at` and `position` are added to results;
- `game_recaps` moves to Phase 4b.

**Tables:**

| Table | Purpose and key columns |
| --- | --- |
| `games` | **Columns:**<br>• `slug` (PK); `display_name`;<br>• `puzzle_kind`: `date` \| `number` \| `challenge`;<br>• `primary_metric`: `score` \| `attempts`; `higher_is_better`;<br>• nominal `max_score` and `max_attempts`, for display only; they never constrain results;<br>• `puzzle_epoch` and `epoch_status` (`assumed` \| `observed` \| `confirmed`): number games only, always set together;<br>• `details_version`; `sort_order`; `active`.<br>**Seeds:**<br>• MapTap and GeoHistory: date puzzles, scored, nominal maximum 1,000;<br>• Tradle: numbered puzzles, attempts, nominal maximum 6, epoch 2022-03-07 (`observed`). |
| `game_players` | • A surrogate `id` (PK) and a unique `discord_user_id`.<br>• `is_public`, which defaults to **false**.<br>• `public_name`: trimmed, 1–40 characters.<br>• `public_slug`: unique; lowercase words joined by hyphens.<br>• `consent_updated_at`.<br>CHECK: a public player has a name, a slug and a consent time. |
| `game_channels` | • `discord_channel_id` (PK).<br>• `role`: `legacy` \| `scores`. These are role names, not Discord channel names.<br>• `window_start` (inclusive) and `window_end` (exclusive); either may be open.<br>• `reactions_since`; `checkpoint_message_id`; `frozen_at`. |
| `game_messages` | • `discord_message_id` (PK); the channel; the player.<br>• `posted_at`; `edited_at` (never before `posted_at`).<br>• `revision_at`, a generated column: `coalesce(edited_at, posted_at)`.<br>• `parse_issues`: a JSONB array of `{game, position, severity, reason}`, with reason codes only.<br>• `parser_set_version`. |
| `game_message_deletions` | `discord_message_id` (PK), `observed_at` and `recorded_at`. A permanent tombstone with no foreign key, so it can precede its message (D22). |
| `game_results` | One message's contribution to one (game, puzzle). UNIQUE (message, game, `puzzle_key`).<br>**Consistency:**<br>• `player_id`: a composite FK keeps it equal to the message's author;<br>• `game` and `puzzle_kind`: a composite FK to the catalog.<br>**Puzzle identity:**<br>• `puzzle_key` must equal the typed identity;<br>• date games: `puzzle_date` as `YYYY-MM-DD`, years 1–9999;<br>• number games: `puzzle_number` in decimal, 1–999,999.<br>**Position:** `position` (≥ 0) is the block position from the last successful parse. It is not unique and never used for precedence.<br>**Values:** either `score` and `max_score`, or `solved`, `attempts` and `max_attempts`. A failure uses every attempt.<br>**Other columns:**<br>• `details`, a JSONB object;<br>• `parser_version`;<br>• `retained_at` (§7 R3, R8);<br>• `removed_at`;<br>• `excluded_at` and `excluded_reason`. |
| `game_processing_failures` | `discord_message_id` (PK), the channel, `error_code` (a format-checked code), `attempts`, the first and last failure times, and `resolved_at`. No content. |
| View `counted_game_results` | The latest-wins selection (§7: R1, R2, R5). Tradle's date is derived from the epoch. |
| Views `maptap_rounds`, `geohistory_rounds` | `jsonb_array_elements … WITH ORDINALITY` over the counted results: result, round number, then the score and emoji, or the symbol and tier. |

**Deferred to Phase 4b:** `game_recaps`, with (recap_date, channel) as the PK; `status` (`claimed` \| `posted` \| `skipped_empty` \| `missed`); the claim token and time; and the Discord message ID.

**What goes in `details` (v1):**
- MapTap: `{"rounds":[{"score":90,"emoji":"🔥"}, …5]}`
- GeoHistory: `{"rounds":[{"symbol":"🟢","tier":"great"}, …5]}`. The tier is `perfect`, `great`, `ballpark`, `off`, `zero`, or `null` for an unknown symbol.
- Tradle: `{"grid":["🟩🟨⬜⬜⬜", …]}`

**Validation of `details`:**
- A Java validator per game (Phase 4a.2) checks the exact shape and ranges.
- The database checks only type and size:
  - `details` is an object of at most 4,096 bytes;
  - `parse_issues` is an array of at most 65,536 bytes.

**Limits of these checks.** The size limits and the `error_code` format check are basic database safeguards, **not complete privacy validation**. Phase 4a.2's validators enforce the payload shapes and the reason-code contract. They also keep out raw text, Memorycard's local-only `detail`, and commentary.

**Why this shape:**
- Everything that is ranked or filtered uses typed columns, so `CHECK`s and indexes work.
- Round-level analysis uses small views over JSONB, which is fast at about 7k results a year.
- A new game needs no DDL: one `games` row plus a validator.
- Per-game tables would need a migration and new queries for every game.
- A generic "rounds" table would not fit Tradle's guess grid.
- The trade-off: JSONB is validated in application code rather than by column types. That is acceptable with a single writer, and `details_version` is there for shape changes.

**Indexes:**
- Results: the latest-wins index on (game, player, puzzle_key, message ID descending), restricted to rows that are neither removed nor excluded.
- Messages: (channel, message ID).
- A (game, puzzle_date) index waits for a demonstrated need.

Statistics are computed on read, with no caches or materialized views.

**Java persistence (Phase 4a.1 Checkpoint C, [`decisions.md`](decisions.md) D25):**
- Records in `com.jake.api.model.games` and six focused `NamedParameterJdbcTemplate` repositories in `com.jake.api.repo.games`, all with explicit SQL.
- `puzzle_key` is always generated from a typed date or number identity. Challenge games have no Java support yet.
- A result upsert clears `retained_at` and `removed_at` but keeps exclusions and tombstones, so a refreshed result can still be inactive.
- The repositories are building blocks. The reconciliation rules in §7 are implemented by the Phase 4a.2 service, in one transaction per message.

**Not stored (D4):**
- Message bodies, commentary, matched raw text, and unrelated messages.
- Discord display names. Recaps use mentions instead.

## 7. Reconciliation: latest wins

**Definitions:**
- A **submission** is one `game_results` row.
- A message's **revision** is `coalesce(edited_at, posted_at)`.
- An **issue** has severity `error` (a parse failure or server rejection) or `warning`. It is stored in `parse_issues` as `{game, position, severity, reason}`, with reason codes only and never Memorycard's local `detail`.
  - A warning carries the position of the accepted result it belongs to.
  - A malformed share and an internal `parser_exception` stay distinct (D23).
  - Both keep earlier results (R4), but only the former is the player's mistake.

| Rule | |
| --- | --- |
| **R1 Latest wins (D2)** | For each (game, player, puzzle_key), the counted submission is the active one with the greatest Discord message ID (snowflakes are time-ordered). Within a message, the later position wins. Ordering uses the **original posting time**: an edit corrects its own submission and does not make it newer. |
| **R2 Active** | `removed_at` and `excluded_at` are NULL, and the message has no deletion tombstone (`game_message_deletions`). |
| **R3 Whole-message replace** | The bot sends a message's complete parse: its results and its error issues. In one transaction: (a) **stale guard**: an older revision than the stored one does nothing (`stale`), the same or a newer revision is applied (the same revision is how reprocessing with improved parsers works); (b) a deleted message stays deleted (`deleted`); (c) incoming results are upserted by (game, puzzle_key), which clears `removed_at` and `retained_at` but never `excluded_at`; (d) every other active submission (g, p) of the message is **removed**, unless **game g has an error issue in this revision**, in which case it is **retained**: `retained_at` is set, keeping the first time if it is already set (D24); (e) `parse_issues` and the revision are stored, and any processing-failure record is resolved. |
| **R4 Failures never erase** | An error issue for a game keeps the message's earlier submissions for that game. Whole-message failures (a bot exception, the API down) never reach the server. Only a successful parse that no longer contains a result removes it. |
| **R5 Deletion** | Records a permanent tombstone (D22), which also suppresses a message stored after it. The view falls back to the player's previous active submission for that puzzle, if any, so the counted state always matches the newest result still visible in Discord. |
| **R6 Idempotency** | Duplicate delivery or a replay returns `unchanged`. Older messages can't displace newer ones (R1). Out-of-order edits are `stale`. Both channels share player identities and rules. |
| **R7 Exclusion** | An owner-only manual exclusion, with a reason, for history that can no longer be read from Discord. |
| **R8 Reaction sets (amendment A1)** | After each message is reconciled, the server reports three sets of games: **active** (any active submission from the message); **confirmed** (every result the current revision recognized for that game was stored, at least one exists, and there is no error issue for that game); **retained** (earlier submissions kept because of an error issue, i.e. rows with `retained_at`; needs review). Reactions follow **confirmed** only. After R3, a message's active rows with `retained_at` NULL are exactly the current revision's stored results, so **confirmed** means: such a row exists for the game, and the game has no error issue. |

**Several puzzles of one game in a message (amendment A2):**
- Two MapTap dates in one message coexist.
- An edit that removes one of them leaves the other.
- An edit that changes one result's date replaces only that result.
- A broken block keeps every unmatched submission of that game in the message, because the bot can't tell which puzzle was broken.
- Removing all of a game's blocks removes all of that game's submissions from the message.
- **Positions:** each result stores the `position` from its last successful parse.
  - A retained result may keep a position from an earlier revision, which a block in the current revision can reuse.
  - Warning positions in the current `parse_issues` therefore belong to the current revision's results, and are never matched blindly to retained ones.

**Worked example:**
1. A message holds all three games, and all three are stored. It gets 🗺️ 📜 💵.
2. The author edits it and corrupts the Tradle grid. The server upserts MapTap and GeoHistory and retains the earlier Tradle result (flagged).
3. The confirmed set is now {maptap, geohistory}, so Memorycard removes its own 💵.
4. A later fix stores Tradle again, and 💵 returns.

An X/6 failure is a valid result and is confirmed.

## 8. Internal API (`/internal/memorycard/**`)

**Security:**
- A bearer token, `MEMORYCARD_INGEST_TOKEN`.
- Spring compares SHA-256 digests in constant time.
- With no token configured, the endpoints answer 404. A bad or missing token gets 401 with no detail.
- **Caddy** answers `handle /api/internal* { respond 404 }` before `handle_path /api/*`. Phase 4a verifies this through Caddy, including path variants.
- The bot reaches the API over the Docker network only (`http://site-api:8080`, the API service's network alias; Tomcat answers 400 to the service name `site_api`, whose underscore is not valid in a Host header, D98).

**Conventions:**
- Instants are UTC `…Z` with milliseconds.
- Dates are `YYYY-MM-DD` and are the game's own puzzle date.
- Errors look like `{"error":"<code>","message":"<safe text>"}`.

`PUT /internal/memorycard/messages` takes a batch of at most 100 messages. Each message is applied in its own transaction.

```json
{ "parserSetVersion": "0.1.0",
  "messages": [{
    "messageId": "<message-id>", "channelId": "<channel-id>", "authorId": "<user-id>",
    "postedAt": "2026-03-03T14:03:11.123Z", "editedAt": "2026-03-03T14:10:02.456Z",
    "authorName": "<server nickname>",
    "results": [
      { "game": "maptap", "position": 0, "puzzle": { "date": "2026-03-03" },
        "score": 821, "maxScore": 1000,
        "details": { "rounds": [ {"score":90,"emoji":"🔥"}, {"score":75,"emoji":"👏"}, {"score":100,"emoji":"🎯"},
                                 {"score":88,"emoji":"🎓"}, {"score":64,"emoji":"🤨"} ] },
        "parserVersion": "maptap/1", "warnings": [] },
      { "game": "geohistory", "position": 1, "puzzle": { "date": "2026-03-03" },
        "score": 742, "maxScore": 1000,
        "details": { "rounds": [ {"symbol":"🟢","tier":"great"}, {"symbol":"🟡","tier":"ballpark"}, {"symbol":"📜","tier":"perfect"},
                                 {"symbol":"🟡","tier":"ballpark"}, {"symbol":"🔴","tier":"off"} ] },
        "parserVersion": "geohistory/1", "warnings": [] } ],
    "issues": [ { "game": "tradle", "position": 2, "severity": "error", "reason": "grid_row_count" } ] }] }
```

`authorName` is optional and sent only with scores-channel messages that have results. The server uses it once, to enroll an undecided author (§12, D83); it is otherwise neither stored nor logged. An older Memorycard that omits it enrolls no one; a Memorycard that sends it needs a server that knows the field (unknown fields are a 400), so the API is released first.

```json
{ "messages": [{ "messageId": "<message-id>", "status": "updated",
    "activeGames": ["maptap", "geohistory", "tradle"],
    "confirmedGames": ["maptap", "geohistory"],
    "retainedGames": ["tradle"],
    "rejected": [], "revisionAt": "2026-03-03T14:10:02.456Z" }] }
```

**Statuses:**
- `created`, `updated`, `unchanged`;
- `removed` (the message no longer has any active result);
- `ignored` (an unknown message with nothing to store);
- `stale`, `deleted`;
- `error` (with `retryable`).

**Rejections:** `rejected: [{game, position, reason}]`, with reasons such as `score_out_of_range`, `invalid_details`, `unknown_game` and `puzzle_date_in_future`. A rejection is an error issue and follows R4.

**HTTP errors:**
- 400: malformed request;
- 401: bad or missing token;
- 409: frozen channel, without `force`;
- 413: batch too large;
- 503: database unavailable. The bot backs off and holds its checkpoint.

| Other internal endpoints (direction; simplify where possible) | Purpose |
| --- | --- |
| `POST /messages/deletions` `{messageIds, observedAt}` | Single and bulk deletes |
| `GET /messages?channelId&afterId&beforeId` | Stored messages in a window: revision, `confirmedGames`, needs-review. Used for reconciliation. |
| `GET` and `PUT /channels/{id}`, `PUT /channels/{id}/checkpoint` | Channel registration and role; checkpoint updates are monotonic (no going backwards without `force`) |
| `POST /failures`, `GET /failures?open=true` | Processing-failure ledger (codes only) |
| `GET /games` | Catalog; the bot checks its registry against it at startup |
| `GET /recaps/{date}`, `POST /recaps/{date}/claim`, `PUT /recaps/{date}` | Recap data (population ALL) and posting state (§11) |
| `PUT /players/{discordUserId}` | Owner-managed visibility and public name |
| `POST /results/{id}/exclude` | Manual exclusion (R7) |
| `GET /status` | Per-channel checkpoint (the newest processed message), the newest stored result (a separate marker), open failures, needs-review count, totals |

### 8.1 As built (Milestone 1, 2026-12-03)

The direction above holds, with these specifics and deviations. Code: `com.jake.api.memorycard`. Decisions: D26–D28.

**Security, in three layers:**
- **Token filter** on `/internal/**`, matched case-insensitively and with repeated slashes collapsed. An unset token, or one shorter than 32 characters, disables the API: every path answers 404. A missing or wrong token gets 401 with `WWW-Authenticate: Bearer` and no detail.
- **Proxied requests are refused:** a request carrying `X-Forwarded-For`, `X-Forwarded-Host`, `X-Forwarded-Proto`, `Forwarded`, `CF-Connecting-IP` or `CF-Ray` gets 404, even with a valid token. Caddy always adds `X-Forwarded-For`, so a request routed through Caddy can never reach these endpoints, whatever the path encoding. Memorycard calls the API directly and sends none of them.
- **Caddy** answers 404 for `/api/internal*` before proxying `/api/*`. `scripts/check-caddy-internal-block.sh` runs a throwaway Caddy with the repository Caddyfile and checks 13 path variants (case, encoding, dot and double-slash forms).
- **Compose:** `docker-compose.yml` passes `MEMORYCARD_INGEST_TOKEN` (empty means disabled, production's state until Phase 8). The dev-only `docker-compose.override.yml` publishes `127.0.0.1:8080` so that the bot can run on the host; the merged production configuration publishes no port.

**Conventions:**
- Discord IDs are decimal strings of positive 64-bit values (`invalid_id`, 400, otherwise).
- Instants are ISO-8601 UTC. Memorycard sends microseconds; the server truncates to microseconds before comparing or storing (D27).
- Requests are read strictly: unknown properties (such as `detail`, `text` or `content`), type coercion, duplicate keys and trailing data are all a 400 `malformed_request`. Error bodies are `{"error": code, "message": fixed text}` and never echo the input.
- `PUT /messages` takes an optional `force` (for a frozen channel); each outcome carries `react` (D27).

**Endpoints** (all under `/internal/memorycard`):

| Endpoint | Notes |
| --- | --- |
| `PUT /messages` | At most 100 messages and 1 MiB; one transaction per message, with a bounded retry (3 attempts) on deadlocks and lock failures |
| `POST /messages/deletions` | `{channelId, messageIds, observedAt, force}`; outcome per ID: `deleted`, `already_deleted`, `not_stored` or `channel_mismatch` |
| `GET /messages?channelId&afterId&beforeId&limit` | Stored, undeleted messages strictly between the bounds, oldest first (limit 1–1000, default 500): revision, the three game sets, needs-review and `react` |
| `GET /messages/{id}` | Owner diagnostics: issues, results with their IDs (for exclusion) and the game sets. No content exists to return. |
| `GET /games` | The catalog plus the reason codes the server accepts (`errors`, `warnings`, `rejections`). Memorycard refuses to go live if they do not cover every code its parsers emit. |
| `GET /channels`, `GET /channels/{id}` | Configuration and checkpoint |
| `PUT /channels/{id}` | Insert-only registration `{role, windowStart, windowEnd, reactionsSince}`; `role_conflict` (409) if registered with another role, otherwise unchanged (`created: false`) |
| `PUT /channels/{id}/checkpoint` | Monotonic unless `force` (`checkpoint_regression`, 409) |
| `PUT /channels/{id}/reactions-since`, `POST /channels/{id}/freeze` | `null` clears `reactions_since`; freezing keeps the first time |
| `GET /players`, `PUT /players/{discordUserId}` | Visibility, public name (NFC, Unicode-trimmed, 1–40 code points, no control or format characters except ZWJ; required for public, `public_requires_name`) and slug (optional: kept if the player has one, otherwise generated; a given slug in use is `slug_taken`, 409). Never overridden by automatic enrollment (D83). Each player carries `erasedAt`; an erased player is refused (`player_erased`, 409; V6, Milestone 4) |
| `POST /players/{discordUserId}/erase` | `{confirm}` must repeat the ID (`erasure_not_confirmed`, 400). Erasure (D65, §12): deletes the player's failure records, results and messages, keeps the ID with `erased_at`; answers `{discordUserId, alreadyErased, messages, results, failures, erasedAt}`; idempotent. Added in Milestone 4 (V6) |
| `POST /results/{id}/exclude` `{reason}`, `POST /results/{id}/include` | R7; the first exclusion time is kept |
| `POST /failures`, `GET /failures?open=true` | The failure ledger (codes only); 5 or more attempts is flagged as needing attention |
| `GET /status` | Per channel: checkpoint, newest result's message, messages, needs-review, `reactions_since`, freeze; totals and failures |

**Validation** (`ResultValidator`): every problem with a result is a **rejection** with a reason code (R4), never a database error:
- **Catalog and metrics:** `unknown_game`, `game_inactive`, `invalid_puzzle`, `puzzle_number_out_of_range` (Tradle #0), `puzzle_date_in_future` (after the UTC posting date + 1), `metric_mismatch`, `score_out_of_range`, `attempts_out_of_range` (Tradle `maxAttempts` 1–9), `invalid_parser_version`.
- **`invalid_details`:** MapTap is exactly 5 `{score 0–100, emoji}`; GeoHistory exactly 5 `{symbol, tier}` with a known tier or null; Tradle has one row per attempt of exactly 5 squares (🟩🟨⬜⬛, variation selectors ignored); no extra keys; at most 3,072 bytes. An emoji or symbol is 1–16 code points with no letters, digits, whitespace, control or private-use characters, so it cannot carry text.
- **Issues and warnings:** an issue is exactly `{game, position, severity: "error", reason}` and a warning is a code. Every code must be one the parsers can emit (the contract test keeps both repositories in step).

**Per-message errors** (status `error`; the rest of the batch continues): `invalid_message` and `unknown_reason_code` (always a Memorycard bug), `channel_not_registered`, `channel_frozen`, `outside_channel_window`, `message_conflict`, `internal_error`, and the retryable `lock_conflict`.

**HTTP errors:** 400 for a structurally broken request; 401; 404 (disabled, proxied, or an unknown resource); 409 for conflicts (role, slug, checkpoint, a deletion in a frozen channel); 413 for more than 100 messages or 1 MiB; 503 when the database is unreachable. Memorycard retries 5xx and connection failures after 2, 8 and 30 seconds, and never retries a 4xx.

**Deviations from the direction above:**
- **A frozen channel is a per-message error** (`channel_frozen`) in `PUT /messages`, not a 409 for the whole batch, so one frozen message cannot block the others. Deletions in a frozen channel still answer 409.
- **A 400 batch is split by Memorycard** into single messages; a single message the server refuses is recorded in the failure ledger as `api_<code>`. In practice content problems are per-message errors, so a 400 means a structural bug.
- **`ignored` carries `revisionAt` and `react`** like the other statuses; its game sets are empty.
- **Logging:** message IDs, statuses, reason codes, exception classes and SQLStates only. Records, payloads, user IDs and database exception messages are never logged; tests check this.

## 9. Public API (`/api/games/**`)

The API is served by Spring at `/games/**` with `Cache-Control: no-store` (as built, §9.1). The dashboard route is **`/memorycard`**.

**Rules for every public endpoint:**
- Results come from **public players only** (§12).
- Responses never contain Discord user, message or channel IDs, submission timestamps, parser data, or issues.
- Players are identified by `publicSlug` and `publicName`.
- Parameters are bounded: date ranges of at most 366 days and limits of at most 100. Anything else gets a 400.

| Endpoint | Returns |
| --- | --- |
| `GET /games` | Catalog: name, metric, direction, maximum, emoji, latest puzzle |
| `GET /games/daily?date=` | Every game's board for one puzzle date (the dashboard's default) |
| `GET /games/{slug}/puzzles?from=&to=` | Puzzle list: participants, group average or solve rate, winners (date picker, difficulty) |
| `GET /games/{slug}/puzzles/{key\|latest}` | One board: entries with rank, winner flag, value, details; margin; group statistics |
| `GET /games/{slug}/leaderboard?from=&to=&ranking=` | Per-player aggregates with `eligible` and the `minPlayed` that was applied, ranked by `ranking` (`win-rate` or `average`; absent: `average`; D125) |
| `GET /games/{slug}/players/{publicSlug}/history?from=&to=` | Time series and rolling averages |
| `GET /games/{slug}/rounds?from=&to=` | MapTap per-round statistics; GeoHistory symbol distributions |

A board as built (from the synthetic preview fixtures; invented player):

```json
{"game":"maptap","puzzleKey":"2026-11-20","puzzleDate":"2026-11-20","participants":4,"competitive":true,
 "winningMargin":0,"group":{"average":873.0,"median":903.0},
 "entries":[{"rank":1,"player":{"slug":"falcon","name":"Falcon"},"winner":true,"score":949,"maxScore":1000,
             "details":{"rounds":[{"emoji":"🔥","score":95}, "…"]}}]}
```

### 9.1 As built (Milestone 2, 2026-12-03)

`PublicGamesController` serves `/games/**` (through Caddy: `/api/games/**`). Decisions D29–D32.

- **Every response** is `Cache-Control: no-store` (not `no-cache`), so withdrawing consent leaves no reusable cached copy.
- **Population:** `GameStatsRepository` selects `counted_game_results` joined to `game_players` with `p.is_public` in SQL, so hidden players are removed **before** any calculation. They change nothing public: participant counts, ranks, wins, margins, averages, `available`, difficulty and "latest puzzle". A puzzle only hidden players played does not exist publicly. Players appear as `{slug, name}` only, ties ordered by name (case-insensitive), then slug.
- **Endpoints:**

| Endpoint | Returns |
| --- | --- |
| `GET /games` | `{games, reportingZone}`; each game: slug, name, puzzle kind, metric, direction, nominal maximum, latest public puzzle (no emoji, D38) |
| `GET /games/daily?date=` | `{date, boards}`: every game with a public result on that puzzle date (Tradle via its epoch) |
| `GET /games/{game}/puzzles?from&to` | Per puzzle: participants, competitive, group statistics, winners, difficulty flag; hardest and easiest (≥ 3 participants) |
| `GET /games/{game}/puzzles/{key\|latest}` | `Board`: participants, competitive, `winningMargin`, `group`, entries (rank, player, winner, value, maximum, `details`) |
| `GET /games/{game}/leaderboard?from&to&ranking` | `available`, `minPlayed`, the rule, the `ranking` applied (D125), and per player: rank (eligible only), eligible, played, average, best, wins, competitive played, win %, form, streak; for Tradle the distribution and solve streak |
| `GET /games/{game}/players/{slug}/history?from&to` | The player's series and a rolling 7-result average |
| `GET /games/{game}/rounds?from&to` | MapTap per-round averages, perfect rounds and weighted loss (overall and per player); GeoHistory symbol and tier distributions (overall, per round, and per player per round as `players[]`, D62); Tradle's distribution |

- **Added in Milestone 3 (2026-12-04, read-only, no migration; for the dashboard):**

| Endpoint | Returns |
| --- | --- |
| `GET /games/players` | `{players: [{player, games: [{game, played, firstPuzzleDate, lastPuzzleDate}]}]}`: public players with at least one counted result, ordered like every other list (E1) |
| `GET /games/{game}/rounds?from&to&player=` | With `player`, the same breakdown restricted to that public player's results (E2). `PlayerRounds` now carries `perfect[5]` and `averageWeightedLoss[5]` beside `averages[5]` (E3, additive) |
| `GET /games/{game}/records?from&to&player=` | `{game, from, to, player?, topResults[≤5], biggestMargins[≤5]}`. A top result is `{player, puzzleKey, puzzleDate, value fields, rank, participants, winner}`, best first, then most recent; failures never count. A margin is `{puzzleKey, puzzleDate, winner, margin, participants}` for outright wins (margin > 0), largest first, then most recent (E4) |

- **Added in D121 (2026-12-08, read-only, no migration):** `GET /games/medals` returns `{medals: [{key, name, kind, threshold, achievable}], players: [{player, counts: {key: n}}]}`: the nine medal definitions in display order (`kind` is `streak` or `multikill`; `achievable` is false for Overkill while there are three games) and every public player with a counted result, in player order, with a lifetime count for every medal (zero included), counting only from 2026-12-08 (D122). Computed on read from the public boards' winners (§13, Medals). Example (synthetic): `{"key":"killing_spree","name":"Killing Spree","kind":"streak","threshold":5,"achievable":true}` and `{"player":{"slug":"falcon","name":"Falcon"},"counts":{"killing_spree":4,"double_kill":26,"triple_kill":3,"…":0}}`.

  With `player`, every puzzle is ranked among **all public players first**, and only then filtered to that player: a personal best shows its real rank and participant count, and a "biggest win" is a margin over the rest of the public field. An unknown or hidden `player` gets the usual 404 `player_not_found`; a blank one a 400 `invalid_parameter`.

  Example (synthetic): `{"topResults":[{"player":{"slug":"falcon","name":"Falcon"},"puzzleKey":"2026-11-12","puzzleDate":"2026-11-12","score":967,"maxScore":1000,"rank":1,"participants":4,"winner":true}],"biggestMargins":[{"puzzleKey":"2026-11-12","puzzleDate":"2026-11-12","winner":{"slug":"falcon","name":"Falcon"},"margin":152,"participants":4}]}`.
- **Ranges:** both `from` and `to`, or neither (all time). Dates are strict `YYYY-MM-DD`; `from ≤ to`; an explicit range spans at most 366 days.
- **Errors:** `{error, message}` with fixed text that never echoes the input: 400 `invalid_date`, `invalid_range` or `invalid_parameter`; one 404 `player_not_found` for both an unknown and a hidden slug; 404 `game_not_found`, `puzzle_not_found`; 503 when the database is down.
- **Internal counterparts** (population ALL, token-guarded, §8): `GET /internal/memorycard/stats/{game}/leaderboard` (players by internal ID and Discord ID; the same optional `ranking`, D125) and the recap data (§11.1).

## 10. Discord integration

**Applications.**
- A **development** application lives only in a private test server with synthetic posts.
- A **production** application lives in the real server.
- They use separate tokens and separate `.env` files.

**Guardrails:**
- `MEMORYCARD_ENV`.
- A guild allowlist: the bot leaves or stops if it is in any other guild.
- A channel allowlist with roles.
- `MEMORYCARD_MODE=dry-run`, which hard-disables API writes, reactions and posts.

**Intents:** `guilds`, `guild_messages`, `message_content` (privileged; a portal toggle for bots in fewer than 100 servers). The bot does not use the members, presence or reaction intents; reactions are read from fetched messages.

**Permissions** (scope `bot`, **0** at the server level, granted through channel overwrites on the bot's role):

| Channel | Allow | When |
| --- | --- | --- |
| Scores channel | View Channel, Read Message History, Add Reactions, Send Messages | Permanent. Phase 3b granted View and Read History only; Add Reactions and Send Messages arrive with live processing in Phase 4a.3. |
| Legacy channel | View Channel, Read Message History | Only for each authorized scan or import, then **revoked** (an explicit deny). Revoked after the Phase 3b dry run. |
| Every other channel @everyone can see | **Deny** View Channel (the bot inherits @everyone) | Permanent |

The bot never gets Manage Messages (removing its own reactions doesn't need it), Mention Everyone, Embed Links, or Manage Channels. A `check-access` command reports the bot's effective permissions without reading content.

**Live processing (scores channel only):**
1. **Filter.** Events outside the allowlist, bot or webhook messages, system messages and thread messages are dropped before anything is logged.
2. **Parse.** A message with no header is never sent. A message with headers goes to `PUT /messages`.
3. **Reconcile reactions.** The desired set is the emoji of the `confirmedGames`. The actual set is the reactions where `me` is true, compared without FE0F. Memorycard adds the missing ones and removes extras with `remove_reaction(emoji, bot_user)`, so it never touches other users' reactions.
4. **Edits.** Fetch the message again, re-parse it, and `PUT`, even with zero headers (the server answers `ignored` or `removed`). Then reconcile reactions.
5. **Deletes and bulk deletes** go to `/messages/deletions`.
6. **Ordering.** A per-message lock serializes events for one message. The server's stale guard handles the rest.

**Reaction mapping** (each game module declares its own emoji):

| Game | Emoji | Code points |
| --- | --- | --- |
| MapTap | 🗺️ | U+1F5FA U+FE0F |
| GeoHistory | 📜 | U+1F4DC |
| Tradle | 💵 | U+1F4B5 |

**Reaction rules:**
- A reaction failure never undoes or re-sends a stored result. It is retried briefly in memory, and durably by the next reconciliation pass.
- Reactions are only added to messages posted at or after the channel's `reactions_since`, which is set at go-live.
- By default there are no reactions on the historical import or on the scores-channel backlog.

**Recovery** (no local state):
- **Two markers.**
  - The **checkpoint** is the newest message below which everything was handled, whether ingested, ignored or unrelated.
  - The **newest stored result** is a separate marker.
- **The checkpoint** advances only over a contiguous run of handled messages, in batches.
  - When the API is down, it holds.
  - A bot-side failure, such as a parser exception, is recorded in the failure ledger first. The checkpoint can then pass it, and the failure is retried with backoff. After 5 attempts it is reported as needing attention; it is never silently skipped.
- **On every new gateway session:**
  1. Catch up from the checkpoint, oldest first.
  2. Reconcile the window `[checkpoint time − 72 h, now]`: edits made while offline, deletions (stored IDs missing from Discord), and reactions.
- **Every hour:** a bounded reconciliation of the last 72 h (D12).
- **Manual `reprocess`:** runs over any range with the current parsers. It is idempotent, has a `--dry-run` option, and picks up formats the parsers have since learned.

**Limits of Discord history:**
- Deleted messages simply disappear; there is no tombstone, and no record of when.
- Only the final state of an edit is visible.
- A channel the bot can no longer read can't be reconciled at all (R7 handles that).

## 11. Historical import and daily recaps

**Legacy-channel import (one-time):**
- **Window:**
  - It starts at **2026-10-23 00:00 America/New_York**, inclusive. That is 2026-10-23T04:00Z, during daylight saving time.
  - It ends at the **creation time of the scores channel** (from its ID), exclusive. The time is read live and the owner confirms it.
  - Results were not posted in the legacy channel after that.
- **Procedure:**
  1. Grant temporary read access.
  2. Run `check-access`.
  3. Run the dry run. It writes a local, gitignored report with:
     - counts;
     - duplicates;
     - error and warning codes with jump links;
     - "suspicious unrecognized" messages, shown only as a masked shape;
     - boundary checks;
     - Tradle epoch consistency.
     It contains no message text.
  4. Refine the parsers and repeat until there are no unexplained failures.
  5. Rehearse into the **local** database, and check that a re-run is a no-op.
  6. With approval, run the production import.
  7. Verify the counts.
  8. **Freeze** the legacy channel; the server then refuses writes without `force`.
  9. **Revoke** access and confirm with `check-access`.
- **No reactions and no recaps** for history.
- **Status:**
  - **Done in Phase 3b** (2026-12-02), with the group's authorization: steps 1–4, plus a dry run of the scores channel. No parser change was needed.
  - **Access revoked** after the dry run.
  - **Still to come**, each needing separate approval and temporary access: the local rehearsal (Phase 4a.5) and the production import (Phase 8).
- **Limitation:** after revocation, edits and deletions in the legacy channel are invisible. Corrections use exclusion (R7) or a temporary re-grant and an idempotent re-run.

**Scores-channel backlog.** The first live start has no checkpoint, so it imports from the channel's creation. There are no reactions or recaps for those days.

**Daily recaps (D9):**
- **Posting time:** 08:00 America/New_York, configurable and DST-safe through `zoneinfo`.
- **Recap date:** the previous day in that zone, keyed by **puzzle date**. Players in Berlin may already have posted the next day's puzzle by 08:00; it belongs to the next recap.
- **Flow:**
  1. `claim` returns either a claim token, or "already posted or skipped", in which case Memorycard stops.
  2. If an earlier claim was never confirmed, Memorycard may have crashed after Discord accepted the post. It searches its own recent messages in the channel for the marker line (`-# Memorycard recap · YYYY-MM-DD`) and confirms that message instead of posting again.
  3. If no game has results, it records `skipped_empty` and posts nothing.
  4. Otherwise it posts plain text with `allowed_mentions` set to none. Names are `<@user>` mentions, which render as the server nickname without a ping. Links are wrapped in `<…>` to suppress previews.
  5. It records `posted` with the Discord message ID.
- **Offline at 08:00:** Memorycard posts late if it is back before 12:00, and records `missed` otherwise.
- **Content (since D100, a winners announcement):**
  - a "Yesterday's Winners" title and the date;
  - for each game with results, its icon and name, then only its winner(s) and the winning result (`966 points`, `1 guess`). Ties list every winner and say *Tied winners*; a single participant is shown as *Only player*; a game nobody solved says *Nobody solved it*;
  - a call to action and the dashboard link for that date (`/memorycard?date=…`, no preview);
  - the marker line last;
  - at most 2,000 characters (a long tie is cut to its first players with "& N more").
  - Before D100 each game listed its full standings, the participant count and the average or solve rate.
- **Snapshot:** recaps are never edited after late submissions. The dashboard is live. Editing recaps is **deferred**.
- Recaps draw on **all** participants, regardless of public visibility.

### 11.1 As built (Milestone 2, 2026-12-03)

**Import (4a.5):**
- `memorycard import --channel legacy` is the live, **resumable** import: the registered window, from the channel's checkpoint, saved every 100 messages; read-only on Discord and never reacting (D36). `reprocess` remains the full idempotent rescan.
- `GET /internal/memorycard/channels/{id}/summary` returns the channel's registered window, stored and needs-review message counts, open failures, and its counted results (latest wins among the channel's own active results, all players) per game, per puzzle and per player (Discord ID). Memorycard's `import verify` compares it with the dry run's private summary and refuses a different window.
- The real rehearsal targets the disposable drill database, not pwDEV (D37). A synthetic rehearsal runs in Memorycard's `scripts/e2e_local.sh`.

**Recaps (4b):** V5 adds `game_recaps`, one row per (recap date, scores channel). Decisions D33–D35.

| Column | Meaning |
| --- | --- |
| `status` | `claimed` → `sending` → `posted`, or `skipped_empty` / `missed` |
| `claim_token`, `claimed_at`, `leased_until`, `claim_count` | The current holder and its 10-minute lease |
| `first_claimed_at` | The first claim, kept across takeovers: recovery searches from it |
| `send_started_at` | Set when a holder was allowed to send, kept once set |
| `discord_message_id`, `completed_at` | The posted message; set when finished |

Named checks keep it consistent: `posted` ⇔ a message ID; open (`claimed`/`sending`) ⇔ no `completed_at`; `sending` has a send start; `skipped_empty` never has one; `claimed_at ≥ first_claimed_at` and `leased_until > claimed_at`.

| Endpoint (internal) | Behaviour |
| --- | --- |
| `GET /recaps/{date}` | `{recapDate, reportingZone, games, medals}`: per game with results on that puzzle date, in catalog order: participants, competitive, group statistics, and entries (rank, winner, `discordUserId`, value, maximum), population ALL. Read-only, so it also serves previews. `medals` (D121): the medals earned on that date, `[{discordUserId, medal, name, kind, value}]` (`value`: games won that day or the streak's days), ordered by each player's first win, multikill first; `[]` when none, `null` if the server could not compute them (logged). Boards and medals come from one repeatable-read snapshot. |
| `POST /recaps/{date}/claim {channelId}` | `claimed` with a token (new, or a **takeover** after the lease expired, with `firstClaimedAt` and `sendAttempted`); `busy` with the lease end; `done` with the final status and message ID |
| `POST /recaps/{date}/sending {channelId, claimToken}` | Moves to `sending` and renews the lease; 409 `claim_superseded`, `claim_expired` or `recap_finished` |
| `PUT /recaps/{date} {channelId, claimToken, status, messageId}` | `posted` needs a message ID and is accepted from **any** holder while open (it reports a real message); the same ID again is idempotent; a different one is 409 `recap_already_posted` and logged. `skipped_empty` and `missed` need the current token; `skipped_empty` is refused after a send began (`recap_send_attempted`). |
| `GET /recaps/{date}/state?channelId` | The stored row (for status and tests) |

**Claim guards** (409): the channel must be the registered `scores` channel (`recap_channel_not_scores`), not frozen (`recap_channel_frozen`), with `reactions_since` set (`recaps_not_enabled`); the date must be **New York yesterday** by the server clock and not before New York's date at `reactions_since` (`recap_date_not_allowed`). There are no historical or backlog recaps, and a day the bot was offline entirely is never recorded as `missed`.

**Guarantee:** best-effort at-most-once, never exactly-once across Discord and PostgreSQL. Memorycard's side (lease-bounded sends, a marker search that fails closed, a nonce, the transport guard) is in its `docs/discord-operations.md` §7 and §13. The owner's `status` lists unresolved (open, expired) recaps.

## 12. Privacy and visibility

**Decision D7.**

- **Identity:** players are keyed internally by Discord user ID, which never leaves internal endpoints.
- **Visibility (D83, superseding hidden-by-default for new participants):**
  - A new player row is hidden (`is_public` false) and undecided (`consent_updated_at` null).
  - **Automatic enrollment:** after a message from the scores channel commits with at least one confirmed result, the server makes an undecided author public under the `authorName` Memorycard sent (server nickname, else display name, else username), normalized, with " (2)" for a name already shown, and a generated, unique slug. It runs in its own transaction under an advisory identity lock, after the message's transaction, so it never changes the outcome; a failure leaves the player undecided until their next valid submission. The legacy channel, ordinary messages, error-only posts and rejected results never enroll.
  - It sets `consent_updated_at`, so it happens once: later names, edits, imports and reprocessing change nothing, and the owner's decisions (rename, hide, an opt-out recorded before the first post) and erasures always win. A pinned notice in the scores channel tells players their results appear publicly and how to opt out.
  - The owner changes visibility with a Memorycard CLI command that calls the internal API. Hiding takes effect everywhere at once, because statistics are computed on read and served with `no-store`. Posted recaps and screenshots can't be retracted.
  - Self-service opt-out through slash commands is **deferred**.
- **Two populations:**
  - **Discord recaps and internal statistics** include everyone who posts.
  - **Public statistics exclude non-public players completely**: their rows, and their effect on ranks, wins, margins, averages, participant counts, streaks and difficulty.
  - The reason: in a group of 5–6, an aggregate that includes a hidden player would leak their score.
  - So public win counts can differ from the recaps. The dashboard says "public players only".
- **Never public:** Discord IDs, channel or message identifiers, submission timestamps, parser versions, issues, source metadata.
- **Never stored:** message text or unrelated conversation.
- **Deletion tombstones (D22):** an authorized scores-channel deletion may leave a bare message ID with `observed_at` and `recorded_at`, even when it is unknown whether the message held a result.
  - Never content, author or conversation.
  - Historical reconciliation records deletions only of known stored messages, within authorized windows.
- **Erasure (D65, Milestone 4, V6):** an owner-controlled erasure, distinct from message deletion (D22) and from withdrawing consent (which hides but keeps the data). Procedure and limits: [`release-runbook.md`](release-runbook.md) §10.
  - **Deleted** in one transaction: the player's results (including any exclusion note), their messages, and those messages' failure records; the public name, slug and consent time are cleared.
  - **Kept, as the minimum to refuse re-ingestion:** the Discord ID and `erased_at`. Ingestion of any message by an erased author answers `ignored` and stores nothing (live posts, edits, imports, `reprocess`, `force`); `PUT /players` refuses the ID. Erasure and ingestion are serialized on the player's row.
  - **Persisted data reviewed for personal data (2026-12-04):** `game_messages` and `game_results` hold the author (deleted); `game_processing_failures` and `game_message_deletions` hold message and channel IDs only, no author (kept); `game_recaps` holds dates, statuses and the posted recap's message ID, no player data; `game_channels` holds configuration only. Memorycard keeps no database; its private dry-run reports hold display names (unless anonymized), parsed results and message links, its import summaries hold Discord IDs, and both are deleted at erasure (runbook §11). Logs hold IDs and codes only; the erasure itself logs the internal row ID and counts.
  - **Not reachable:** the player's own Discord messages and the bot's reactions on them, posted recaps, screenshots and others' copies, and backups until they expire (14 days). After a restore, erasures are re-applied from the owner's register before the site or the bot runs.
  - `import verify` leaves erased authors out of the dry run's counts (summary version 2 carries per-author counts) and prints only how many.
- **Logs:** IDs and codes only at INFO; never content and never tokens.
- **Repositories:**
  - This repository uses synthetic fixtures only.
  - The private repository may contain anonymized result examples: no usernames, IDs, conversation or credentials.
  - Reports and real data are never committed to either.
- **Authorization:** the group's authorization was confirmed on 2026-12-02, before the legacy channel was first accessed. Any further access needs separate approval. Public names and visibility are confirmed before identifiable results are published.

## 13. Statistics and competition rules

These are computed over `counted_game_results` for the chosen population (D8, D10); as built, SQL selects and filters, and a Java calculator computes (§13.1, D29).

- **Ranking value:**
  - MapTap and GeoHistory: `score`, higher is better.
  - Tradle: `attempts` if solved, otherwise `max_attempts + 1` (7), lower is better.
  - This is computed at read time by Phase 4b's queries; it is not stored and not part of V4's views. Changing the failure penalty therefore needs no data migration.
- **Rank:** standard competition ranking, so ties share a rank and the next is skipped (1, 1, 3). All Tradle failures tie for last.
- **Competitive puzzle:** at least 2 participants and at least one eligible winner.
  - A Tradle where everyone failed has **no winner** and is not competitive.
  - A puzzle with one participant shows a result but no win.
- **Winners:** every rank-1 entry on a competitive puzzle, provided it solved the puzzle (Tradle). Each tied winner gets a win.
- **Win %:** wins ÷ competitive puzzles the player took part in. A missed puzzle never counts against a player. Solo results and puzzles nobody solved are in neither count; a tied first place is a full win for each tied player. No win % (null) without a competitive puzzle.
- **Leaderboard ranking (D125):** eligible players are ranked by one of two methods, chosen per request. **Win Rate** (the website's default): the highest win %, then the best average (Tradle: fewest guesses). **Average:** the best average, then the highest win %. Values are compared exactly, never rounded (`sum / played` and `wins / competitive played` by cross-multiplication); a player without a win % comes after every player with one, 0% included. Players equal on both share a rank (1, 1, 3). Eligibility is the same for both. Daily boards, winners, margins, personal-best placings and medals are unaffected.
- **Winning margin:**
  - The winner's value minus the best value from a player who did not tie for first (0 if first place is tied).
  - For Tradle, the difference in guesses, with X counted as 7.
- **Group statistics for a board:**
  - average and median score;
  - for Tradle, the solve rate, the mean guesses of solvers, and the failure-adjusted mean.
- **A missing result is not a failure.** Only submitted results exist, and a missing result never counts as a zero or a loss.
- **Per-player figures over a puzzle-date range:**
  - games played;
  - average (Tradle: failure-adjusted average);
  - personal best (Tradle: fewest guesses, with a count);
  - wins and win %;
  - recent form: the mean of the last 10 results compared with the player's overall mean.
- **Participation streak:** consecutive puzzles with a counted result (consecutive dates, or consecutive Tradle numbers). The current streak survives while the last puzzle played is today's or yesterday's in America/New_York.
- **MapTap:**
  - average per round (1–5);
  - perfect rounds (round score = 100, never inferred from the emoji);
  - weighted points lost per round;
  - a round heatmap.
- **GeoHistory:** symbol distribution, overall and by round. No numeric round values are invented.
- **Tradle:**
  - solve %;
  - average guesses when solved;
  - failure-adjusted average;
  - the 1–6 and X distribution;
  - first-guess solves;
  - failures;
  - a solve streak over consecutive numbers, broken by a missed puzzle *or* a failure.
- **Leaderboard eligibility (amendment A4):**
  - `minPlayed = ceil(percent × available)`, where `available` = distinct puzzles in the range with at least one public result. 35% by default, set by the API's environment (D39, D84); there is no separate minimum number of games.
  - Ineligible players stay visible, marked, with the rule explained.
  - Daily boards are never affected.
  - The rule was set on real data on 2026-12-03 (D39) and can be changed without code changes.
- **Medals (D120, D121, D122):** computed by `Medals` from the boards' winners, by puzzle date, counting only wins from `Medals.ELIGIBLE_FROM` (2026-12-08, America/New_York): no streak reaches back past it, and a recap before it has an empty `medals` list. All other statistics still use all history.
  - **Multikill:** 2, 3, or 4 or more different games won on one day (Double Kill, Triple Kill, Overkill); the highest only.
  - **Killing spree:** consecutive puzzle dates with at least one win; several wins on a day count once, and a day without a win ends it. Awarded only on the day the streak reaches exactly 3, 5, 7, 10, 15 or 20 (Killing Spree, Killing Frenzy, Running Riot, Rampage, Untouchable, Invincible; D123, lowered from 5–30), so a 40-day streak has earned each once: the streak goes on past Invincible without resetting or earning more.
  - Both kinds can be earned on one day. Lifetime counts are the number of awards of each medal. The recap reads population ALL, the website PUBLIC (D7).
- **Difficulty (MVP):** group average or solve rate for puzzles with at least 3 participants. A player-normalized difficulty is **deferred**.
- **Corrections:** everything is recomputed on read, so late submissions, edits, deletions and exclusions show up everywhere at once. Recaps already posted remain snapshots.

### 13.1 As built (Milestone 2, 2026-12-03)

- **Where:** a pure, database-free `StatsCalculator` over the population-filtered counted rows (D29); SQL keeps the selection and the population filter. Recaps and the public API share it.
- **Tradle with any limit (1–9):** the ranking value is attempts if solved, else that result's `max_attempts + 1` (7 for X/6). Solved entries rank before failures, and every failure ties for last. The distribution is keyed `1` to the largest maximum seen, then `X`.
- **Determinism:** averages, medians and percentages are `BigDecimal` rounded half up to one decimal; eligible players are ranked by the requested method on the exact values (D125; before it, by the rounded average); ties are ordered by public name and slug (PUBLIC) or internal player ID (ALL); every list has an explicit order.
- **Today:** a `Clock` bean (system UTC) and America/New_York. A streak is current while its last puzzle date is on or after New York yesterday. The same zone is returned to Memorycard (`reportingZone`), which refuses to schedule recaps in another.
- **Constants** (one place, `StatsCalculator`): form over the last 10 results, rolling window 7, difficulty from 3 participants, 5 hardest and easiest puzzles, MapTap weights ×1 ×1 ×2 ×3 ×3.
- **Eligibility** (D39, D84): `GAMES_LEADERBOARD_MIN_PERCENT` (default 35), validated at startup by `LeaderboardEligibility` and applied only in `StatsCalculator`; the removed `GAMES_LEADERBOARD_MIN_PLAYED` stops the API if set. Every leaderboard response carries the rule it used (`rule: {fraction}`) and `minPlayed`. Ranked players come first; ineligible ones follow, unranked (`rank` null, `eligible` false), by games played.
- **Not built:** the round heatmap (a dashboard view of `/rounds`) and player-normalized difficulty (deferred).

## 14. MVP

**Bot:**
- live ingestion with edits and deletes;
- reactions;
- catch-up, reconciliation and reprocess;
- the historical import;
- daily recaps;
- owner CLI commands for players and status.

**Dashboard (`/memorycard`):**
- **Daily view:**
  - a puzzle-date picker and game tabs;
  - a ranked board with winners, margin, and group average or solve rate;
  - the MapTap round heatmap (players × rounds);
  - GeoHistory symbol rows;
  - Tradle grids.
- **Leaderboards** for 7 days, 30 days, all time, or a custom range, with eligibility.
- **History:**
  - score lines with rolling averages;
  - Tradle's guess distribution;
  - MapTap per-round averages;
  - GeoHistory symbol distribution;
  - hardest and easiest puzzles.
- Explicit loading, empty and error states, and a "public players only" note.

**Deferred:**
- player profile pages;
- head-to-head records;
- combined multi-game scores;
- weekly or monthly championships;
- normalized difficulty;
- achievements;
- recap editing;
- self-service consent;
- embeds;
- threads;
- additional games.

### 14.1 As built (Milestone 3, 2026-12-04; awaiting the owner's visual review)

Branch `memorycard-m3-dashboard`. Decisions D40–D46. The page follows the owner's mockup and logo: cream paper with charcoal panels, bevelled corners, condensed italic headings, dense tables and flat colour (no gradients).

**Routes** (one lazy-loaded route; every view keeps its state in the URL, so links and Back work):

| Route | View |
| --- | --- |
| `/memorycard?date=YYYY-MM-DD` | **Overview** (recap links land here and stay on their date; no `date` follows New York today, rolling over at midnight, D56) |
| `/memorycard/leaderboards?range=7d\|30d\|all\|custom&from&to&{game}Sort&game` | **Leaderboards** (all three games; `game` scrolls to its table) |
| `/memorycard/players`, `/memorycard/players/{slug}?game` | **Players**: directory, then a profile |
| `/memorycard/analysis?game&range…` | **Analysis** |

Invalid values fall back to defaults and are never sent to the API. A custom range is checked before fetching (from ≤ to, at most 366 days).

- **Overview:** a date stepper (with a native date input), the daily winners (since D88 the page's lead: a "Daily winners" heading with the date controls on its row, then one card per game with the winner and the winning result, since D91 a centred showcase with a trophy in the game's colour, set well apart from the masthead and the panels; ties say "tied"; nobody wins a solo puzzle or a Tradle everyone failed), and the daily scoreboard: one row per player (ordered by average daily rank since D85; the average orders rows only and is never shown), a column per game, **no total**, each game ranked on its own (`#rank`), and winners marked with a trophy and screen-reader text. A row expands to that day's MapTap rounds, GeoHistory symbols and Tradle grid. Below the scoreboard is the day's MapTap round heatmap; beside them are a leaderboard snapshot (game, 7d/30d/all ending today, eligible players only) and streaks "as of today". Below are performance over the 30 days ending on the selected date (the group's daily average; **all games** by default, MapTap and GeoHistory on the left score axis and Tradle on an inverted right guesses axis, or one game with its easiest and hardest puzzles; missing days are gaps), then GeoHistory tiers and symbols and the Tradle guess distribution (in percent of results; a count of players since D85) for the selected day, with its participation (decision D50; the Analysis view keeps the period distributions). Each Overview panel names its period in its footer (decision D47); the logo is a centred masthead above a primary navigation bar (since D91 the navigation comes first, under the site's, then the logo; since D127 the site's navigation is not shown on Memorycard: a small "← jakemarten.dev" link, then the view navigation, sticky at the top of the viewport, then the logo, and the same link in a footer; since D128 phones have a quieter single row of tabs, a smaller logo, plain cream section headings and a flat date bar, and since D129 the phone Overview's first screen is the Daily winners, closed by a "Daily results" pointer; D130, an experiment, grew the cards with the screen's height; since D131 the three winners share one chamfered panel with the Medal Chest's gold gradient and the pointer fades over the first 60 px of scroll; since D132 the panel holds three stacked, centred CRT screens; since D133 those only where the first screen fits them, with D128's compact cards otherwise, and phones leave out the games line under the logo; since D134 the phones' masthead subtitle is cream, the Daily winners heading sits centred at the top of the stacked panel (or centred in the compact heading row), and the phones' section headings are centred), the scoreboard's group figures sit directly under the game headings (above them since D85; at the foot of the table, under the players, since D91), and panels are two-tone (near-black banner, blue-charcoal body; decision D48). Since D49 the order is date and winners, the day's scoreboard and heatmap, the day's GeoHistory and Tradle breakdowns, then performance; the scoreboard's group row is a set of per-game summary cards. Since D50 the scoreboard and leaderboard share a grid row, as do the heatmap and streaks, and Tradle's headline figures sit in a reusable statistics strip under its histogram. Since D51 the source (and phone) order is daily first: scoreboard, heatmap, GeoHistory, Tradle, performance, then the leaderboard and streaks; their game selectors name only the chosen game. Since D52 the GeoHistory panel is a round heatmap of the day's recorded symbols (coloured by tier), the daily panels' footers carry only the date (and Tradle's player count), and performance has a 10D/30D selector (10 days by default on phones). Since D54 the logo plays the owner's intro animation, since D55 on every visit (a load, a refresh or a return from another page; never on view, filter or theme changes; static for reduced motion). Since D90 the intro instead plays in a full-screen night boot splash, once per browser tab (skipped for reduced motion), fading out onto the dashboard, and the masthead logo is always static. Since D53 GeoHistory's circle symbols are flat discs and the performance footer is just its period and "Group average per day". Since D56 the Overview without a date follows New York today (a live marker; an empty day says results appear as players post them; rolls over at midnight) (since D143 it follows the latest day with results instead: today once it has one, otherwise the most recent earlier day, and the pinned date's button reads "Latest results"), an explicit or recap date stays pinned with a "Back to today" (or "Follow today") button, and a day that is today or later refreshes in the background about once a minute while the tab is visible. **Since D92** the Overview is two sections. *Daily results* has one results card per game (its title banner in the game's colour; a centred winner showcase with a trophy, the winner(s) linked to their profiles and the winning result; the other players' standings in daily rank order; the group's figures at the foot), each over its breakdown (the MapTap and GeoHistory round heatmaps, the Tradle guesses): three columns from 1,280 px, the pairs side by side from 768 px, game by game on phones. Below 1,280 px the compact Daily winners strip (with the date controls) comes first. *Historical stats* holds the leaderboard snapshot, streaks and recent performance (three columns from 1,280 px). The separate winners strip on desktop and the combined daily scoreboard are gone. **Since D93** each game's results and breakdown are one card (the game's name as its only title; showcase, group figures, Tradle's standings, then the round heatmap or Tradle guesses under a small label; the date once, in the footer), placed side by side within the card from 44 rem; MapTap and GeoHistory list their players once, in the heatmap. Since D107 each Daily results card's group statistics sit in one inset scoreboard panel under the cabinet (labels with icons above larger figures), and Tradle's guesses chart is in a matching inset panel with its heading inside and the data-table toggle under it. Historical stats puts Recent performance on the left two-thirds from 1,280 px with the leaderboard and streaks stacked beside it, under a smaller heading (on phones, since D105, the leaderboard and streaks come first and Recent performance last). The masthead has a larger logo, more room under the navigation and no helper line. **Since D94** the game colours are MapTap green, GeoHistory blue and Tradle red, with gold kept for the site's general accent; at night the date stepper's arrows share the date bar's charcoal, with yellow chevrons. **Since D95** the view navigation is about 20% smaller on desktop and about 40% shorter on phones (the same 2 × 2 grid), and at night the theme toggle is charcoal with a gold sun and label. **Since D96** the Daily results cards are stacked full width at every size (results beside the breakdown from 768 px, the layout that had been the tablet one), the compact Daily winners strip with the date controls leads at every width, and at night Back to today, the chosen timeframes and the chosen "All games" are charcoal with gold lettering. **Since D103** the Daily winners are featured achievement cards: three equal columns (compact rows on phones), each with the game on a slanted chip in its colour, a trophy-and-laurel emblem, the winner(s) large and linked, the winning result larger with a small unit, and a context line (winning margin or tie, player count, "Only player"); the date controls are a step quieter, and the section is set further apart from the masthead and Daily results. **Since D104** the results sit on the owner's pixel-art arcade artwork (`ArcadeCabinet`, geometry in `lib/memorycard/arcade.ts`): each Daily results showcase is the full game-coloured cabinet (the whole artwork with its base, uncropped) with "High score", the winner(s) and the result in a pixel face on its dark screen (longer names under it); the Daily winners show the neutral screen-only display from 640 px and, on phones, the owner's mockup row (trophy and laurels, the game chip and context, and the compact cabinet from the card's top edge to its bottom edge); since D106 their trophy is the owner's gold pixel-art trophy: in place of the laurel emblem on phones, and from 640 px inside the screen (the owner's mockup: the names over a thin divider, then the trophy on the left and the result and unit on the right; wins only); since D108 the winners always appear in the same place whatever their length: under the game chip on phones (the compact cabinet's screen showing only the result and its unit), and from 640 px inside the neutral screen above the divider, long names and ties wrapping and stepping down; since D109 the names lead, in gold and larger than the result (now cream), with a smaller trophy on desktop, and on phones no context line, the names much larger. **Since D110** the Historical stats Leaderboard and Streaks panels are restrained and data-first: a full-width three-segment game selector naming every game, text timeframes (gold and underlined when chosen), one surface with hairline rules, column headings, plain rank numbers with first place in gold on a faint tint, right-aligned figures, and no period footer or Full leaderboard link. **Since D111** Historical stats is simpler: thin chamfered outlines without the hard shadow or header band, sentence-case upright titles, Recent performance full width above the Leaderboard and Streaks (side by side from 768 px), its chart quieter (fitted score axes, fine grid, a one-line caption) with flat Easiest and Hardest puzzle tiles under it, and All games as three compact stacked charts on the same days (each game on its own scale with its easiest and hardest beside it); small medals return to the Leaderboard, and Streaks shows only Player, Current and Best.
- **Leaderboards:** the backend's ranks and eligibility. Sorting only reorders rows; the rank stays visible. Unranked players are listed separately under a sentence built from the response's `rule` and `minPlayed`, never hard-coded. Since D56 the view stacks MapTap, GeoHistory and Tradle tables under one shared timeframe selector (no game selector), each sorted on its own; the top three ranks get gold, silver and bronze medals (ties share a medal), first place a yellow row, form a green or red arrow in the game's scoring direction, and unranked players a secondary section in the same columns. The footer carries the period and the eligibility sentence. Since D57 the rank and player columns share one width across the tables on desktop, and an "About these columns" list explains the period-based and current figures. Since D115 the tables have a neutral dark head row (the panel's banner names the game), hairline rows, right-aligned figures and first place on a faint gold tint with the name in gold (as on the Overview's Leaderboard, D110); the medals stay, unranked players sit under a quiet "Not yet ranked" heading, and the timeframe selector has no label.
- **Players:** a directory (E1), then a profile with a player picker and game tabs:
  - three all-time cards from the all-time leaderboard entries (since D86, compacted in D87: the average and rank side by side, one row of best, wins and recent form or Tradle's fewest guesses, wins and solve rate, participation against the ranking threshold, then streaks; since D103 stacked full width and horizontal from 42 rem, without the best, which moved to Personal bests);
  - since D103, personal bests above them: three featured cards (MapTap and GeoHistory highest score, Tradle fewest guesses) from the player's all-time records, dated and linked to that day's Overview, with how often the best was reached; since D104 each record is on an arcade cabinet's screen (the full cabinet from 640 px, the phone row of the Daily winners on phones), without the player's name; since D105 the full cabinet's screen is a high-score display (the game's name, "High score" or Tradle's "Best solve", the figure and its unit), with no chip above or label below;
  - a 365-day history with a 7-result rolling average;
  - records (E4, ranked against the public field; since D87 the leading record of each list in a shaded box with a trophy, the rest in compact alternating rows, as on Analysis);
  - participation and performance calendars (GitHub-style, Sunday-first weeks);
  - MapTap round averages (E2/E3), the GeoHistory round breakdown (E2; tier shares per round since D60) or the Tradle distribution.

  Since D58 the directory is a grid of player cards (1, 2, then 3 columns; each a single link with the name, total puzzles played, each game's count and the last day played), and a profile has a back link, a large name, the three all-time cards (averages emphasised; static summaries since D60), then a "Game breakdown" bar of three game tabs (centred, and set apart from the cards since D59) above the selected game's panels. Periods are in panel footers; the calendars have month and weekday labels and hatch the days before the earliest public result ("Before earliest result"; since D64 nothing claims when collection began, and days without a result read "No result"). Since D60 the "Game breakdown" bar is the only game switch; Records use shared fixed columns (figure and unit, date, rank or count) that line up across both lists down to 320 px; and the GeoHistory panel is a round breakdown of each tier's share per round (no round scores are inferred), tinted in the tier's heatmap colour, beside "MapTap round averages".
- **Analysis:** per game and period: MapTap weighted loss by round, round averages and perfect rounds, and players × rounds (average, perfect or weighted loss); GeoHistory tiers overall and per round; Tradle's distribution, solve rate and average guesses; a puzzle table (participants, group average or solve rate and average guesses, winners, hardest and easiest) whose rows expand to that puzzle's board; and records. Since D61 a centred game bar (shared with Players) and the Leaderboards' timeframe selector drive the view, panels name their period in footers, and the panels are arranged per game: MapTap has Records and Players by round, then game history and points lost. GeoHistory has Records and round performance (a 100% tier bar per round), then game history and overall round performance. Tradle has its distribution, then game history and Records. Each game history shows 10 puzzles at a time, with "Show more" and expandable boards. Since D62 MapTap and GeoHistory put Players by round (wide; GeoHistory's shows each player's tier mix per round as small 100% bars) and Records (top three of each list) on top, with game history and the round analysis (points lost; round performance) below. Overall round performance is no longer on the page. Game history shows 7 puzzles at a time. Since D63 Tradle has Guess distribution and Guesses by player (each public player's guess distribution as a 100% bar, from the leaderboard's per-player distributions), then Records and game history (wider). On phones, game history is the last panel for every game.
- **Scope tags** on every panel say what a figure covers: the selected **day**, a **period** (with its dates), **all time**, or **as of today**.
- **Scales:** each game keeps its own (MapTap and GeoHistory 0–1,000 with MapTap rounds 0–100; Tradle `a/max` or `X/max`, fewer is better). No chart puts two games on one axis, and nothing is summed across games. The heat colours mean only "round score out of 100"; counts and losses are printed plainly.
- **States:** every panel has its own loading skeleton, empty text and error with retry; a day without one game's board shows the others.
- **Daily winners on phones (D117; D132; D133):** two layouts, chosen by height (D133): where the section fits the small viewport stacked, the stacked screens; otherwise the compact cards described at the end of this item. Stacked (D132), each game is the owner's wide CRT screen alone (88% of the panel's width since D133, centred in the shared panel; no trophy column, chip or card), holding, stacked and centred: the game's name and icon in the pixel face in the game's colour, the winners in phosphor green (#91ED66), a short divider, the result with its unit beside a small gold pixel trophy (wins only), and the context line ("Won by 74 points · 3 players", "Tied · 3 players"). Compact (D117 to D131, and the fallback since D133), each card is the gold trophy, then the screen with the game's chip, the winners and the result past a thin divider, and no context line. The screen is a fixed-scale nine-slice of `screen-only-wide.png` (corners unscaled, one scanline period repeated as it grows, edges and centre stretched only horizontally), as tall as its content in whole scanline periods. Desktop keeps the three neutral screens, the names now phosphor green. The view navigation sat under the logo and tagline from D117 to D127, which moved it back above the logo, sticky.
- **Tinted game banners (D118, D119):** the Daily results panels, the Leaderboards tables and the profiles' All-time summary cards keep the neutral banner with its accent bar and icon, over a soft wash of the game's colour that fades from the accent bar to clear at the right (24%, then 9% at 65%); the panel bodies and table headings stay neutral, and the Analysis and profile round panels' banners stay plain.
- **Leaderboards columns (D119):** rank, player, average (Tradle: average guesses), win %, played, best, wins, form, streak, longest; Tradle then adds solve %, fails, first-guess solves and solve streak. The order is presentation only and never changes with the ranking method (D125).
- **Ranking method (D125):** one "Rank by" selector (Win Rate, Average) on the Leaderboards page, right of the timeframe (under it on narrow screens), in the timeframe's segments. The choice is kept in `localStorage` (`memorycard.ranking`; Win Rate without one) and applies to all three tables, the Overview's Leaderboard (whose figure becomes the ranking metric, and which since D126 has its own Win Rate / Average text options left of 7D / 30D / All, the same preference) and the profiles' all-time ranks ("Rank by win rate"), each keeping its own period. Every leaderboard request names the method; the tables emphasise the method the response reports (its heading gold, its figures bold). The footer states only the qualification rule (D126); the column guide's first entry, Rank, gives the method and its tiebreaker. Column sorting still never changes a rank; the rank column restores the official order.
- **MapTap heat palette (D134):** the round-score cells run from muted red to green, #663B45 (under 60), #493B46 (60–74), #303D45 (75–84), #28594E (85–94) to #20795D (95+; the reference's #238566 darkened for 4.5:1), with cream figures; GeoHistory's tier cells keep their own D114 colours.
- **Visual style (D113–D116):** the artwork (logo, cabinets, screens, trophies) and the game colours carry the personality; the interface is quiet. Panels have a one-pixel chamfered outline (#34434d) on #14212b with a soft lift and no hard shadow; raised surfaces are #192b37. Game panels have a dark neutral banner with a 3 px accent bar and icon in the game's colour and the name in the display face; other panel titles are upright sentence case. Tables have small muted upright headings and hairline rows. Heatmaps and Tradle's guess scale are muted semantic colours with cream figures, neighbouring steps kept distinct. Group figures and statistics strips put each figure over a small muted label. Controls are flat with small radii; angles stay on the primary navigation (in the panels' one-pixel outline, no hard shadow, D116) and the featured cards' chips. The game bar on Analysis and profiles is a row of flat segments like the Historical stats selectors, the chosen game in its colour (D116). The Daily winners and Personal bests cards stay the most expressive (coloured top bar, tint, chamfer, a short soft shadow). Player names are semibold, underlined on hover and focus.
- **Theme:** one, dark (the former Night; D112 retired Paper and its toggle). A small script in `index.html` marks `<html>` on `/memorycard` paths (`data-mc`) before the lazily loaded dashboard arrives, so the page behind it is the dashboard's colour from the first frame; the dashboard keeps the mark and removes it when left, so other pages are unaffected (D88). The tokens are scoped to `.mc-root`.
- **Accessibility:** keyboard-operable tabs, segmented controls (`aria-pressed`), sortable headers (`aria-sort`), expandable rows (`aria-expanded`); a visible focus ring; every chart has a text summary and a "Show data table" alternative; tables have captions and scoped headers; animations stop under `prefers-reduced-motion`; the text and background pairs were checked against WCAG AA (4.5:1), and game colours other than MapTap's darker green are used only for fills and lines.
- **Responsive:** checked at 1920, 1440, 768, 390 and 320 px (content up to 1,840 px wide). Below 640 px the scoreboard keeps all three games in view with icon-only headers (names stay for screen readers) and no per-cell rank; wide tables scroll inside their panel with a sticky player column.
- **Development preview** (D42): `npm run dev`, then `/memorycard?preview=1` (or `empty`, `error`, `slow`, `partial`; `?preview=0` exits). It answers from fixtures recorded from the real API on a synthetic league; since D53 `?preview=1` shows no banner (so it looks as in production), while the forced test states keep theirs. Production builds contain neither the fixtures nor the preview fetcher, and `scripts/check-memorycard-build.mjs` fails a build that does.
- **Not built:** multi-player chart overlays and a player palette (D46), head-to-head, awards, annual summaries, normalized difficulty.

## 15. Testing

| Layer | Where | Covers |
| --- | --- | --- |
| Parsers, segmentation, year inference | Memorycard, pytest | Every anonymized example and synthetic variant: commentary, mid-line headers, missing URLs, whitespace, FE0F, unsupported games, casual mentions, malformed grids and scores, several puzzles of one game; Berlin, Denver and New York posts around midnight and Dec 31 / Jan 1; Feb 29; the late window |
| Bot logic | Memorycard, pytest with fake API and fake Discord | Confirmed-set reactions (including removal and restore after a corrupt edit), other users' reactions preserved, reaction failure without a re-send, duplicates, stale and out-of-order edits, delete then upsert, checkpoint blocking, catch-up, no reactions on history, recap claim and crash recovery, DST scheduling |
| Contract | Shared synthetic JSON fixtures | Request and response shapes agree on both sides |
| Backend web | `@WebMvcTest` | Token filter (401/404), validation (400/413), no Discord IDs in public JSON |
| Backend data | Testcontainers PostgreSQL (decision 8) | R1–R8 and A1–A2, every statistics definition (ties, Tradle where everyone failed, n < 2, eligibility, streaks), population filtering, recap states, the derived Tradle date |
| Integration | `scripts/smoke-local.sh` (extended) | `/api/internal/*` returns 404 through Caddy; public game endpoints are free of IDs; existing checks unchanged |
| Frontend | `npm test`, `capture-screenshots.mjs` (also `MEMORYCARD_PREVIEW=1`), `check-memorycard-build.mjs` | Ranges and timezones, URL state, formatting, transforms against the recorded fixtures (ties, solo, empty and partial days, failed Tradles); the fixtures cover every request of normal navigation; existing pages unchanged; no preview data in `dist` |
| Preview fixtures | `MemorycardPreviewFixturesTest` (Testcontainers) | Regenerates every recorded response from the synthetic league and fails if `fixtures.json` drifts: a contract check between the API and the dashboard |
| Discord drills | Private test server, development app | Post, edit, delete, bulk delete, several games, X/6, corrupt edit and fix, offline edits and deletes, kill during a batch, recap restart |

## 16. Local development

- **Website stack:** the existing `docker compose up -d` and Vite.
- **Memorycard on the host** (`uv run memorycard …`) calls the API directly through a **dev-only** loopback port binding for `site_api`. That binding is a Phase 4a change to `docker-compose.override.yml`. The Caddy path stays blocked, so the block is exercised locally too.
- **Memorycard as a container:** its own Compose file joins the website network as an external network (`personalwebsite_default` locally, `app_default` on the Pi), which matches production.
- **Secrets:** each repository's `.env` holds them, and the two use the same `MEMORYCARD_INGEST_TOKEN` value. Only `.env.example` placeholders are committed.

## 17. Adding a game

1. A parser module in Memorycard with its header, its `reaction_emoji`, and anonymized fixtures.
2. A Flyway migration that inserts a `games` row (kind, metric, direction, bounds).
3. A Spring validator for its `details`.
4. Optionally, a dashboard view. Generic boards and leaderboards work from the common columns.

No changes to the core message processing, tables or endpoints.
- A **standalone challenge** uses `puzzle_kind = 'challenge'` and appears in leaderboards and history but not on daily boards.
- **Secondary metrics** go in `details`.
