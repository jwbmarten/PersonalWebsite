package com.jake.api.memorycard;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.jake.api.model.games.GamePlayer;
import com.jake.api.repo.games.GamePlayerRepository;

/**
 * Automatic enrollment (D83, superseding hidden-by-default for new participants): after a valid
 * submission in the scores channel commits, an undecided author becomes public under the Discord
 * name Memorycard sent (server nickname, else display name, else username), with a generated,
 * unique slug ({@link PlayerNames}).
 *
 * <p>"Undecided" means the owner never set the player's visibility ({@code consent_updated_at}
 * NULL) and the player is not erased. Enrollment sets {@code consent_updated_at}, so it happens
 * once: later submissions, edits, replays, imports and reprocessing never change the name, and a
 * hidden, renamed or erased player is never touched ({@link GamePlayerRepository#enroll}).
 *
 * <p>It runs in its own READ COMMITTED transaction after the message's transaction has committed,
 * under the identity lock and with no other lock held, so it cannot deadlock with ingestion or
 * erasure. It never changes the message's outcome: if it fails, the player stays undecided (hidden)
 * and the next valid submission tries again. Logs carry the message ID and codes only, never the
 * name or the user ID.
 */
@Service
public class PlayerEnrollment {

    private static final Logger log = LoggerFactory.getLogger(PlayerEnrollment.class);

    private final GamePlayerRepository players;
    private final TransactionTemplate tx;

    public PlayerEnrollment(GamePlayerRepository players, PlatformTransactionManager transactionManager) {
        this.players = players;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /** Cheap pre-check outside any lock: is there an undecided, unerased row for this author? */
    boolean undecided(long discordUserId) {
        return players.findByDiscordUserId(discordUserId)
                .filter(player -> player.consentUpdatedAt() == null && player.erasedAt() == null)
                .isPresent();
    }

    /** Enrolls the author if still undecided. True if this call made them public. */
    boolean enroll(long messageId, long discordUserId, String discordName) {
        try {
            if (!undecided(discordUserId)) {
                return false;
            }
            Boolean enrolled = tx.execute(status -> {
                players.lockIdentities();
                GamePlayer player = players.findByDiscordUserId(discordUserId).orElse(null);
                if (player == null || player.consentUpdatedAt() != null || player.erasedAt() != null) {
                    return false;
                }
                GamePlayerRepository.Identities taken = players.identitiesExcept(discordUserId);
                Set<String> names = new HashSet<>();
                taken.names().forEach(name -> names.add(name.toLowerCase(Locale.ROOT)));
                String name = PlayerNames.unique(PlayerNames.fromDiscord(discordName), names);
                String slug = PlayerNames.uniqueSlug(PlayerNames.slug(name), new HashSet<>(taken.slugs()));
                return players.enroll(discordUserId, name, slug);
            });
            if (Boolean.TRUE.equals(enrolled)) {
                log.info("memorycard player enrolled message={}", messageId);
                return true;
            }
            return false;
        } catch (RuntimeException e) {
            log.warn("memorycard enrollment message={} failed: {}", messageId, IngestService.describe(e));
            return false;
        }
    }
}
