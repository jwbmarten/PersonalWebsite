-- V4: Memorycard games schema (Phase 4a.1; decisions D21-D24 in docs/decisions.md).
--
-- Additive only. The only rows inserted are the three game catalog entries: no players,
-- channels, messages or results. Message content, display names and commentary are never
-- stored (D4). Flyway applies this whole file in one transaction.
--
-- Conventions:
--   * Discord IDs are positive BIGINTs; instants are TIMESTAMPTZ; puzzle dates are DATE.
--   * Constraints are named so that violations (and tests) say which rule failed.
--   * A CHECK passes when its expression is NULL, so every comparison on a nullable column
--     sits next to an explicit IS [NOT] NULL test, unless NULL is meant to be "unconstrained".
--   * updated_at is maintained by the application's explicit SQL; there are no triggers.

-- Game catalog ----------------------------------------------------------------------------

CREATE TABLE games (
    slug             TEXT    PRIMARY KEY,
    display_name     TEXT    NOT NULL,
    puzzle_kind      TEXT    NOT NULL,
    primary_metric   TEXT    NOT NULL,
    higher_is_better BOOLEAN NOT NULL,
    max_score        INTEGER,               -- nominal (display only); never constrains results
    max_attempts     INTEGER,               -- nominal (display only); never constrains results
    puzzle_epoch     DATE,                  -- number games: the date of puzzle #1
    epoch_status     TEXT,
    details_version  INTEGER NOT NULL DEFAULT 1,
    sort_order       INTEGER NOT NULL,
    active           BOOLEAN NOT NULL DEFAULT true,
    CONSTRAINT games_slug_format     CHECK (slug ~ '^[a-z][a-z0-9_]{0,31}$'),
    CONSTRAINT games_puzzle_kind     CHECK (puzzle_kind IN ('date', 'number', 'challenge')),
    CONSTRAINT games_primary_metric  CHECK (primary_metric IN ('score', 'attempts')),
    CONSTRAINT games_max_score       CHECK (max_score > 0),
    CONSTRAINT games_max_attempts    CHECK (max_attempts > 0),
    CONSTRAINT games_epoch_status    CHECK (epoch_status IN ('assumed', 'observed', 'confirmed')),
    CONSTRAINT games_epoch_pair      CHECK ((puzzle_epoch IS NULL) = (epoch_status IS NULL)),
    CONSTRAINT games_epoch_kind      CHECK (puzzle_epoch IS NULL OR puzzle_kind = 'number'),
    CONSTRAINT games_details_version CHECK (details_version > 0),
    -- Target of game_results' composite foreign key (game, puzzle_kind).
    CONSTRAINT games_slug_kind_key   UNIQUE (slug, puzzle_kind)
);

-- Players ---------------------------------------------------------------------------------
-- Hidden by default. Public display needs an approved name, a unique slug and the time
-- consent was recorded (D7, D20).

CREATE TABLE game_players (
    id                 BIGINT  GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    discord_user_id    BIGINT  NOT NULL,
    is_public          BOOLEAN NOT NULL DEFAULT false,
    public_name        TEXT,
    public_slug        TEXT,
    consent_updated_at TIMESTAMPTZ,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT game_players_discord_user_id_key      UNIQUE (discord_user_id),
    CONSTRAINT game_players_public_slug_key          UNIQUE (public_slug),  -- NULLs never clash
    CONSTRAINT game_players_discord_user_id_positive CHECK (discord_user_id > 0),
    -- Trimmed and 1-40 characters. The whitespace set is explicit (ASCII whitespace and the
    -- no-break space) because \s would depend on the database locale.
    CONSTRAINT game_players_public_name_format       CHECK (public_name !~ '^[ \t\n\r\f\v ]|[ \t\n\r\f\v ]$'
                                                            AND char_length(public_name) BETWEEN 1 AND 40),
    CONSTRAINT game_players_public_slug_format       CHECK (public_slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'
                                                            AND char_length(public_slug) <= 40),
    CONSTRAINT game_players_public_requires_consent  CHECK (NOT is_public
                                                            OR (public_name IS NOT NULL
                                                                AND public_slug IS NOT NULL
                                                                AND consent_updated_at IS NOT NULL))
);

-- Channels --------------------------------------------------------------------------------
-- role is Memorycard's role name, never the Discord channel's name.

CREATE TABLE game_channels (
    discord_channel_id    BIGINT PRIMARY KEY,
    role                  TEXT   NOT NULL,
    window_start          TIMESTAMPTZ,      -- inclusive; NULL means open
    window_end            TIMESTAMPTZ,      -- exclusive; NULL means open
    reactions_since       TIMESTAMPTZ,
    checkpoint_message_id BIGINT,
    frozen_at             TIMESTAMPTZ,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT game_channels_id_positive         CHECK (discord_channel_id > 0),
    CONSTRAINT game_channels_role                CHECK (role IN ('legacy', 'scores')),
    CONSTRAINT game_channels_window_order        CHECK (window_end > window_start),
    CONSTRAINT game_channels_checkpoint_positive CHECK (checkpoint_message_id > 0)
);

-- Messages --------------------------------------------------------------------------------
-- One row per Discord message that held a game header. Never its content.
-- parse_issues is [{game, position, severity, reason}] with reason codes only (D23).

CREATE TABLE game_messages (
    discord_message_id BIGINT PRIMARY KEY,
    discord_channel_id BIGINT NOT NULL REFERENCES game_channels (discord_channel_id),
    player_id          BIGINT NOT NULL REFERENCES game_players (id),
    posted_at          TIMESTAMPTZ NOT NULL,
    edited_at          TIMESTAMPTZ,
    revision_at        TIMESTAMPTZ NOT NULL GENERATED ALWAYS AS (coalesce(edited_at, posted_at)) STORED,
    parse_issues       JSONB  NOT NULL DEFAULT '[]',
    parser_set_version TEXT   NOT NULL,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT game_messages_id_positive         CHECK (discord_message_id > 0),
    CONSTRAINT game_messages_edited_after_posted CHECK (edited_at >= posted_at),
    CONSTRAINT game_messages_parse_issues        CHECK (jsonb_typeof(parse_issues) = 'array'
                                                        AND octet_length(parse_issues::text) <= 65536),
    CONSTRAINT game_messages_parser_set_version  CHECK (char_length(parser_set_version) BETWEEN 1 AND 64),
    -- Target of game_results' composite foreign key (message, player).
    CONSTRAINT game_messages_id_player_key       UNIQUE (discord_message_id, player_id)
);

CREATE INDEX game_messages_channel_message_idx ON game_messages (discord_channel_id, discord_message_id);

-- Deletion tombstones (D22) ---------------------------------------------------------------
-- Permanent. No foreign key, so a deletion may be recorded before (or without) the message.

CREATE TABLE game_message_deletions (
    discord_message_id BIGINT PRIMARY KEY,
    observed_at        TIMESTAMPTZ NOT NULL,   -- when Memorycard saw the deletion
    recorded_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT game_message_deletions_id_positive CHECK (discord_message_id > 0)
);

-- Results ---------------------------------------------------------------------------------
-- One message's contribution to one (game, puzzle). A result is active when it is not
-- removed, not excluded and its message has no tombstone. retained_at marks an active
-- result kept from an earlier revision only because its game has an error issue in the
-- current one (R3, R4, D24); a result refreshed by the current revision has it NULL.
-- position is the block position from the last successful parse of this result.

CREATE TABLE game_results (
    id                 BIGINT  GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    discord_message_id BIGINT  NOT NULL,
    player_id          BIGINT  NOT NULL,
    game               TEXT    NOT NULL,
    puzzle_kind        TEXT    NOT NULL,
    puzzle_key         TEXT    NOT NULL,
    puzzle_date        DATE,                -- date games only; Tradle's is derived at read time
    puzzle_number      INTEGER,             -- number games only
    position           INTEGER NOT NULL,
    score              INTEGER,
    max_score          INTEGER,
    solved             BOOLEAN,
    attempts           INTEGER,
    max_attempts       INTEGER,
    details            JSONB   NOT NULL,
    parser_version     TEXT    NOT NULL,
    retained_at        TIMESTAMPTZ,
    removed_at         TIMESTAMPTZ,
    excluded_at        TIMESTAMPTZ,
    excluded_reason    TEXT,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- The result's player is always its message's author.
    CONSTRAINT game_results_message_player_fkey FOREIGN KEY (discord_message_id, player_id)
        REFERENCES game_messages (discord_message_id, player_id),
    -- The result's puzzle kind is always its game's kind.
    CONSTRAINT game_results_game_kind_fkey FOREIGN KEY (game, puzzle_kind)
        REFERENCES games (slug, puzzle_kind),
    CONSTRAINT game_results_message_puzzle_key UNIQUE (discord_message_id, game, puzzle_key),
    -- puzzle_key is the canonical text of the typed identity. The explicit ::timestamp keeps
    -- to_char independent of the session TimeZone (a bare date would pick the timestamptz form).
    CONSTRAINT game_results_puzzle_identity CHECK (
           (puzzle_kind = 'date'
            AND puzzle_date IS NOT NULL AND puzzle_number IS NULL
            AND puzzle_date BETWEEN DATE '0001-01-01' AND DATE '9999-12-31'
            AND puzzle_key = to_char(puzzle_date::timestamp, 'YYYY-MM-DD'))
        OR (puzzle_kind = 'number'
            AND puzzle_number IS NOT NULL AND puzzle_date IS NULL
            AND puzzle_number BETWEEN 1 AND 999999
            AND puzzle_key = puzzle_number::text)
        OR (puzzle_kind = 'challenge'
            AND puzzle_date IS NULL AND puzzle_number IS NULL
            AND char_length(puzzle_key) BETWEEN 1 AND 64)),
    CONSTRAINT game_results_position_nonnegative CHECK (position >= 0),
    -- A score result or an attempts result, never a mix. A failure records every attempt.
    CONSTRAINT game_results_metric CHECK (
           (score IS NOT NULL AND max_score IS NOT NULL
            AND solved IS NULL AND attempts IS NULL AND max_attempts IS NULL
            AND max_score > 0 AND score BETWEEN 0 AND max_score)
        OR (score IS NULL AND max_score IS NULL
            AND solved IS NOT NULL AND attempts IS NOT NULL AND max_attempts IS NOT NULL
            AND max_attempts > 0 AND attempts BETWEEN 1 AND max_attempts
            AND (solved OR attempts = max_attempts))),
    -- Type and size only; per-game shapes are validated by the API (4a.2).
    CONSTRAINT game_results_details CHECK (jsonb_typeof(details) = 'object'
                                           AND octet_length(details::text) <= 4096),
    CONSTRAINT game_results_parser_version CHECK (char_length(parser_version) BETWEEN 1 AND 64),
    CONSTRAINT game_results_exclusion_pair CHECK ((excluded_at IS NULL) = (excluded_reason IS NULL)),
    CONSTRAINT game_results_exclusion_reason_length CHECK (char_length(excluded_reason) BETWEEN 1 AND 200),
    CONSTRAINT game_results_retained_not_removed CHECK (retained_at IS NULL OR removed_at IS NULL)
);

-- Latest-wins lookups: newest message first within (game, player, puzzle), active rows only.
CREATE INDEX game_results_latest_idx
    ON game_results (game, player_id, puzzle_key, discord_message_id DESC)
    WHERE removed_at IS NULL AND excluded_at IS NULL;

-- Processing-failure ledger (codes only) --------------------------------------------------

CREATE TABLE game_processing_failures (
    discord_message_id BIGINT  PRIMARY KEY,
    discord_channel_id BIGINT  NOT NULL REFERENCES game_channels (discord_channel_id),
    error_code         TEXT    NOT NULL,
    attempts           INTEGER NOT NULL DEFAULT 1,
    first_failed_at    TIMESTAMPTZ NOT NULL,
    last_failed_at     TIMESTAMPTZ NOT NULL,
    resolved_at        TIMESTAMPTZ,
    CONSTRAINT game_processing_failures_id_positive CHECK (discord_message_id > 0),
    CONSTRAINT game_processing_failures_error_code  CHECK (error_code ~ '^[a-z][a-z0-9_]{0,63}$'),
    CONSTRAINT game_processing_failures_attempts    CHECK (attempts >= 1),
    CONSTRAINT game_processing_failures_order       CHECK (last_failed_at >= first_failed_at)
);

-- Catalog seeds ---------------------------------------------------------------------------
-- Tradle's epoch is verified for #1696-#1733 only, hence 'observed' (D13).

INSERT INTO games (slug, display_name, puzzle_kind, primary_metric, higher_is_better,
                   max_score, max_attempts, puzzle_epoch, epoch_status, sort_order)
VALUES
    ('maptap',     'MapTap',     'date',   'score',    true,  1000, NULL, NULL,              NULL,       1),
    ('geohistory', 'GeoHistory', 'date',   'score',    true,  1000, NULL, NULL,              NULL,       2),
    ('tradle',     'Tradle',     'number', 'attempts', false, NULL, 6,    DATE '2022-03-07', 'observed', 3);

-- Views -----------------------------------------------------------------------------------

-- The counted submission per (game, player, puzzle): the active result from the newest
-- Discord message (R1, R2, R5). WHERE runs before DISTINCT ON, so when the newest
-- submission is removed, excluded or deleted, the previous active one counts. Ordering uses
-- the original message ID, never the edit or ingestion time. Tradle's date is derived from
-- the catalog epoch (NULL without one), so correcting the epoch rewrites no results.
-- The ORDER BY is required by DISTINCT ON; callers order their own queries.
CREATE VIEW counted_game_results AS
SELECT DISTINCT ON (r.game, r.player_id, r.puzzle_key)
       r.id AS result_id,
       r.discord_message_id,
       r.player_id,
       r.game,
       r.puzzle_kind,
       r.puzzle_key,
       r.puzzle_number,
       CASE WHEN r.puzzle_kind = 'number'
            THEN g.puzzle_epoch + (r.puzzle_number - 1)
            ELSE r.puzzle_date
       END AS puzzle_date,
       r.score,
       r.max_score,
       r.solved,
       r.attempts,
       r.max_attempts,
       r.details
FROM game_results r
JOIN games g ON g.slug = r.game
WHERE r.removed_at IS NULL
  AND r.excluded_at IS NULL
  AND NOT EXISTS (SELECT 1
                  FROM game_message_deletions d
                  WHERE d.discord_message_id = r.discord_message_id)
ORDER BY r.game, r.player_id, r.puzzle_key, r.discord_message_id DESC;

-- One row per round of each counted MapTap result. Order by result_id, round_number.
CREATE VIEW maptap_rounds AS
SELECT c.result_id,
       c.player_id,
       c.puzzle_key,
       c.puzzle_date,
       rnd.round_number::integer        AS round_number,
       (rnd.value ->> 'score')::integer AS score,
       rnd.value ->> 'emoji'            AS emoji
FROM counted_game_results c
CROSS JOIN LATERAL jsonb_array_elements(c.details -> 'rounds')
     WITH ORDINALITY AS rnd(value, round_number)
WHERE c.game = 'maptap';

-- One row per round of each counted GeoHistory result. tier is NULL for an unknown symbol.
CREATE VIEW geohistory_rounds AS
SELECT c.result_id,
       c.player_id,
       c.puzzle_key,
       c.puzzle_date,
       rnd.round_number::integer AS round_number,
       rnd.value ->> 'symbol'    AS symbol,
       rnd.value ->> 'tier'      AS tier
FROM counted_game_results c
CROSS JOIN LATERAL jsonb_array_elements(c.details -> 'rounds')
     WITH ORDINALITY AS rnd(value, round_number)
WHERE c.game = 'geohistory';
