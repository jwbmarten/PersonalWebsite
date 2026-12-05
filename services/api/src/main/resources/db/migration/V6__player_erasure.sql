-- V6: administrator-controlled personal-data erasure (open decision 21; docs/decisions.md D65).
--
-- Additive only: one nullable column and one check on game_players; no rows change, and nothing
-- in V1-V5 changes. Erasure deletes a player's messages, results and their failure records, and
-- keeps the player row reduced to its Discord user ID and erased_at: the minimum the server needs
-- to refuse that author's messages afterwards, so no import, edit or reprocessing can bring the
-- data back. Withdrawing consent (hiding) is different: it keeps the data.

ALTER TABLE game_players ADD COLUMN erased_at TIMESTAMPTZ;

-- An erased player is hidden and keeps no public name, slug or consent time.
ALTER TABLE game_players ADD CONSTRAINT game_players_erased_is_bare
    CHECK (erased_at IS NULL
           OR (NOT is_public AND public_name IS NULL AND public_slug IS NULL AND consent_updated_at IS NULL));
