package ma.labeco.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.mock.env.MockEnvironment;

/** Secrets d'infrastructure de chaque service : contrôlés hors développement, avant tout démarrage. */
class InfrastructureSecretsGuardTest {

    private static final String STRONG = "9f2c4e71b8a05d36c1e4f7a2";

    private static MockEnvironment production() {
        return new MockEnvironment().withProperty(DeploymentGuard.ENVIRONMENT_PROPERTY, "production");
    }

    @Test
    void enDeveloppementRienNEstExigeCommeAvant() {
        MockEnvironment development = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://postgres:5432/labeco_order")
                .withProperty("spring.datasource.password", "labeco")
                .withProperty("spring.data.redis.host", "redis");
        assertThatCode(() -> InfrastructureSecretsGuard.check(development)).doesNotThrowAnyException();
    }

    @Test
    void unServiceSansBaseNiRedisNiRabbitmqNEstPasConcerne() {
        assertThatCode(() -> InfrastructureSecretsGuard.check(production())).doesNotThrowAnyException();
    }

    @Test
    void enProductionLeMotDePasseDeLaBaseParDefautEstRefuse() {
        MockEnvironment env = production()
                .withProperty("spring.datasource.url", "jdbc:postgresql://postgres:5432/labeco_order")
                .withProperty("spring.datasource.password", "labeco");
        assertThatThrownBy(() -> InfrastructureSecretsGuard.check(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DB_PASSWORD");

        env.setProperty("spring.datasource.password", STRONG);
        assertThatCode(() -> InfrastructureSecretsGuard.check(env)).doesNotThrowAnyException();
    }

    @Test
    void enProductionRedisSansAuthentificationEstRefuse() {
        MockEnvironment env = production().withProperty("spring.data.redis.host", "redis");
        assertThatThrownBy(() -> InfrastructureSecretsGuard.check(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("REDIS_PASSWORD")
                .hasMessageContaining("est vide");

        env.setProperty("spring.data.redis.password", STRONG);
        assertThatCode(() -> InfrastructureSecretsGuard.check(env)).doesNotThrowAnyException();
    }

    @Test
    void enProductionUnServiceQuiAdopteraRabbitmqDevraAvoirDesIdentifiantsSurs() {
        MockEnvironment env = production()
                .withProperty("spring.rabbitmq.host", "rabbitmq")
                .withProperty("spring.rabbitmq.username", "guest")
                .withProperty("spring.rabbitmq.password", STRONG);
        assertThatThrownBy(() -> InfrastructureSecretsGuard.check(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("RABBITMQ_USER");

        env.setProperty("spring.rabbitmq.username", "labeco-broker");
        env.setProperty("spring.rabbitmq.password", "guest");
        assertThatThrownBy(() -> InfrastructureSecretsGuard.check(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("RABBITMQ_PASSWORD");

        env.setProperty("spring.rabbitmq.password", STRONG);
        assertThatCode(() -> InfrastructureSecretsGuard.check(env)).doesNotThrowAnyException();
    }

    private static StandardEnvironment withVariables(String environmentName, Map<String, Object> variables) {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                        variables));
        env.getPropertySources().addFirst(new MapPropertySource("test",
                Map.of(DeploymentGuard.ENVIRONMENT_PROPERTY, environmentName)));
        return env;
    }

    @Test
    void enProductionUnSecretEnVariableDEnvironnementEnClairEstRefuseSansEtreCite() {
        for (String variable : new String[] {"DB_PASSWORD", "REDIS_PASSWORD", "CATALOG_SERVICE_SECRET",
                "ORDER_SERVICE_SECRET_HASH", "MAIL_PASSWORD", "GEMINI_API_KEY", "SPRING_DATASOURCE_PASSWORD",
                "SPRING_MAIL_PASSWORD"}) {
            StandardEnvironment env = withVariables("production", Map.of(variable, STRONG));
            assertThatThrownBy(() -> InfrastructureSecretsGuard.requireSecretsFromFiles(env))
                    .as(variable)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(variable)
                    .hasMessageContaining("variable d'environnement en clair")
                    .hasMessageNotContaining(STRONG);
        }
    }

    @Test
    void enProductionLeMemeSecretParFichierEstAccepte() {
        StandardEnvironment env = withVariables("production",
                Map.of("DB_PASSWORD_FILE", "/run/secrets/postgres_password", "DB_URL", "jdbc:postgresql://x/y"));
        assertThatCode(() -> InfrastructureSecretsGuard.requireSecretsFromFiles(env)).doesNotThrowAnyException();
    }

    @Test
    void enDeveloppementLesVariablesEnClairRestentPermises() {
        StandardEnvironment env = withVariables("development", Map.of("DB_PASSWORD", "labeco",
                "GEMINI_API_KEY", STRONG));
        assertThatCode(() -> InfrastructureSecretsGuard.requireSecretsFromFiles(env)).doesNotThrowAnyException();
    }

    @Configuration(proxyBeanMethods = false)
    static class EmptyService {
    }

    /** Déclaré dans META-INF/spring.factories : tout service l'a, sans rien configurer. */
    @Test
    void unVraiDemarrageEnProductionAvecLeMotDePasseParDefautEchoueAvantLeContexte() {
        SpringApplicationBuilder service = new SpringApplicationBuilder(EmptyService.class)
                .web(WebApplicationType.NONE)
                .properties("labeco.environment=production",
                        "spring.datasource.url=jdbc:postgresql://postgres:5432/labeco_order",
                        "spring.datasource.password=labeco");

        assertThatThrownBy(service::run)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DB_PASSWORD");
    }

    @Test
    void unVraiDemarrageEnProductionAvecUnMotDePasseSurReussit() {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(EmptyService.class)
                .web(WebApplicationType.NONE)
                .properties("labeco.environment=production",
                        "spring.datasource.url=jdbc:postgresql://postgres:5432/labeco_order",
                        "spring.datasource.password=" + STRONG)
                .run()) {
            assertThat(context.isActive()).isTrue();
        }
    }
}
