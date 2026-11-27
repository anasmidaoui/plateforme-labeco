package ma.labeco.common.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

/**
 * Secrets lus dans des FICHIERS (secrets Docker Compose, montés en lecture
 * seule dans /run/secrets/) plutôt que dans des variables d'environnement,
 * que « docker inspect » et /proc/&lt;pid&gt;/environ montrent à quiconque.
 *
 * <p>Convention Docker « _FILE » : pour chaque réglage sensible {@link #SETTINGS},
 * X_FILE=/run/secrets/... fournit X, lu dans le fichier (fin de ligne finale
 * retirée). Les application.yml n'y voient aucune différence : ils lisent
 * toujours ${DB_PASSWORD:…}. Une variable X définie en clair garde la priorité
 * en développement ; en production, elle est refusée
 * ({@link InfrastructureSecretsGuard}).
 *
 * <p>Un X_FILE qui désigne un fichier absent, illisible ou démesuré arrête le
 * service : un secret mal monté ne doit pas laisser place, en silence, à une
 * valeur par défaut. Les messages citent le chemin, jamais le contenu.
 *
 * <p>Déclaré dans META-INF/spring.factories : tous les services l'ont.
 */
public class SecretFiles implements EnvironmentPostProcessor, Ordered {

    /** Source de propriétés des secrets lus, placée juste après les variables d'environnement. */
    public static final String PROPERTY_SOURCE = "labecoSecretFiles";

    /** Suffixe de la variable qui désigne le fichier : DB_PASSWORD_FILE pour DB_PASSWORD. */
    public static final String FILE_SUFFIX = "_FILE";

    /**
     * Réglages sensibles des services : ceux qu'un fichier peut fournir, et
     * qu'en production une variable d'environnement en clair ne doit pas fournir.
     */
    public static final List<String> SETTINGS = List.of(
            "DB_PASSWORD",
            "REDIS_PASSWORD",
            "RABBITMQ_PASSWORD",
            "CATALOG_SERVICE_SECRET",
            "ORDER_SERVICE_SECRET",
            "CATALOG_SERVICE_SECRET_HASH",
            "ORDER_SERVICE_SECRET_HASH",
            "MAIL_PASSWORD",
            "GEMINI_API_KEY",
            // Cles AES-256 qui chiffrent les secrets TOTP (identity-service seulement).
            "MFA_ENCRYPTION_KEYS");

    /** Un secret tient en quelques centaines d'octets ; au-delà, mauvais fichier monté. */
    static final long MAX_BYTES = 64 * 1024;

    /** Juste après le chargement d'application.yml, bien avant le contrôle des secrets. */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 20;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Map<String, Object> secrets = read(environment);
        if (secrets.isEmpty()) {
            return;
        }
        MapPropertySource source = new MapPropertySource(PROPERTY_SOURCE, secrets);
        if (environment.getPropertySources().contains(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME)) {
            environment.getPropertySources().addAfter(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, source);
        } else {
            environment.getPropertySources().addLast(source);
        }
    }

    /** Réglage -> contenu du fichier désigné par réglage_FILE, pour chaque X_FILE défini. */
    static Map<String, Object> read(ConfigurableEnvironment environment) {
        Map<String, Object> secrets = new LinkedHashMap<>();
        for (String setting : SETTINGS) {
            String file = environment.getProperty(setting + FILE_SUFFIX);
            if (file == null || file.isBlank()) {
                continue;
            }
            secrets.put(setting, readSecret(setting + FILE_SUFFIX, file.trim()));
        }
        return secrets;
    }

    /** Contenu du fichier, sans la fin de ligne finale qu'ajoutent la plupart des éditeurs. */
    static String readSecret(String variable, String file) {
        Path path;
        try {
            path = Path.of(file);
        } catch (InvalidPathException e) {
            throw new IllegalStateException(variable + " : chemin invalide.");
        }
        try {
            if (!Files.isRegularFile(path)) {
                throw new IllegalStateException(variable + " : fichier introuvable : " + file
                        + " (secret non monté ?).");
            }
            if (Files.size(path) > MAX_BYTES) {
                throw new IllegalStateException(variable + " : fichier trop volumineux pour un secret : " + file + ".");
            }
            String value = Files.readString(path, StandardCharsets.UTF_8);
            // Toutes les fins de ligne finales, y compris un « \r » seul (outil Windows).
            return value.replaceFirst("[\\r\\n]+$", "");
        } catch (IOException e) {
            // Ni le contenu ni le message de l'exception (qui pourrait le citer) : le chemin seulement.
            throw new IllegalStateException(variable + " : fichier illisible : " + file + " ("
                    + e.getClass().getSimpleName() + ").");
        }
    }
}
