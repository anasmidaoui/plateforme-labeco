package ma.labeco.common.security;

import static ma.labeco.common.security.ServiceNames.CATALOG;
import static ma.labeco.common.security.ServiceNames.PRICING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/** Câblage de la vérification chez un service autre qu'identity-service. */
class JwksVerificationConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
            .withUserConfiguration(JwksVerificationConfig.class);

    @Test
    void leSeulVerificateurDuServiceLitLesSessionsRs256DuJwksDIdentity() {
        // Rien d'autre que l'adresse du JWKS : ni secret, ni clé privée.
        runner.withPropertyValues(JwksVerificationConfig.JWK_SET_URI + "=" + TokenFixtures.jwksUri())
                .run(context -> {
                    assertThat(context).hasSingleBean(JwtDecoder.class).hasSingleBean(IdentityPublicKeys.class);
                    JwtDecoder decoder = context.getBean(JwtDecoder.class);

                    assertThat(decoder.decode(TokenFixtures.sign(TokenFixtures.adminClaims()))
                            .getClaimAsString(JwtKeys.ROLE_CLAIM)).isEqualTo("admin");
                    assertThat(decoder.decode(TokenFixtures.sign(TokenFixtures.clientClaims(4L)))
                            .getClaimAsString(JwtKeys.ROLE_CLAIM)).isEqualTo("client");
                    // Ni jeton de service, ni ancienne session HS256.
                    assertThatThrownBy(() -> decoder.decode(TokenFixtures.sign(
                            TokenFixtures.serviceClaims(CATALOG, PRICING, "pricing:read"))))
                            .isInstanceOf(BadJwtException.class);
                    assertThatThrownBy(() -> decoder.decode(TokenFixtures.signHs256(
                            TokenFixtures.OLD_HS256_DEV_SECRET, TokenFixtures.adminClaims())))
                            .isInstanceOf(BadJwtException.class);
                });
    }

    @Test
    void sansAdresseDeJwksValideLeServiceNeDemarrePas() {
        runner.run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues(JwksVerificationConfig.JWK_SET_URI + "=file:///etc/passwd")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseInstanceOf(IllegalArgumentException.class)
                        .rootCause().hasMessageContaining("JWKS"));
    }
}
