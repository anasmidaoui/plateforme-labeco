package ma.labeco.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mock.env.MockEnvironment;

class DeploymentGuardTest {

    private static final Logger log = LoggerFactory.getLogger(DeploymentGuardTest.class);
    private static final JwtProperties DEV_SECRET =
            new JwtProperties("dev-only-labeco-jwt-secret-change-me-in-production", Duration.ofHours(8));
    private static final JwtProperties REAL_SECRET =
            new JwtProperties("Qx7v2-un-vrai-secret-de-production-tire-au-hasard", Duration.ofHours(8));

    private static MockEnvironment env(String value) {
        MockEnvironment environment = new MockEnvironment();
        if (value != null) {
            environment.setProperty(DeploymentGuard.ENVIRONMENT_PROPERTY, value);
        }
        return environment;
    }

    @Test
    void horsProductionLeSecretDeDeveloppementEstToleree() {
        assertThat(DeploymentGuard.isProduction(env(null))).isFalse();
        assertThatCode(() -> DeploymentGuard.requireRealJwtSecret(env(null), DEV_SECRET, log))
                .doesNotThrowAnyException();
    }

    @Test
    void enProductionLeSecretDeDeveloppementBloqueLeDemarrage() {
        assertThatThrownBy(() -> DeploymentGuard.requireRealJwtSecret(env("production"), DEV_SECRET, log))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
    }

    @Test
    void enProductionUnVraiSecretPasse() {
        assertThatCode(() -> DeploymentGuard.requireRealJwtSecret(env(" Production "), REAL_SECRET, log))
                .doesNotThrowAnyException();
    }
}
