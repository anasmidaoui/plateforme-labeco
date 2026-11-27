package ma.labeco.cart.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

/**
 * Authentification Redis de cart-service, avec son vrai application.yml :
 * REDIS_PASSWORD devient spring.data.redis.password, et en production un
 * Redis sans mot de passe (ou avec celui de développement) arrête le service
 * avant toute connexion (InfrastructureSecretsGuard, common-security).
 */
class RedisPasswordStartupTest {

    private static final String STRONG = "4b1d9e07c3a2f856e9d0b7c1";

    @Configuration(proxyBeanMethods = false)
    static class NoRedisConnection {
    }

    private static SpringApplicationBuilder cart(String... properties) {
        return new SpringApplicationBuilder(NoRedisConnection.class)
                .web(WebApplicationType.NONE)
                .properties(properties);
    }

    @Test
    void enProductionSansMotDePasseRedisLeServiceNeDemarrePas() {
        // Sans REDIS_PASSWORD, la valeur de développement d'application.yml : refusée.
        assertThatThrownBy(() -> cart("labeco.environment=production").run())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("REDIS_PASSWORD")
                .hasMessageContaining("valeur de developpement");
        assertThatThrownBy(() -> cart("labeco.environment=production", "REDIS_PASSWORD=").run())  // gitleaks:allow
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("REDIS_PASSWORD");
    }

    @Test
    void enProductionLeMotDePasseDeDeveloppementEstRefuse() {
        assertThatThrownBy(() -> cart("labeco.environment=production",
                "REDIS_PASSWORD=dev-only-redis-password").run())  // gitleaks:allow
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("REDIS_PASSWORD");
    }

    @Test
    void leMotDePasseConfigurePasseASpringDataRedis() {
        try (ConfigurableApplicationContext context = cart("labeco.environment=production",
                "REDIS_PASSWORD=" + STRONG).run()) {
            assertThat(context.getEnvironment().getProperty("spring.data.redis.password")).isEqualTo(STRONG);
            assertThat(context.getEnvironment().getProperty("spring.data.redis.host")).isEqualTo("localhost");
        }
    }

    @Test
    void enDeveloppementLeMotDePasseDuRedisDeDeveloppementSuffit() {
        try (ConfigurableApplicationContext context = cart().run()) {
            assertThat(context.getEnvironment().getProperty("spring.data.redis.password"))
                    .isEqualTo("dev-only-redis-password");
        }
    }
}
