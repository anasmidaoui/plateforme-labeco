package ma.labeco.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class DeploymentGuardTest {

    private static MockEnvironment env(String value) {
        MockEnvironment environment = new MockEnvironment();
        if (value != null) {
            environment.setProperty(DeploymentGuard.ENVIRONMENT_PROPERTY, value);
        }
        return environment;
    }

    @Test
    void lEnvironnementVautDeveloppementParDefautEtSeLitSansEspacesNiMajuscules() {
        assertThat(DeploymentGuard.isProduction(env(null))).isFalse();
        assertThat(DeploymentGuard.isDevelopmentOrTest(env(null))).isTrue();
        assertThat(DeploymentGuard.isProduction(env(" Production "))).isTrue();
    }

    @Test
    void uneCleDeSignatureTemporaireNEstTolereeQuEnDeveloppementEtEnTest() {
        assertThatCode(() -> DeploymentGuard.requirePersistentSigningKey(env(null), "JWT_RSA_PRIVATE_KEY_PATH"))
                .doesNotThrowAnyException();
        assertThatCode(() -> DeploymentGuard.requirePersistentSigningKey(env(" Test "), "JWT_RSA_PRIVATE_KEY_PATH"))
                .doesNotThrowAnyException();
    }

    @Test
    void enDeveloppementEtEnTestUnSecretDInfrastructureParDefautEstTolere() {
        for (String environment : new String[] {null, "development", "test"}) {
            for (String secret : new String[] {"labeco", "", null, "dev-only-redis-password"}) {
                assertThatCode(() -> DeploymentGuard.requireStrongSecret(env(environment), "DB_PASSWORD", secret))
                        .as(environment + " / " + secret)
                        .doesNotThrowAnyException();
            }
        }
    }

    @Test
    void horsDeveloppementUnSecretDInfrastructureFaibleBloqueLeDemarrageSansEtreCite() {
        String[][] refused = {
            {"", "est vide"},
            {"   ", "est vide"},
            {"labeco", "connu de tous"},
            {"Postgres", "connu de tous"},
            {"GUEST", "connu de tous"},
            {"admin", "connu de tous"},
            {"dev-only-redis-password", "valeur de developpement"},
            {"Abc123xyz", "moins de 16"},
        };
        for (String environment : new String[] {"production", "recette"}) {
            for (String[] weak : refused) {
                assertThatThrownBy(() -> DeploymentGuard.requireStrongSecret(env(environment), "DB_PASSWORD", weak[0]))
                        .as(environment + " / " + weak[0])
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("DB_PASSWORD")
                        .hasMessageContaining(weak[1])
                        .satisfies(e -> {
                            if (!weak[0].isBlank()) {
                                assertThat(e.getMessage()).doesNotContain(weak[0]);
                            }
                        });
            }
            assertThatThrownBy(() -> DeploymentGuard.requireStrongSecret(env(environment), "DB_PASSWORD", null))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void horsDeveloppementUnSecretLongEtInconnuEstAccepte() {
        assertThatCode(() -> DeploymentGuard.requireStrongSecret(env("production"), "DB_PASSWORD",
                "9f2c4e71b8a05d36c1e4f7a2"))
                .doesNotThrowAnyException();
    }

    @Test
    void horsDeveloppementLIdentifiantGuestDeRabbitmqEstRefuse() {
        assertThatThrownBy(() -> DeploymentGuard.requireNonDefaultUser(env("production"), "RABBITMQ_USER", " Guest "))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("RABBITMQ_USER");
        assertThatThrownBy(() -> DeploymentGuard.requireNonDefaultUser(env("production"), "RABBITMQ_USER", ""))
                .isInstanceOf(IllegalStateException.class);
        assertThatCode(() -> DeploymentGuard.requireNonDefaultUser(env("production"), "RABBITMQ_USER", "labeco-broker"))
                .doesNotThrowAnyException();
        assertThatCode(() -> DeploymentGuard.requireNonDefaultUser(env("development"), "RABBITMQ_USER", "guest"))
                .doesNotThrowAnyException();
    }

    @Test
    void desDonneesDeDemonstrationNeSontTolereesQuEnDeveloppementEtEnTest() {
        for (String environment : new String[] {null, "development", " TEST "}) {
            assertThatCode(() -> DeploymentGuard.requireNoDemoData(env(environment), "LABECO_DEMO_DATA vaut true"))
                    .as(String.valueOf(environment))
                    .doesNotThrowAnyException();
        }
        for (String environment : new String[] {"production", "recette", "prod", ""}) {
            assertThatThrownBy(() -> DeploymentGuard.requireNoDemoData(env(environment), "LABECO_DEMO_DATA vaut true"))
                    .as(environment)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("LABECO_DEMO_DATA vaut true")
                    .hasMessageContaining("demonstration")
                    // Le message guide l'exploitant sans citer aucun identifiant.
                    .hasMessageNotContaining("labeco.ma");
        }
    }

    @Test
    void horsDeveloppementEtTestUneCleTemporaireBloqueLeDemarrage() {
        // La production, mais aussi tout nom non prévu : recette, faute de frappe.
        for (String environment : new String[] {"production", "staging", "prod", ""}) {
            assertThatThrownBy(() -> DeploymentGuard.requirePersistentSigningKey(env(environment),
                    "JWT_RSA_PRIVATE_KEY_PATH"))
                    .as(environment)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("JWT_RSA_PRIVATE_KEY_PATH");
        }
    }
}
