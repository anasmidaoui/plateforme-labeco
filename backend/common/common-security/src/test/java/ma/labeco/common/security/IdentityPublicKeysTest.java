package ma.labeco.common.security;

import static ma.labeco.common.security.ServiceNames.CATALOG;
import static ma.labeco.common.security.ServiceNames.INVENTORY;
import static ma.labeco.common.security.ServiceNames.PRICING;
import static ma.labeco.common.security.TokenFixtures.JWKS_PATH;
import static ma.labeco.common.security.TokenFixtures.adminClaims;
import static ma.labeco.common.security.TokenFixtures.clientClaims;
import static ma.labeco.common.security.TokenFixtures.serviceClaims;
import static ma.labeco.common.security.TokenFixtures.sign;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.nimbusds.jose.jwk.JWKSet;
import java.security.KeyPair;
import java.security.interfaces.RSAPrivateKey;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

/**
 * Vérification des deux catégories de jetons, sessions et jetons de service,
 * par les clés publiques d'identity-service lues dans un JWKS publié par un
 * vrai serveur HTTP local. Clés de test, jamais celles d'un déploiement.
 */
class IdentityPublicKeysTest {

    private static final KeyPair CURRENT = TokenFixtures.IDENTITY_KEYS;
    private static final KeyPair NEXT = TokenFixtures.generate();
    private static final KeyPair FORGER = TokenFixtures.generate();

    /** Sans limite de relecture ni tolérance de panne : chaque cas se lit sans attendre. */
    private static final JwksSettings IMMEDIATE = new JwksSettings(Duration.ofMinutes(5), Duration.ofSeconds(5),
            Duration.ZERO, Duration.ZERO, Duration.ofSeconds(2), Duration.ofSeconds(2));

    /** Vérificateur des sessions sur le JWKS partagé des tests, réglages de production. */
    private static final JwtDecoder SESSIONS = IdentityPublicKeys.jwks(TokenFixtures.jwksUri()).sessions();

    private FakeIdentity identity;

    @AfterEach
    void stop() {
        if (identity != null) {
            identity.close();
        }
    }

    private IdentityPublicKeys keys(JwksSettings settings) {
        return IdentityPublicKeys.jwks(identity.url() + JWKS_PATH, settings);
    }

    private static String catalogToken(KeyPair keys) {
        return sign(keys, serviceClaims(CATALOG, PRICING, "pricing:read"));
    }

    private long jwksReads() {
        return identity.requests().stream().filter(request -> JWKS_PATH.equals(request.path())).count();
    }

    // --- Sessions ------------------------------------------------------------------

    @Test
    void uneSessionClientOuAdminEstAccepteeAvecSesClaims() {
        Jwt client = SESSIONS.decode(sign(clientClaims(7L)));
        Jwt admin = SESSIONS.decode(sign(adminClaims()));

        assertThat(client.getHeaders()).containsEntry("alg", "RS256").containsEntry("typ", "JWT").containsKey("kid");
        assertThat(client.getClaimAsString(JwtKeys.ROLE_CLAIM)).isEqualTo("client");
        assertThat(client.<Object>getClaim(JwtKeys.ORG_CLAIM)).isEqualTo(7L);
        assertThat(client.getClaimAsString(JwtKeys.EMAIL_CLAIM)).isEqualTo("client@labo.test");
        assertThat(admin.getClaimAsString(JwtKeys.ROLE_CLAIM)).isEqualTo("admin");
        assertThat(admin.getAudience()).containsExactly(JwtKeys.SESSION_AUDIENCE);
    }

    static Stream<TokenFixtures.Rejected> refusedSessions() {
        return Stream.concat(TokenFixtures.rejectedSessions(adminClaims().build()).stream(),
                TokenFixtures.rejectedSessions(clientClaims(7L).build()).stream());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refusedSessions")
    void uneSessionInvalideEstRefuseeCommeJetonInvalide(TokenFixtures.Rejected session) {
        // BadJwtException : 401 ; jamais une panne (503), jamais acceptée.
        assertThatThrownBy(() -> SESSIONS.decode(session.token())).isInstanceOf(BadJwtException.class);
    }

    // --- Séparation des deux catégories ----------------------------------------------

    @Test
    void uneSessionNEstJamaisLueCommeUnJetonDeService() {
        identity = TokenFixtures.jwksServer(CURRENT);
        IdentityPublicKeys keys = keys(IMMEDIATE);
        String admin = sign(adminClaims());

        assertThat(keys.sessions().decode(admin).getClaimAsString(JwtKeys.ROLE_CLAIM)).isEqualTo("admin");
        // Même signature, même clé : refusée par l'audience, avant toute autorisation.
        assertThatThrownBy(() -> keys.services(PRICING).decode(admin)).isInstanceOf(BadJwtException.class);
        assertThatThrownBy(() -> keys.services(INVENTORY).decode(admin)).isInstanceOf(BadJwtException.class);
    }

    @Test
    void unJetonDeServiceNEstJamaisLuCommeUneSession() {
        identity = TokenFixtures.jwksServer(CURRENT);
        IdentityPublicKeys keys = keys(IMMEDIATE);
        String catalog = catalogToken(CURRENT);

        assertThat(keys.services(PRICING).decode(catalog).getSubject()).isEqualTo(CATALOG);
        assertThatThrownBy(() -> keys.sessions().decode(catalog)).isInstanceOf(BadJwtException.class);
    }

    @Test
    void aucuneAudienceNiAucunRoleDeServiceNeSeConfondAvecCeuxDesSessions() {
        assertThat(ServicePermission.ALL).extracting(ServicePermission::audience)
                .doesNotContain(JwtKeys.SESSION_AUDIENCE);
        assertThat(JwtKeys.SESSION_ROLES).containsExactlyInAnyOrder("client", "admin")
                .doesNotContain(JwtKeys.SERVICE_ROLE);
    }

    @Test
    void lesDeuxVerificateursPartagentUnSeulCache() {
        identity = TokenFixtures.jwksServer(CURRENT);
        IdentityPublicKeys keys = keys(IMMEDIATE);

        for (int i = 0; i < 3; i++) {
            keys.sessions().decode(sign(adminClaims()));
            keys.services(PRICING).decode(catalogToken(CURRENT));
        }

        assertThat(jwksReads()).isEqualTo(1);
    }

    // --- Clés connues d'avance (identity-service) --------------------------------------

    @Test
    void desClesConnuesDAvanceVerifientSansReseauLaCleCouranteEtLesPrecedentes() {
        IdentityPublicKeys local = TokenFixtures.publicKeys(NEXT, CURRENT);

        assertThat(local.sessions().decode(sign(NEXT, adminClaims())).getClaimAsString(JwtKeys.ROLE_CLAIM))
                .isEqualTo("admin");
        assertThat(local.sessions().decode(sign(CURRENT, clientClaims(3L))).getClaimAsString(JwtKeys.ROLE_CLAIM))
                .isEqualTo("client");
        assertThatThrownBy(() -> local.sessions().decode(sign(FORGER, adminClaims())))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void unVerificateurNeRecoitNiClePriveeNiEnsembleVide() {
        JWKSet withPrivatePart = new JWKSet(RsaKeys.signingKey((RSAPrivateKey) CURRENT.getPrivate()));

        assertThatThrownBy(() -> IdentityPublicKeys.of(withPrivatePart)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IdentityPublicKeys.of(new JWKSet())).isInstanceOf(IllegalArgumentException.class);
    }

    // --- Clé publique et signature -----------------------------------------------

    @Test
    void unJetonSigneParLaClePublieeEstAccepte() {
        identity = TokenFixtures.jwksServer(CURRENT);

        Jwt jwt = keys(IMMEDIATE).services(PRICING).decode(catalogToken(CURRENT));

        assertThat(jwt.getSubject()).isEqualTo(CATALOG);
        assertThat(jwt.getHeaders()).containsEntry("alg", "RS256");
    }

    @Test
    void lesClesLuesSontGardeesEnCache() {
        identity = TokenFixtures.jwksServer(CURRENT);
        JwtDecoder decoder = keys(IMMEDIATE).services(PRICING);

        for (int i = 0; i < 5; i++) {
            decoder.decode(catalogToken(CURRENT));
        }

        assertThat(jwksReads()).isEqualTo(1);
    }

    @Test
    void uneSignatureFaiteAvecUneAutreCleSousUnKidConnuEstRefusee() {
        identity = TokenFixtures.jwksServer(CURRENT);
        IdentityPublicKeys keys = keys(IMMEDIATE);

        assertThatThrownBy(() -> keys.services(PRICING).decode(TokenFixtures.signWithForeignKeyUnderKnownKid(
                serviceClaims(CATALOG, PRICING, "pricing:read")))).isInstanceOf(BadJwtException.class);
        assertThatThrownBy(() -> keys.sessions().decode(TokenFixtures.signWithForeignKeyUnderKnownKid(
                adminClaims()))).isInstanceOf(BadJwtException.class);
    }

    @Test
    void unKidInconnuFaitRelireLeJwksPuisEstRefuse() {
        identity = TokenFixtures.jwksServer(CURRENT);
        JwtDecoder decoder = keys(IMMEDIATE).services(PRICING);
        decoder.decode(catalogToken(CURRENT));

        assertThatThrownBy(() -> decoder.decode(catalogToken(FORGER))).isInstanceOf(BadJwtException.class);
        // Relu une fois de plus pour ce kid : la rotation est possible, l'inconnu reste refusé.
        assertThat(jwksReads()).isEqualTo(2);
    }

    @Test
    void uneRotationDeCleEstPriseEnCompteSansRedemarrer() {
        identity = TokenFixtures.jwksServer(CURRENT);
        IdentityPublicKeys keys = keys(IMMEDIATE);
        keys.services(PRICING).decode(catalogToken(CURRENT));

        // identity-service signe désormais avec NEXT et publie encore CURRENT.
        TokenFixtures.publish(identity, NEXT, CURRENT);

        assertThat(keys.services(PRICING).decode(catalogToken(NEXT)).getSubject()).isEqualTo(CATALOG);
        assertThat(keys.services(PRICING).decode(catalogToken(CURRENT)).getSubject()).isEqualTo(CATALOG);
        // Les sessions profitent de la même relecture : signées avant ou après la rotation.
        assertThat(keys.sessions().decode(sign(NEXT, adminClaims())).getClaimAsString(JwtKeys.ROLE_CLAIM))
                .isEqualTo("admin");
        assertThat(keys.sessions().decode(sign(CURRENT, clientClaims(2L))).getClaimAsString(JwtKeys.ROLE_CLAIM))
                .isEqualTo("client");
    }

    @Test
    void desKidInconnusEnRafaleNeFontPasHarcelerIdentity() {
        identity = TokenFixtures.jwksServer(CURRENT);
        JwksSettings limited = new JwksSettings(Duration.ofMinutes(5), Duration.ofSeconds(5), Duration.ofMinutes(1),
                Duration.ZERO, Duration.ofSeconds(2), Duration.ofSeconds(2));
        IdentityPublicKeys keys = keys(limited);
        keys.services(PRICING).decode(catalogToken(CURRENT));

        for (int i = 0; i < 5; i++) {
            KeyPair unknown = TokenFixtures.generate();
            // Refusés comme jetons invalides (401), jamais comme une panne.
            assertThatThrownBy(() -> keys.services(PRICING).decode(catalogToken(unknown)))
                    .isInstanceOf(BadJwtException.class);
            assertThatThrownBy(() -> keys.sessions().decode(sign(unknown, adminClaims())))
                    .isInstanceOf(BadJwtException.class);
        }
        assertThat(jwksReads()).isLessThanOrEqualTo(2);
        assertThat(keys.services(PRICING).decode(catalogToken(CURRENT)).getSubject()).isEqualTo(CATALOG);
    }

    // --- Disponibilité d'identity-service ------------------------------------------

    @Test
    void identityTombeeLesClesDejaLuesServentEncore() {
        identity = TokenFixtures.jwksServer(CURRENT);
        IdentityPublicKeys keys = keys(IMMEDIATE);
        keys.services(PRICING).decode(catalogToken(CURRENT));

        identity.close();

        assertThat(keys.services(PRICING).decode(catalogToken(CURRENT)).getSubject()).isEqualTo(CATALOG);
        assertThat(keys.sessions().decode(sign(adminClaims())).getClaimAsString(JwtKeys.ROLE_CLAIM))
                .isEqualTo("admin");
    }

    @Test
    void apresExpirationDuCacheLesClesConnuesServentPendantLaToleranceDePanne() throws Exception {
        identity = TokenFixtures.jwksServer(CURRENT);
        JwksSettings shortCache = new JwksSettings(Duration.ofMillis(100), Duration.ofSeconds(5), Duration.ZERO,
                Duration.ofMinutes(1), Duration.ofSeconds(2), Duration.ofSeconds(2));
        JwtDecoder decoder = keys(shortCache).services(PRICING);
        decoder.decode(catalogToken(CURRENT));

        identity.close();
        Thread.sleep(250);

        assertThat(decoder.decode(catalogToken(CURRENT)).getSubject()).isEqualTo(CATALOG);
    }

    @Test
    void sansCleEnCacheEtSansIdentityAucunJetonNEstAccepte() {
        identity = TokenFixtures.jwksServer(CURRENT);
        IdentityPublicKeys keys = keys(IMMEDIATE);
        identity.close();

        Throwable service = catchThrowable(() -> keys.services(PRICING).decode(catalogToken(CURRENT)));
        Throwable session = catchThrowable(() -> keys.sessions().decode(sign(adminClaims())));

        // Panne, pas jeton invalide : les chaînes répondront 503, jamais 200 ni 401.
        assertThat(service).isInstanceOf(JwtException.class).isNotInstanceOf(BadJwtException.class);
        assertThat(session).isInstanceOf(JwtException.class).isNotInstanceOf(BadJwtException.class);
    }

    // --- Algorithmes, émetteur, expiration, audience des jetons de service ------------

    @Test
    void unJetonHs256EstRefuseMemeAvecRoleService() {
        identity = TokenFixtures.jwksServer(CURRENT);
        String hs256 = TokenFixtures.signHs256("un-secret-partage-de-trente-deux-octets!",
                serviceClaims(CATALOG, PRICING, "pricing:read"));

        assertThatThrownBy(() -> keys(IMMEDIATE).services(PRICING).decode(hs256))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void unJetonNonSigneEstRefuse() {
        identity = TokenFixtures.jwksServer(CURRENT);
        String unsigned = TokenFixtures.unsigned(serviceClaims(CATALOG, PRICING, "pricing:read"));

        assertThatThrownBy(() -> keys(IMMEDIATE).services(PRICING).decode(unsigned))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void emetteurExpirationEtAudienceSontExiges() {
        identity = TokenFixtures.jwksServer(CURRENT);
        JwtDecoder decoder = keys(IMMEDIATE).services(PRICING);
        Instant past = Instant.now().minus(Duration.ofMinutes(10));

        assertThatThrownBy(() -> decoder.decode(sign(serviceClaims(CATALOG, PRICING, "pricing:read")
                .issuer("https://pirate.example")))).isInstanceOf(BadJwtException.class);
        assertThatThrownBy(() -> decoder.decode(sign(serviceClaims(CATALOG, PRICING, "pricing:read")
                .issuedAt(past).expiresAt(past.plusSeconds(300))))).isInstanceOf(BadJwtException.class);
        // Sur une route de service, l'audience est obligatoire et doit nommer ce service.
        assertThatThrownBy(() -> decoder.decode(sign(serviceClaims(CATALOG, null, "pricing:read"))))
                .isInstanceOf(BadJwtException.class);
        assertThatThrownBy(() -> decoder.decode(sign(serviceClaims(CATALOG, INVENTORY, "inventory:read"))))
                .isInstanceOf(BadJwtException.class);
        // Ni une session, ni un jeton RS256 de « personne » sans audience.
        assertThatThrownBy(() -> decoder.decode(sign(adminClaims()))).isInstanceOf(BadJwtException.class);
        assertThatThrownBy(() -> decoder.decode(sign(serviceClaims("compte", null, null)
                .claim(JwtKeys.ROLE_CLAIM, "admin")))).isInstanceOf(BadJwtException.class);
    }

    @Test
    void uneAdresseDeJwksInvalideOuUnServiceSansNomSontRefusesAuDemarrage() {
        for (String uri : List.of("file:///etc/passwd", "identity:8081/jwks", " ")) {
            assertThatThrownBy(() -> IdentityPublicKeys.jwks(uri)).as(uri)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> IdentityPublicKeys.jwks(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IdentityPublicKeys.jwks("http://identity:8081/.well-known/jwks.json").services(" "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
