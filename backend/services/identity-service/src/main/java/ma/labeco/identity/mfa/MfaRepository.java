package ma.labeco.identity.mfa;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import ma.labeco.identity.mfa.TotpSecretCipher.Sealed;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Tables du MFA (migration V3). Chaque consommation (pas TOTP, code de
 * récupération, étape de connexion) est UN UPDATE conditionnel : PostgreSQL
 * verrouille la ligne, la seconde requête simultanée relit la condition après
 * la première et ne modifie rien. Le nombre de lignes modifiées dit qui a gagné.
 */
@Repository
public class MfaRepository {

    private final JdbcClient db;

    public MfaRepository(JdbcClient db) {
        this.db = db;
    }

    /** État du MFA d'un compte ; les secrets restent chiffrés. */
    public record MfaState(
            long userId,
            Sealed secret,
            Instant activatedAt,
            long lastUsedStep,
            Sealed pending,
            Instant pendingCreatedAt,
            int failedAttempts,
            Instant lockedUntil) {

        public boolean active() {
            return secret != null;
        }
    }

    /** Étape MFA d'une connexion. */
    public record Challenge(long userId, String purpose, Instant expiresAt, int failedAttempts) {
    }

    public record EventRow(String type, String detail, String ipAddress, Instant at) {
    }

    // --- user_mfa ----------------------------------------------------------------

    public Optional<MfaState> find(long userId) {
        return db.sql("""
                        SELECT user_id, secret_ciphertext, secret_key_version, activated_at, last_used_step,
                               pending_ciphertext, pending_key_version, pending_created_at,
                               failed_attempts, locked_until
                        FROM user_mfa WHERE user_id = :id
                        """)
                .param("id", userId)
                .query(MfaRepository::state)
                .optional();
    }

    /** Nouveau secret en attente de confirmation : remplace un éventuel précédent. */
    public void savePending(long userId, Sealed pending, Instant now) {
        db.sql("""
                        INSERT INTO user_mfa (user_id, pending_ciphertext, pending_key_version, pending_created_at)
                        VALUES (:id, :blob, :version, :now)
                        ON CONFLICT (user_id) DO UPDATE
                        SET pending_ciphertext = EXCLUDED.pending_ciphertext,
                            pending_key_version = EXCLUDED.pending_key_version,
                            pending_created_at = EXCLUDED.pending_created_at,
                            updated_at = now()
                        """)
                .param("id", userId)
                .param("blob", pending.ciphertext())
                .param("version", pending.keyVersion())
                .param("now", at(now))
                .update();
    }

    /**
     * Le secret en attente devient le facteur actif (premier appareil, ou
     * remplacement de l'ancien) ; le pas du code de confirmation est consommé.
     *
     * @return 1 si un secret attendait encore, 0 sinon (confirmation concurrente)
     */
    public int activatePending(long userId, long confirmedStep, Instant now) {
        return db.sql("""
                        UPDATE user_mfa
                        SET secret_ciphertext = pending_ciphertext, secret_key_version = pending_key_version,
                            activated_at = :now, last_used_step = :step,
                            pending_ciphertext = NULL, pending_key_version = NULL, pending_created_at = NULL,
                            failed_attempts = 0, locked_until = NULL, updated_at = now()
                        WHERE user_id = :id AND pending_ciphertext IS NOT NULL
                        """)
                .param("id", userId)
                .param("step", confirmedStep)
                .param("now", at(now))
                .update();
    }

    /**
     * Anti-rejeu : un pas TOTP n'est accepté que s'il dépasse le dernier accepté.
     *
     * @return 1 si ce pas est consommé maintenant, 0 s'il l'était déjà
     */
    public int consumeStep(long userId, long step) {
        return db.sql("""
                        UPDATE user_mfa SET last_used_step = :step, updated_at = now()
                        WHERE user_id = :id AND secret_ciphertext IS NOT NULL AND last_used_step < :step
                        """)
                .param("id", userId)
                .param("step", step)
                .update();
    }

    public void recordFailure(long userId, int failedAttempts, Instant lockedUntil) {
        db.sql("""
                        UPDATE user_mfa SET failed_attempts = :attempts, locked_until = :until, updated_at = now()
                        WHERE user_id = :id
                        """)
                .param("id", userId)
                .param("attempts", failedAttempts)
                .param("until", lockedUntil == null ? null : at(lockedUntil))
                .update();
    }

    public void clearFailures(long userId) {
        db.sql("UPDATE user_mfa SET failed_attempts = 0, locked_until = NULL, updated_at = now() WHERE user_id = :id")
                .param("id", userId)
                .update();
    }

    /** Rotation de la clé : même secret, rechiffré sous la clé courante. */
    public int reseal(long userId, int fromVersion, Sealed resealed) {
        return db.sql("""
                        UPDATE user_mfa SET secret_ciphertext = :blob, secret_key_version = :version, updated_at = now()
                        WHERE user_id = :id AND secret_key_version = :from
                        """)
                .param("id", userId)
                .param("blob", resealed.ciphertext())
                .param("version", resealed.keyVersion())
                .param("from", fromVersion)
                .update();
    }

    public int resealPending(long userId, int fromVersion, Sealed resealed) {
        return db.sql("""
                        UPDATE user_mfa SET pending_ciphertext = :blob, pending_key_version = :version, updated_at = now()
                        WHERE user_id = :id AND pending_key_version = :from
                        """)
                .param("id", userId)
                .param("blob", resealed.ciphertext())
                .param("version", resealed.keyVersion())
                .param("from", fromVersion)
                .update();
    }

    /** Comptes dont un secret (actif ou en attente) est chiffré par une autre clé que la courante. */
    public List<MfaState> sealedWithOtherKey(int currentVersion) {
        return db.sql("""
                        SELECT user_id, secret_ciphertext, secret_key_version, activated_at, last_used_step,
                               pending_ciphertext, pending_key_version, pending_created_at,
                               failed_attempts, locked_until
                        FROM user_mfa
                        WHERE secret_key_version <> :v OR pending_key_version <> :v
                        """)
                .param("v", currentVersion)
                .query(MfaRepository::state)
                .list();
    }

    /** Réinitialisation exceptionnelle : facteur, codes et étapes en cours disparaissent. */
    public void deleteFactor(long userId) {
        db.sql("DELETE FROM mfa_recovery_code WHERE user_id = :id").param("id", userId).update();
        db.sql("DELETE FROM user_mfa WHERE user_id = :id").param("id", userId).update();
        invalidateChallenges(userId);
    }

    // --- Codes de récupération -----------------------------------------------------

    /** Nouvelle série : l'ancienne (utilisée ou non) disparaît. */
    public void replaceRecoveryCodes(long userId, List<String> hashes) {
        db.sql("DELETE FROM mfa_recovery_code WHERE user_id = :id").param("id", userId).update();
        for (String hash : hashes) {
            db.sql("INSERT INTO mfa_recovery_code (user_id, code_hash) VALUES (:id, :hash)")
                    .param("id", userId)
                    .param("hash", hash)
                    .update();
        }
    }

    /** @return 1 si le code est consommé maintenant ; 0 s'il est inconnu ou déjà utilisé */
    public int consumeRecoveryCode(long userId, String hash) {
        return db.sql("""
                        UPDATE mfa_recovery_code SET used_at = now()
                        WHERE user_id = :id AND code_hash = :hash AND used_at IS NULL
                        """)
                .param("id", userId)
                .param("hash", hash)
                .update();
    }

    public int remainingRecoveryCodes(long userId) {
        return db.sql("SELECT count(*) FROM mfa_recovery_code WHERE user_id = :id AND used_at IS NULL")
                .param("id", userId)
                .query(Integer.class)
                .single();
    }

    // --- Étapes de connexion ---------------------------------------------------------

    public void createChallenge(String tokenHash, long userId, String purpose, Instant now, Instant expiresAt) {
        db.sql("""
                        INSERT INTO mfa_challenge (token_hash, user_id, purpose, created_at, expires_at)
                        VALUES (:hash, :id, :purpose, :now, :expires)
                        """)
                .param("hash", tokenHash)
                .param("id", userId)
                .param("purpose", purpose)
                .param("now", at(now))
                .param("expires", at(expiresAt))
                .update();
    }

    /** Étape encore utilisable : ni consommée, ni expirée, essais non épuisés. */
    public Optional<Challenge> findUsableChallenge(String tokenHash, Instant now, int maxAttempts) {
        return db.sql("""
                        SELECT user_id, purpose, expires_at, failed_attempts FROM mfa_challenge
                        WHERE token_hash = :hash AND used_at IS NULL AND expires_at > :now
                          AND failed_attempts < :max
                        """)
                .param("hash", tokenHash)
                .param("now", at(now))
                .param("max", maxAttempts)
                .query((rs, row) -> new Challenge(rs.getLong("user_id"), rs.getString("purpose"),
                        rs.getObject("expires_at", OffsetDateTime.class).toInstant(), rs.getInt("failed_attempts")))
                .optional();
    }

    /** Un essai de plus ; au dernier, l'étape est close (used_at). */
    public void recordChallengeFailure(String tokenHash, int maxAttempts) {
        db.sql("""
                        UPDATE mfa_challenge
                        SET failed_attempts = failed_attempts + 1,
                            used_at = CASE WHEN failed_attempts + 1 >= :max THEN now() ELSE used_at END
                        WHERE token_hash = :hash
                        """)
                .param("hash", tokenHash)
                .param("max", maxAttempts)
                .update();
    }

    /** @return 1 si l'étape est consommée maintenant ; 0 si déjà utilisée, expirée ou close */
    public int consumeChallenge(String tokenHash, Instant now, int maxAttempts) {
        return db.sql("""
                        UPDATE mfa_challenge SET used_at = now()
                        WHERE token_hash = :hash AND used_at IS NULL AND expires_at > :now AND failed_attempts < :max
                        """)
                .param("hash", tokenHash)
                .param("now", at(now))
                .param("max", maxAttempts)
                .update();
    }

    /** Toutes les étapes en cours du compte deviennent inutilisables. */
    public int invalidateChallenges(long userId) {
        return db.sql("UPDATE mfa_challenge SET used_at = now() WHERE user_id = :id AND used_at IS NULL")
                .param("id", userId)
                .update();
    }

    /** Ménage : étapes expirées depuis plus d'un jour. */
    public int purgeChallenges(Instant before) {
        return db.sql("DELETE FROM mfa_challenge WHERE expires_at < :before")
                .param("before", at(before))
                .update();
    }

    // --- Journal de sécurité ---------------------------------------------------------

    public void insertEvent(Long userId, Long actorUserId, String type, String detail, String ipAddress) {
        db.sql("""
                        INSERT INTO security_event (user_id, actor_user_id, event_type, detail, ip_address)
                        VALUES (:user, :actor, :type, :detail, CAST(:ip AS inet))
                        """)
                .param("user", userId)
                .param("actor", actorUserId)
                .param("type", type)
                .param("detail", detail)
                .param("ip", ipAddress)
                .update();
    }

    public List<EventRow> recentEvents(long userId, int limit) {
        return db.sql("""
                        SELECT event_type, detail, host(ip_address) AS ip, created_at FROM security_event
                        WHERE user_id = :id ORDER BY created_at DESC, id DESC LIMIT :limit
                        """)
                .param("id", userId)
                .param("limit", limit)
                .query((rs, row) -> new EventRow(rs.getString("event_type"), rs.getString("detail"),
                        rs.getString("ip"), rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    private static MfaState state(ResultSet rs, int row) throws SQLException {
        byte[] secret = rs.getBytes("secret_ciphertext");
        byte[] pending = rs.getBytes("pending_ciphertext");
        return new MfaState(
                rs.getLong("user_id"),
                secret == null ? null : new Sealed(rs.getInt("secret_key_version"), secret),
                instant(rs, "activated_at"),
                rs.getLong("last_used_step"),
                pending == null ? null : new Sealed(rs.getInt("pending_key_version"), pending),
                instant(rs, "pending_created_at"),
                rs.getInt("failed_attempts"),
                instant(rs, "locked_until"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime at(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
