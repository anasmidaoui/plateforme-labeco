package ma.labeco.identity.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.TokenFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtException;

/**
 * Démarrage de la vraie configuration de sécurité d'identity-service selon la
 * clé RSA disponible, en production : sans clé, aucun démarrage ; avec elle,
 * un seul encodeur et un seul vérificateur, tous deux RS256.
 */
class SigningKeyStartupTest {

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class,
                    DispatcherServletAutoConfiguration.class, WebMvcAutoConfiguration.class,
                    SecurityAutoConfiguration.class))
            .withUserConfiguration(SecurityConfig.class)
            .withPropertyValues("labeco.environment=production");

    @Test
    void sansClePriveeEnProductionIdentityNeDemarrePas() {
        runner.run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause()
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("JWT_RSA_PRIVATE_KEY_PATH")
                    .hasMessageContaining("production");
        });
    }

    @Test
    void avecSaClePriveeIdentitySigneEtVerifieUniquementEnRs256() {
        runner.withPropertyValues("labeco.jwt.rsa.private-key-path=" + TokenFixtures.identityPrivateKeyFile())
                .run(context -> {
                    assertThat(context).hasNotFailed()
                            .hasSingleBean(JwtEncoder.class)
                            .hasSingleBean(JwtDecoder.class);
                    IdentitySigningKey key = context.getBean(IdentitySigningKey.class);
                    assertThat(key.isTemporary()).isFalse();
                    assertThat(context.getBean(JwtEncoder.class)).isSameAs(key.encoder());

                    JwtDecoder sessions = context.getBean(JwtDecoder.class);
                    assertThat(sessions.decode(TokenFixtures.sign(TokenFixtures.adminClaims()))
                            .getClaimAsString(JwtKeys.ROLE_CLAIM)).isEqualTo("admin");
                    assertThatThrownBy(() -> sessions.decode(TokenFixtures.signHs256(
                            TokenFixtures.OLD_HS256_DEV_SECRET, TokenFixtures.adminClaims())))
                            .isInstanceOf(JwtException.class);
                });
    }
}
