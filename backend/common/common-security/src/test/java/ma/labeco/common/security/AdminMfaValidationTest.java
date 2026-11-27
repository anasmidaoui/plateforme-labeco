package ma.labeco.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

/**
 * Sessions d'administrateur : valables seulement avec la preuve d'une
 * authentification multifacteur (amr « mfa », auth_time), vérifiée par le
 * décodeur des sessions que TOUS les services utilisent.
 */
class AdminMfaValidationTest {

    private static final JwtDecoder SESSIONS = TokenFixtures.publicKeys().sessions();

    private static String sign(JwtClaimsSet.Builder claims) {
        return TokenFixtures.sign(claims);
    }

    @Test
    void administrateurAvecMfaAccepte() {
        Jwt jwt = SESSIONS.decode(sign(TokenFixtures.adminClaims()));
        assertThat(JwtKeys.methods(jwt)).containsExactly("pwd", "otp", "mfa");
        assertThat(JwtKeys.provesMultiFactor(jwt)).isTrue();
        assertThat(authorities(jwt)).containsExactly("ROLE_ADMIN");
    }

    @Test
    void administrateurMotDePasseSeulRefuse() {
        assertThatThrownBy(() -> SESSIONS.decode(sign(TokenFixtures.adminClaimsWithoutMfa())))
                .isInstanceOf(JwtException.class)
                .hasMessageContaining("sans authentification multifacteur");
    }

    @Test
    void administrateurSansAmrRefuse() {
        String token = sign(TokenFixtures.adminClaims().claims(claims -> claims.remove(JwtKeys.AMR_CLAIM)));
        assertThatThrownBy(() -> SESSIONS.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void administrateurAvecAuthTimeDansLeFuturRefuse() {
        String token = sign(TokenFixtures.adminClaims()
                .claim(JwtKeys.AUTH_TIME_CLAIM, Instant.now().plus(Duration.ofHours(1)).getEpochSecond()));
        assertThatThrownBy(() -> SESSIONS.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void chaqueVarianteRefuseeDeLaSessionAdministrateurEstRefusee() {
        for (TokenFixtures.Rejected rejected : TokenFixtures.rejectedSessions(TokenFixtures.adminClaims().build())) {
            assertThatThrownBy(() -> SESSIONS.decode(rejected.token())).as(rejected.reason())
                    .isInstanceOf(JwtException.class);
        }
    }

    @Test
    void clientSansAmrToujoursAccepte() {
        // Sessions de la boutique émises avant le MFA : encore valables jusqu'à leur expiration.
        String old = sign(TokenFixtures.clientClaims(7).claims(claims -> {
            claims.remove(JwtKeys.AMR_CLAIM);
            claims.remove(JwtKeys.AUTH_TIME_CLAIM);
        }));
        Jwt jwt = SESSIONS.decode(old);
        assertThat(authorities(jwt)).containsExactly("ROLE_CLIENT");
        assertThat(SESSIONS.decode(sign(TokenFixtures.clientClaims(7))).getClaimAsString("role")).isEqualTo("client");
    }

    @Test
    void sansPreuveMfaLeRoleAdminNeDonneAucuneAutorite() {
        // Défense en profondeur : même un décodeur qui n'appliquerait pas le validateur.
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "RS256").subject("s")
                .claim(JwtKeys.ROLE_CLAIM, "admin").claim(JwtKeys.AMR_CLAIM, List.of("pwd")).build();
        assertThat(authorities(jwt)).isEmpty();
    }

    @Test
    void jetonsDeServiceNonConcernes() {
        Jwt service = TokenFixtures.publicKeys().services(ServiceNames.PRICING).decode(sign(
                TokenFixtures.serviceClaims(ServiceNames.CATALOG, ServiceNames.PRICING,
                        ServicePermission.PRICING_READ.name())));
        assertThat(JwtKeys.adminMfaValidator().validate(service).hasErrors()).isFalse();
    }

    private static List<String> authorities(Jwt jwt) {
        return JwtKeys.roleAuthorities().convert(jwt).stream().map(GrantedAuthority::getAuthority).toList();
    }
}
