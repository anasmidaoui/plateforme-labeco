package ma.labeco.common.security;

import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.springframework.core.env.Environment;

/**
 * Identifiants d'un microservice auprès d'identity-service : client_id (le nom
 * du service, qui deviendra le sujet de ses jetons) et client_secret.
 *
 * <p>Chaque service a son propre secret, fourni par l'environnement, jamais
 * écrit dans le code ni dans un fichier suivi par git. {@link #toString()} le
 * masque : ces identifiants peuvent être journalisés ou affichés par un
 * débogueur sans le révéler. Ce que le service a le droit de demander est
 * décidé par identity-service ({@link ServicePermission}), pas par lui.
 */
public record ServiceCredentials(String clientId, String secret) {

    /** Préfixe des secrets de développement : connus de tous, refusés hors développement et test. */
    public static final String DEVELOPMENT_SECRET_PREFIX = "dev-only-";

    /** Un nom de service : « catalog-service ». */
    private static final Pattern CLIENT_ID = Pattern.compile("[a-z][a-z0-9-]*");

    /**
     * Secret de développement d'un service, écrit ici donc public : il permet de
     * lancer le projet sans rien configurer, comme le secret JWT de
     * développement. identity-service l'accepte et le service le présente
     * seulement en développement et en test ({@link DeploymentGuard}).
     */
    public static String developmentSecret(String clientId) {
        return DEVELOPMENT_SECRET_PREFIX + clientId + "-secret";
    }

    /**
     * Identifiants d'un service d'après sa configuration. Sans secret, ou avec
     * un secret de développement, le service ne démarre qu'en développement ou
     * en test, avec un avertissement.
     *
     * @param setting variable d'environnement du secret, nommée pour l'exploitant
     * @throws IllegalStateException hors développement et test, sans vrai secret
     */
    public static ServiceCredentials resolve(String clientId, String configuredSecret, String setting,
                                             Environment environment, Logger log) {
        boolean missing = configuredSecret == null || configuredSecret.isBlank();
        if (missing || configuredSecret.startsWith(DEVELOPMENT_SECRET_PREFIX)) {
            DeploymentGuard.requireDevelopmentOrTest(environment, setting
                    + " n'est pas defini : le secret de developpement de " + clientId + " est connu de tous");
            if (missing) {
                log.warn("{} n'est pas defini : {} presente son secret de developpement a identity-service "
                        + "(accepte hors production seulement).", setting, clientId);
                return new ServiceCredentials(clientId, developmentSecret(clientId));
            }
        }
        // Hors développement : ni connu de tous ni trop court (16 caractères au moins).
        DeploymentGuard.requireStrongSecret(environment, setting, configuredSecret);
        return new ServiceCredentials(clientId, configuredSecret.trim());
    }

    public ServiceCredentials {
        if (clientId == null || !CLIENT_ID.matcher(clientId).matches()) {
            // Aucune valeur n'est citée : identifiant et secret ont pu être inversés dans l'environnement.
            throw new IllegalArgumentException("client_id invalide : nom de service attendu, ex. catalog-service.");
        }
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("Secret du client " + clientId + " absent.");
        }
    }

    @Override
    public String toString() {
        return "ServiceCredentials[clientId=" + clientId + ", secret=******]";
    }
}
