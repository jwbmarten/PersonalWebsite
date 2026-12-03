-- V5: Memorycard daily recap records (Phase 4b; decisions D29-D31 in docs/decisions.md).
--
-- Additive only: one new table, no rows, and nothing in V1-V4 changes. Decision D1 keeps all
-- of Memorycard's state on the server, and duplicate-free recaps across restarts need a durable
-- claim that the bot itself cannot hold. V4 deferred this table to Phase 4b (D21).
--
-- A recap moves claimed -> sending -> posted, or ends as skipped_empty or missed:
--   * claim_token identifies the current holder; a takeover after the lease expires issues a
--     new token but keeps first_claimed_at, so recovery always searches Discord from the
--     earliest unresolved claim.
--   * send_started_at is set the first time a holder is allowed to send, and is never cleared:
--     once a send may have happened, the recap can no longer be skipped as empty, and any later
--     holder must find (or rule out) the earlier post before sending.
--   * Instants come from the application clock; only created_at/updated_at use now().
-- No message content is stored: only the Discord ID of the posted recap.

CREATE TABLE game_recaps (
    recap_date          DATE        NOT NULL,   -- the puzzle date the recap covers
    discord_channel_id  BIGINT      NOT NULL REFERENCES game_channels (discord_channel_id),
    status              TEXT        NOT NULL,
    claim_token         UUID        NOT NULL,
    first_claimed_at    TIMESTAMPTZ NOT NULL,
    claimed_at          TIMESTAMPTZ NOT NULL,   -- the current holder's claim
    leased_until        TIMESTAMPTZ NOT NULL,
    claim_count         INTEGER     NOT NULL DEFAULT 1,
    send_started_at     TIMESTAMPTZ,
    discord_message_id  BIGINT,
    completed_at        TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT game_recaps_pkey               PRIMARY KEY (recap_date, discord_channel_id),
    CONSTRAINT game_recaps_status             CHECK (status IN ('claimed', 'sending', 'posted', 'skipped_empty', 'missed')),
    CONSTRAINT game_recaps_message_positive   CHECK (discord_message_id > 0),
    CONSTRAINT game_recaps_posted_has_message CHECK ((status = 'posted') = (discord_message_id IS NOT NULL)),
    CONSTRAINT game_recaps_open_or_completed  CHECK ((status IN ('claimed', 'sending')) = (completed_at IS NULL)),
    CONSTRAINT game_recaps_sending_started    CHECK (status <> 'sending' OR send_started_at IS NOT NULL),
    CONSTRAINT game_recaps_skipped_unsent     CHECK (status <> 'skipped_empty' OR send_started_at IS NULL),
    CONSTRAINT game_recaps_claim_order        CHECK (claimed_at >= first_claimed_at AND leased_until > claimed_at),
    CONSTRAINT game_recaps_claim_count        CHECK (claim_count >= 1)
);
