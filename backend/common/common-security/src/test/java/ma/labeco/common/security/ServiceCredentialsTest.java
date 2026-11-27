package ma.labeco.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mock.env.MockEnvironment;

/** Secret qu'un service présente à identity-service, d'après sa configuration. */
class ServiceCredentialsTest {

    private static final Logger log = LoggerFactory.getLogger(ServiceCredentialsTest.class);

    private static MockEnvironment environment(String name) {
        MockEnvironment environment = new MockEnvironment();
        if (name != null) {
            environment.setProperty(DeploymentGuard.ENVIRONMENT_PROPERTY, name);
        }
        return environment;
    }

    @Test
    void unVraiSecretEstRetenuPartout() {
        ServiceCredentials credentials = ServiceCredentials.resolve("catalog-service", " un-vrai-secret-tire-au-hasard ",
                "CATALOG_SERVICE_SECRET", environment("production"), log);

        assertThat(credentials.secret()).isEqualTo("un-vrai-secret-tire-au-hasard");
        assertThat(credentials.toString()).doesNotContain("un-vrai-secret");
    }

    @Test
    void sansSecretLeDeveloppementUtiliseLeSecretDeDeveloppement() {
        ServiceCredentials credentials = ServiceCredentials.resolve("catalog-service", "", "CATALOG_SERVICE_SECRET",
                environment(null), log);

        assertThat(credentials.secret()).isEqualTo(ServiceCredentials.developmentSecret("catalog-service"))
                .startsWith(ServiceCredentials.DEVELOPMENT_SECRET_PREFIX);
    }

    @Test
    void horsDeveloppementSansVraiSecretLeServiceNeDemarrePas() {
        for (String secret : new String[] {null, " ", ServiceCredentials.developmentSecret("catalog-service")}) {
            for (String name : new String[] {"production", "staging"}) {
                assertThatThrownBy(() -> ServiceCredentials.resolve("catalog-service", secret,
                        "CATALOG_SERVICE_SECRET", environment(name), log))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("CATALOG_SERVICE_SECRET");
            }
        }
    }

    @Test
    void horsDeveloppementUnSecretFaibleOuConnuEstRefuseSansEtreCite() {
        for (String weak : new String[] {"labeco", "secret", "court-123", "Password"}) {
            assertThatThrownBy(() -> ServiceCredentials.resolve("order-service", weak, "ORDER_SERVICE_SECRET",
                    environment("production"), log))
                    .as(weak)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("ORDER_SERVICE_SECRET")
                    .hasMessageNotContaining(weak);
        }
    }
}
