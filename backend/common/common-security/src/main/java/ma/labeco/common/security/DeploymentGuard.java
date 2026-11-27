package ma.labeco.common.security;

import java.util.Locale;
import java.util.Set;
import org.springframework.core.env.Environment;

/**
 * Refuse de demarrer en production avec une configuration de developpement.
 *
 * <p>Les valeurs par defaut des application.yml (cle RSA temporaire, secrets
 * « dev-only- » des services, Mailpit, localhost) permettent de lancer le
 * projet sans rien configurer. En production, elles sont dangereuses ou
 * inoperantes : n'importe qui obtiendrait un jeton de service, aucun e-mail ne
 * partirait, les liens envoyes pointeraient sur localhost. LABECO_ENVIRONMENT=production transforme donc l'avertissement en
 * arret au demarrage — mieux vaut un service qui ne demarre pas qu'un service
 * qui tourne mal sans que personne ne le voie.
 */
public final class DeploymentGuard {

    /** Variable d'environnement LABECO_ENVIRONMENT, par liaison souple de Spring. */
    public static final String ENVIRONMENT_PROPERTY = "labeco.environment";

    /**
     * Environnements où un réglage de développement connu de tous (clé de
     * signature temporaire, secret « dev-only- ») est toléré, nommés un à un :
     * toute autre valeur le refuse (production, recette, faute de frappe).
     */
    static final Set<String> DEVELOPMENT_ENVIRONMENTS = Set.of("development", "test");

    /** Longueur minimale d'un mot de passe d'infrastructure hors développement et test. */
    public static final int MIN_SECRET_LENGTH = 16;

    /**
     * Mots de passe connus de tous : valeurs par défaut de ce dépôt
     * (docker-compose.yml, application.yml), des images Docker (postgres,
     * rabbitmq guest, grafana admin) et les plus répandus. Comparés sans tenir
     * compte de la casse. Même liste que docker/deployment-guard.sh.
     */
    static final Set<String> KNOWN_DEFAULT_SECRETS = Set.of(
            "labeco", "postgres", "password", "passw0rd", "admin", "administrator", "root", "guest",
            "changeme", "change-me", "secret", "redis", "rabbitmq", "grafana", "default", "test",
            "123456", "12345678", "123456789", "azerty", "qwerty", "motdepasse", "mot-de-passe");

    /** Identifiants d'administration par défaut des images (RabbitMQ « guest »). */
    static final Set<String> KNOWN_DEFAULT_USERS = Set.of("guest");

    private DeploymentGuard() {
    }

    /** Valeur de LABECO_ENVIRONMENT en minuscules ; « development » si elle n'est pas définie. */
    public static String environmentName(Environment environment) {
        return environment.getProperty(ENVIRONMENT_PROPERTY, "development").trim().toLowerCase(Locale.ROOT);
    }

    public static boolean isProduction(Environment environment) {
        return "production".equals(environmentName(environment));
    }

    /** Vrai en développement et en test seulement. */
    public static boolean isDevelopmentOrTest(Environment environment) {
        return DEVELOPMENT_ENVIRONMENTS.contains(environmentName(environment));
    }

    /**
     * Un réglage de développement connu de tous n'est toléré qu'en
     * développement ou en test ; partout ailleurs, il bloque le démarrage.
     *
     * @param problem ce qui ne va pas, rédigé pour l'exploitant
     * @throws IllegalStateException hors développement et test
     */
    public static void requireDevelopmentOrTest(Environment environment, String problem) {
        if (!isDevelopmentOrTest(environment)) {
            throw new IllegalStateException("Configuration de production incomplete : " + problem
                    + " (LABECO_ENVIRONMENT=" + environmentName(environment) + ").");
        }
    }

    /**
     * Une clé de signature générée au démarrage disparaît au redémarrage et
     * diffère d'une instance à l'autre : les jetons qu'elle a signés deviennent
     * invérifiables. Elle n'est tolérée qu'en développement ou en test.
     *
     * @param setting réglage qui fournit la clé persistante, nommé pour l'exploitant
     * @throws IllegalStateException hors développement et test
     */
    public static void requirePersistentSigningKey(Environment environment, String setting) {
        requireDevelopmentOrTest(environment, setting + " n'est pas defini. Une cle de signature temporaire "
                + "n'est toleree qu'en developpement ou en test");
    }

    /**
     * Mot de passe d'infrastructure (PostgreSQL, Redis, RabbitMQ…) : hors
     * développement et test, il doit exister, ne pas être connu de tous ni
     * garder une valeur de développement (« dev-only- »), et compter au moins
     * {@value #MIN_SECRET_LENGTH} caractères. Le message ne cite jamais la valeur.
     *
     * @param setting variable qui le fournit, nommée pour l'exploitant, ex. « DB_PASSWORD »
     * @throws IllegalStateException hors développement et test, pour un secret faible
     */
    public static void requireStrongSecret(Environment environment, String setting, String value) {
        if (isDevelopmentOrTest(environment)) {
            return;
        }
        String weakness = weakness(value);
        if (weakness != null) {
            requireDevelopmentOrTest(environment, setting + " " + weakness);
        }
    }

    /**
     * Identifiant d'infrastructure : hors développement et test, ni vide ni
     * identifiant par défaut d'une image (RabbitMQ « guest »).
     */
    public static void requireNonDefaultUser(Environment environment, String setting, String value) {
        if (isDevelopmentOrTest(environment)) {
            return;
        }
        if (value == null || value.isBlank()) {
            requireDevelopmentOrTest(environment, setting + " est vide");
        } else if (KNOWN_DEFAULT_USERS.contains(value.trim().toLowerCase(Locale.ROOT))) {
            requireDevelopmentOrTest(environment, setting + " garde l'identifiant par defaut de l'image");
        }
    }

    /** Pourquoi ce secret est refusé hors développement ; null s'il convient. Ne cite jamais la valeur. */
    static String weakness(String value) {
        if (value == null || value.isBlank()) {
            return "est vide";
        }
        String secret = value.trim();
        String lower = secret.toLowerCase(Locale.ROOT);
        if (lower.startsWith(ServiceCredentials.DEVELOPMENT_SECRET_PREFIX)) {
            return "garde sa valeur de developpement (dev-only-...)";
        }
        if (KNOWN_DEFAULT_SECRETS.contains(lower)) {
            return "vaut un mot de passe connu de tous";
        }
        if (secret.length() < MIN_SECRET_LENGTH) {
            return "fait moins de " + MIN_SECRET_LENGTH + " caracteres";
        }
        return null;
    }

    /**
     * Données de démonstration ({@link DemoData}) : des comptes dont le mot de
     * passe est publié, des commandes fictives. Tolérées en développement et en
     * test seulement ; ailleurs, le démarrage est refusé AVANT toute migration.
     *
     * @param source réglage qui les active, nommé pour l'exploitant
     * @throws IllegalStateException hors développement et test
     */
    public static void requireNoDemoData(Environment environment, String source) {
        requireDevelopmentOrTest(environment, source + " : les donnees de demonstration (comptes dont le mot de "
                + "passe est public, commandes fictives) ne sont tolerees qu'en developpement ou en test. "
                + "Retirez classpath:db/demo de FLYWAY_LOCATIONS et LABECO_DEMO_DATA de la configuration");
    }

    /**
     * Bloque le demarrage en production si le reglage garde sa valeur de
     * developpement ; silencieux ailleurs, ou cette valeur est normale en local
     * (Mailpit, localhost).
     *
     * @param stillDefault vrai si le reglage garde sa valeur de developpement
     * @param problem      ce qui ne va pas, redige pour l'exploitant
     */
    public static void requireInProduction(Environment environment, boolean stillDefault, String problem) {
        if (stillDefault && isProduction(environment)) {
            throw new IllegalStateException("Configuration de production incomplete : " + problem);
        }
    }
}
