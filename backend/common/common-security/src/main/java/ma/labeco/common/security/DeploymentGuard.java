package ma.labeco.common.security;

import java.util.Locale;
import org.slf4j.Logger;
import org.springframework.core.env.Environment;

/**
 * Refuse de demarrer en production avec une configuration de developpement.
 *
 * <p>Les valeurs par defaut des application.yml (secret JWT « dev-only- »,
 * Mailpit, localhost) permettent de lancer le projet sans rien configurer. En
 * production, elles sont dangereuses ou inoperantes : n'importe qui forgerait un
 * jeton, aucun e-mail ne partirait, les liens envoyes pointeraient sur
 * localhost. LABECO_ENVIRONMENT=production transforme donc l'avertissement en
 * arret au demarrage — mieux vaut un service qui ne demarre pas qu'un service
 * qui tourne mal sans que personne ne le voie.
 */
public final class DeploymentGuard {

    /** Variable d'environnement LABECO_ENVIRONMENT, par liaison souple de Spring. */
    public static final String ENVIRONMENT_PROPERTY = "labeco.environment";

    private DeploymentGuard() {
    }

    public static boolean isProduction(Environment environment) {
        return "production".equals(environment.getProperty(ENVIRONMENT_PROPERTY, "development")
                .trim().toLowerCase(Locale.ROOT));
    }

    /**
     * @param stillDefault vrai si le reglage garde sa valeur de developpement
     * @param problem      ce qui ne va pas, redige pour l'exploitant
     * @throws IllegalStateException en production, pour bloquer le demarrage
     */
    public static void require(Environment environment, boolean stillDefault, String problem, Logger log) {
        if (!stillDefault) {
            return;
        }
        if (isProduction(environment)) {
            throw new IllegalStateException("Configuration de production incomplete : " + problem);
        }
        log.warn("{} (accepte hors production)", problem);
    }

    /**
     * Comme {@link #require}, mais silencieux hors production : pour les reglages
     * dont la valeur de developpement est normale en local (Mailpit, localhost).
     */
    public static void requireInProduction(Environment environment, boolean stillDefault, String problem) {
        if (stillDefault && isProduction(environment)) {
            throw new IllegalStateException("Configuration de production incomplete : " + problem);
        }
    }

    /** Le secret JWT de developpement, connu de tous, ne doit jamais servir en production. */
    public static void requireRealJwtSecret(Environment environment, JwtProperties jwt, Logger log) {
        require(environment, jwt.isDevSecret(),
                "JWT_SECRET n'est pas defini : le secret de developpement permet a n'importe qui de forger un jeton.",
                log);
    }
}
