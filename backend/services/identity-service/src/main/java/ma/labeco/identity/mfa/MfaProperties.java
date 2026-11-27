package ma.labeco.identity.mfa;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Réglages du MFA (labeco.mfa). Le MFA lui-même n'a PAS d'interrupteur : il
 * est obligatoire pour tout administrateur, dans tous les environnements, et
 * vérifié par chaque service (JwtKeys.adminMfaValidator).
 *
 * @param issuer             nom affiché par l'application d'authentification
 * @param encryptionKeys     clés AES-256 versionnées (fichier MFA_ENCRYPTION_KEYS_FILE)
 * @param challengeTtl       durée de l'étape « code » après le mot de passe
 * @param enrollmentTtl      durée de l'étape de première configuration
 * @param pendingTtl         durée de vie d'un secret scanné mais pas encore confirmé
 * @param challengeAttempts  essais de code par étape avant qu'elle ne soit close
 */
@ConfigurationProperties("labeco.mfa")
public record MfaProperties(
        String issuer,
        String encryptionKeys,
        Duration challengeTtl,
        Duration enrollmentTtl,
        Duration pendingTtl,
        Integer challengeAttempts) {

    public MfaProperties {
        issuer = issuer == null || issuer.isBlank() ? "LabEco Console" : issuer.trim();
        challengeTtl = bounded(challengeTtl, Duration.ofMinutes(5), Duration.ofMinutes(1), Duration.ofMinutes(10));
        enrollmentTtl = bounded(enrollmentTtl, Duration.ofMinutes(10), Duration.ofMinutes(2), Duration.ofMinutes(30));
        pendingTtl = bounded(pendingTtl, Duration.ofMinutes(15), Duration.ofMinutes(2), Duration.ofMinutes(30));
        challengeAttempts = challengeAttempts == null ? 5 : Math.max(1, Math.min(challengeAttempts, 10));
    }

    private static Duration bounded(Duration value, Duration fallback, Duration min, Duration max) {
        if (value == null) {
            return fallback;
        }
        if (value.compareTo(min) < 0 || value.compareTo(max) > 0) {
            throw new IllegalStateException("Duree du MFA hors bornes (" + value + ") : entre " + min + " et " + max + ".");
        }
        return value;
    }
}
