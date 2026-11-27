package ma.labeco.common.security;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;

/**
 * Secrets d'infrastructure de chaque service, contrôlés avant même la création
 * du contexte Spring, donc avant toute connexion à PostgreSQL, Redis ou
 * RabbitMQ : hors développement et test, un mot de passe absent, connu de tous
 * ou de développement arrête le service ({@link DeploymentGuard#requireStrongSecret}).
 *
 * <p>Déclaré dans META-INF/spring.factories : tous les services, qui dépendent
 * de common-security, l'ont sans rien configurer. Seul ce qu'un service
 * utilise réellement est contrôlé :
 * <ul>
 *   <li>une base (spring.datasource.url) : DB_PASSWORD ;</li>
 *   <li>Redis (spring.data.redis.host ou .url) : REDIS_PASSWORD, l'authentification
 *       de Redis étant exigée ;</li>
 *   <li>RabbitMQ (spring.rabbitmq.host ou .addresses) : identifiant autre que
 *       « guest » et RABBITMQ_PASSWORD. Aucun service ne s'en sert aujourd'hui :
 *       le premier qui le fera sera contrôlé d'office.</li>
 * </ul>
 * Le pendant pour les conteneurs d'infrastructure eux-mêmes (PostgreSQL,
 * Redis, RabbitMQ, Grafana, Mailpit) est docker/deployment-guard.sh.
 */
public class InfrastructureSecretsGuard implements EnvironmentPostProcessor, Ordered {

    /** Après le chargement d'application.yml et des variables d'environnement. */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    /**
     * Mêmes secrets, nommés par Spring Boot lui-même : une variable comme
     * SPRING_DATASOURCE_PASSWORD contournerait sinon le contrôle des fichiers.
     */
    static final List<String> SPRING_SECRET_VARIABLES = List.of(
            "SPRING_DATASOURCE_PASSWORD", "SPRING_DATA_REDIS_PASSWORD", "SPRING_RABBITMQ_PASSWORD",
            "SPRING_MAIL_PASSWORD", "LABECO_ASSISTANT_API_KEY", "LABECO_SERVICE_TOKENS_CLIENT_SECRET");

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        requireSecretsFromFiles(environment);
        check(environment);
    }

    /**
     * Hors développement et test, un secret ne passe jamais par une variable
     * d'environnement en clair (visible par « docker inspect » et
     * /proc/&lt;pid&gt;/environ) : il est lu dans un fichier monté, X_FILE
     * ({@link SecretFiles}, secrets Docker Compose).
     */
    static void requireSecretsFromFiles(ConfigurableEnvironment environment) {
        if (DeploymentGuard.isDevelopmentOrTest(environment)) {
            return;
        }
        PropertySource<?> variables = environment.getPropertySources()
                .get(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        if (variables == null) {
            return;
        }
        List<String> exposed = new ArrayList<>();
        for (String name : SecretFiles.SETTINGS) {
            if (hasValue(variables, name)) {
                exposed.add(name + " (utiliser " + name + SecretFiles.FILE_SUFFIX + ")");
            }
        }
        for (String name : SPRING_SECRET_VARIABLES) {
            if (hasValue(variables, name)) {
                exposed.add(name);
            }
        }
        if (!exposed.isEmpty()) {
            DeploymentGuard.requireDevelopmentOrTest(environment, "secret(s) en variable d'environnement en clair : "
                    + String.join(", ", exposed) + ". Montez-les en fichier (secrets Docker, /run/secrets/)");
        }
    }

    private static boolean hasValue(PropertySource<?> source, String name) {
        Object value = source.getProperty(name);
        return value != null && !value.toString().isBlank();
    }

    static void check(Environment environment) {
        if (DeploymentGuard.isDevelopmentOrTest(environment)) {
            return;
        }
        if (configured(environment, "spring.datasource.url")) {
            DeploymentGuard.requireStrongSecret(environment, "DB_PASSWORD (spring.datasource.password)",
                    environment.getProperty("spring.datasource.password"));
        }
        if (configured(environment, "spring.data.redis.host") || configured(environment, "spring.data.redis.url")) {
            DeploymentGuard.requireStrongSecret(environment, "REDIS_PASSWORD (spring.data.redis.password)",
                    environment.getProperty("spring.data.redis.password"));
        }
        if (configured(environment, "spring.rabbitmq.host") || configured(environment, "spring.rabbitmq.addresses")) {
            DeploymentGuard.requireNonDefaultUser(environment, "RABBITMQ_USER (spring.rabbitmq.username)",
                    environment.getProperty("spring.rabbitmq.username"));
            DeploymentGuard.requireStrongSecret(environment, "RABBITMQ_PASSWORD (spring.rabbitmq.password)",
                    environment.getProperty("spring.rabbitmq.password"));
        }
    }

    private static boolean configured(Environment environment, String property) {
        String value = environment.getProperty(property);
        return value != null && !value.isBlank();
    }
}
