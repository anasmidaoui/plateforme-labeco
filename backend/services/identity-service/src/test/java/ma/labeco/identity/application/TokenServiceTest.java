package ma.labeco.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.security.interfaces.RSAPrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.JwtProperties;
import ma.labeco.common.security.RsaKeys;
import ma.labeco.common.security.TokenFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Sessions des personnes : signées RS256 par la clé d'identity-service, puis
 * vérifiées comme le font les autres services, avec les seules clés publiques.
 * Clé de test, jamais celle d'un déploiement.
 */
class TokenServiceTest {

    /** Méthodes d'une connexion d'administrateur complète : mot de passe puis TOTP. */
    private static final List<String> MFA = List.of("pwd", "otp", "mfa");

    private static final UUID SUBJECT = UUID.fromString("3f1c2b9e-0d7a-4c5e-9b1f-2a6d8e4c7b10");
    private static final RSAKey SIGNING_KEY =
            RsaKeys.signingKey((RSAPrivateKey) TokenFixtures.IDENTITY_KEYS.getPrivate());

    /** Vérificateur des sessions des autres services, sur les clés publiées par identity-service. */
    private static final JwtDecoder SESSIONS = TokenFixtures.publicKeys().sessions();

    /** Durées par défaut de labeco.jwt : 8 h pour un client, 2 h pour un administrateur. */
    private static JwtProperties defaultDurations() {
        return new JwtProperties(null, null);
    }

    private static TokenService serviceAt(Instant now) {
        return new TokenService(JwtKeys.encoder(SIGNING_KEY), defaultDurations(), Clock.fixed(now, ZoneOffset.UTC));
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.SECONDS);
    }

    @Test
    void emetUneSessionRs256SigneeSousLeKidPublieAvecLesClaimsDeToujours() {
        Instant now = now();
        TokenService.IssuedToken token = serviceAt(now).issue(SUBJECT, "client@labeco.ma", "client", 7L);

        Jwt jwt = SESSIONS.decode(token.value());

        assertThat(jwt.getHeaders()).containsEntry("alg", "RS256").containsEntry("typ", "JWT")
                .containsEntry("kid", SIGNING_KEY.getKeyID());
        assertThat(jwt.getClaimAsString("iss")).isEqualTo(JwtKeys.ISSUER);
        assertThat(jwt.getSubject()).isEqualTo(SUBJECT.toString());
        assertThat(jwt.getClaimAsString(JwtKeys.ROLE_CLAIM)).isEqualTo("client");
        assertThat(jwt.getClaimAsString(JwtKeys.EMAIL_CLAIM)).isEqualTo("client@labeco.ma");
        assertThat(((Number) jwt.getClaim(JwtKeys.ORG_CLAIM)).longValue()).isEqualTo(7L);
        assertThat(jwt.getIssuedAt()).isEqualTo(now);
        assertThat(jwt.getExpiresAt()).isEqualTo(now.plus(Duration.ofHours(8)));
        assertThat(token.expiresAt()).isEqualTo(now.plus(Duration.ofHours(8)));
        // Les claims d'avant, et la seule audience en plus : elle marque une session.
        assertThat(jwt.getAudience()).containsExactly(JwtKeys.SESSION_AUDIENCE);
        assertThat(jwt.getClaims().keySet())
                .containsExactlyInAnyOrder("iss", "sub", "aud", "iat", "exp", "email", "role", "org", "amr", "auth_time");
        // Un client : mot de passe seul, authentifié à l'instant de l'émission.
        assertThat(JwtKeys.methods(jwt)).containsExactly("pwd");
        assertThat(((Number) jwt.getClaim(JwtKeys.AUTH_TIME_CLAIM)).longValue()).isEqualTo(now.getEpochSecond());
    }

    @Test
    void uneSessionAdministrateurProuveLeMfa() {
        Instant now = now();
        Jwt jwt = SESSIONS.decode(serviceAt(now).issue(SUBJECT, "admin@labeco.ma", "admin", null, MFA).value());

        assertThat(JwtKeys.methods(jwt)).containsExactly("pwd", "otp", "mfa");
        assertThat(JwtKeys.provesMultiFactor(jwt)).isTrue();
        assertThat(((Number) jwt.getClaim(JwtKeys.AUTH_TIME_CLAIM)).longValue()).isEqualTo(now.getEpochSecond());
    }

    @Test
    void aucuneSessionAdministrateurSansMfa() {
        assertThatThrownBy(() -> serviceAt(now()).issue(SUBJECT, "admin@labeco.ma", "admin", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("multifacteur");
        assertThatThrownBy(() -> serviceAt(now()).issue(SUBJECT, "admin@labeco.ma", "admin", null, List.of("pwd", "otp")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void lesDureesDeSessionNeChangentPasHuitHeuresClientDeuxHeuresAdministrateur() {
        Instant now = now();

        assertThat(serviceAt(now).issue(SUBJECT, "client@labeco.ma", "client", 7L).expiresAt())
                .isEqualTo(now.plus(Duration.ofHours(8)));
        assertThat(serviceAt(now).issue(SUBJECT, "admin@labeco.ma", "admin", null, MFA).expiresAt())
                .isEqualTo(now.plus(Duration.ofHours(2)));
    }

    @Test
    void unAdministrateurNePorteAucunLaboratoire() {
        Jwt jwt = SESSIONS.decode(serviceAt(now()).issue(SUBJECT, "admin@labeco.ma", "admin", null, MFA).value());

        assertThat(jwt.hasClaim(JwtKeys.ORG_CLAIM)).isFalse();
        assertThat(JwtKeys.roleAuthorities().convert(jwt))
                .extracting(authority -> authority.getAuthority())
                .containsExactly("ROLE_ADMIN");
    }

    @Test
    void refuseUneSessionExpiree() {
        String expired = serviceAt(Instant.now().minus(Duration.ofHours(9)))
                .issue(SUBJECT, "client@labeco.ma", "client", 7L).value();

        assertThatThrownBy(() -> SESSIONS.decode(expired)).isInstanceOf(JwtException.class);
    }

    @Test
    void refuseUneSessionSigneeParUneAutreCle() {
        RSAKey forgerKey = RsaKeys.signingKey((RSAPrivateKey) TokenFixtures.generate().getPrivate());
        String forged = new TokenService(JwtKeys.encoder(forgerKey), defaultDurations(), Clock.systemUTC())
                .issue(SUBJECT, "admin@labeco.ma", "admin", null, MFA).value();

        assertThatThrownBy(() -> SESSIONS.decode(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    void aucuneSessionNEstPlusSigneeEnHs256() throws Exception {
        String session = serviceAt(now()).issue(SUBJECT, "client@labeco.ma", "client", 7L).value();

        assertThat(SignedJWT.parse(session).getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.RS256);
        // L'ancien secret de développement ne vérifie plus aucune session.
        NimbusJwtDecoder oldHs256 = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(
                        TokenFixtures.OLD_HS256_DEV_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
                .macAlgorithm(MacAlgorithm.HS256).build();
        assertThatThrownBy(() -> oldHs256.decode(session)).isInstanceOf(JwtException.class);
    }

    @Test
    void uneSessionNOuvreAucuneRouteDeService() {
        String admin = serviceAt(now()).issue(SUBJECT, "admin@labeco.ma", "admin", null, MFA).value();

        assertThatThrownBy(() -> TokenFixtures.publicKeys().services("pricing-service").decode(admin))
                .isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> TokenFixtures.publicKeys().services("inventory-service").decode(admin))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void aucuneSessionNEstEmisePourUnRoleQuiNEstPasCeluiDUnePersonne() {
        for (String role : new String[] {"service", "superadmin", "", null}) {
            assertThatThrownBy(() -> serviceAt(now()).issue(SUBJECT, "x@labeco.ma", role, null))
                    .as(String.valueOf(role))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
