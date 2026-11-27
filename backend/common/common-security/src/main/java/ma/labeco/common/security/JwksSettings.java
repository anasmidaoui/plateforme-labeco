package ma.labeco.common.security;

import java.time.Duration;

/**
 * Réglages de lecture du JWKS d'identity-service ({@link IdentityPublicKeys#jwks}).
 *
 * @param cacheTtl           durée pendant laquelle les clés lues servent sans relecture
 * @param refreshTimeout     attente maximale d'une relecture en cours par un autre appel
 * @param minRefreshInterval écart minimal entre deux relectures provoquées par des kid
 *                           inconnus (zéro : aucune limite, pour les tests)
 * @param outageTolerance    durée pendant laquelle les dernières clés lues servent encore
 *                           si identity-service ne répond plus (zéro : aucune)
 * @param connectTimeout     délai de connexion à identity-service
 * @param readTimeout        délai de lecture de la réponse d'identity-service
 */
public record JwksSettings(Duration cacheTtl, Duration refreshTimeout, Duration minRefreshInterval,
                           Duration outageTolerance, Duration connectTimeout, Duration readTimeout) {

    /**
     * Clés gardées 5 min ; un kid inconnu relit le JWKS au plus toutes les
     * 10 s ; une panne d'identity-service est tolérée 1 h ; réseau interne :
     * 2 s pour se connecter et pour lire.
     */
    public static final JwksSettings DEFAULTS = new JwksSettings(Duration.ofMinutes(5), Duration.ofSeconds(15),
            Duration.ofSeconds(10), Duration.ofHours(1), Duration.ofSeconds(2), Duration.ofSeconds(2));

    public JwksSettings {
        requirePositive(cacheTtl, "cacheTtl");
        requirePositive(refreshTimeout, "refreshTimeout");
        requireNotNegative(minRefreshInterval, "minRefreshInterval");
        requireNotNegative(outageTolerance, "outageTolerance");
        requirePositive(connectTimeout, "connectTimeout");
        requirePositive(readTimeout, "readTimeout");
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException(name + " doit etre positif.");
        }
    }

    private static void requireNotNegative(Duration value, String name) {
        if (value == null || value.isNegative()) {
            throw new IllegalArgumentException(name + " ne peut pas etre negatif.");
        }
    }
}
