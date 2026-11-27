package ma.labeco.identity.application;

import static ma.labeco.common.security.ServiceNames.CATALOG;
import static ma.labeco.common.security.ServiceNames.INVENTORY;
import static ma.labeco.common.security.ServiceNames.ORDER;
import static ma.labeco.common.security.ServiceNames.PRICING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.jwk.JWKSet;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import ma.labeco.common.security.IdentityPublicKeys;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.ServiceAuthorization;
import ma.labeco.common.security.ServicePermission;
import ma.labeco.identity.application.ServiceTokenIssuer.IssuedServiceToken;
import ma.labeco.identity.application.ServiceTokenIssuer.Refused;
import ma.labeco.identity.config.IdentitySigningKey;
import ma.labeco.identity.config.SigningKeyProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

/** Ce que contient un jeton de service, et ce que la matrice refuse. */
class ServiceTokenIssuerTest {

    /** Clé temporaire de test (environnement de développement par défaut). */
    private static final IdentitySigningKey KEY = IdentitySigningKey.load(
            new SigningKeyProperties("", List.of()), new MockEnvironment());

    /** Horloge réelle figée : le jeton doit rester vérifiable par le décodeur, qui lit l'heure courante. */
    private final Clock clock = Clock.fixed(Instant.now(), ZoneOffset.UTC);
    private final ServiceTokenIssuer issuer =
            new ServiceTokenIssuer(KEY, Duration.ofMinutes(5), clock, ServicePermission.ALL);

    private static Jwt verify(String token, String audience) throws Exception {
        // Comme le destinataire : clés publiques lues dans le JWKS, vérificateur des jetons de service.
        JwtDecoder decoder = IdentityPublicKeys.of(JWKSet.parse(KEY.jwkSet())).services(audience);
        return decoder.decode(token);
    }

    private void refused(String clientId, String scope, String audience, String error) {
        assertThatThrownBy(() -> issuer.issue(clientId, scope, audience))
                .isInstanceOfSatisfying(Refused.class, refusal -> assertThat(refusal.error()).isEqualTo(error));
    }

    // --- Ce que la matrice accorde ------------------------------------------------

    @Test
    void catalogObtientPricingReadAdresseAPricing() throws Exception {
        IssuedServiceToken issued = issuer.issue(CATALOG, "pricing:read", null);
        Jwt jwt = verify(issued.value(), PRICING);

        assertThat(jwt.getHeaders()).containsEntry("alg", "RS256").containsEntry("typ", "JWT")
                .containsEntry("kid", KEY.keyId());
        assertThat(jwt.getClaimAsString("iss")).isEqualTo(JwtKeys.ISSUER);
        assertThat(jwt.getSubject()).isEqualTo(CATALOG);
        assertThat(jwt.getAudience()).containsExactly(PRICING);
        assertThat(jwt.getClaimAsString(JwtKeys.ROLE_CLAIM)).isEqualTo("service");
        assertThat(jwt.getClaimAsString(JwtKeys.SCOPE_CLAIM)).isEqualTo("pricing:read");
        assertThat(jwt.getIssuedAt()).isEqualTo(clock.instant().truncatedTo(ChronoUnit.SECONDS));
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofSeconds(300));
        assertThat(jwt.getId()).isNotBlank();
        assertThat(issued.expiresIn()).isEqualTo(300);
        assertThat(issued.toString()).doesNotContain(issued.value());
    }

    @Test
    void leJetonEstAccepteParLaPolitiqueDePricingEtRefuseParInventory() throws Exception {
        String token = issuer.issue(CATALOG, "pricing:read", null).value();

        Authentication authentication = JwtKeys.authenticationConverter().convert(verify(token, PRICING));

        assertThat(ServiceAuthorization.require(ServicePermission.PRICING_READ).decide(authentication).isGranted())
                .isTrue();
        // Adressé à pricing-service : inventory-service le refuse dès la vérification.
        assertThatThrownBy(() -> verify(token, INVENTORY)).isInstanceOf(JwtException.class);
    }

    @Test
    void catalogObtientInventoryReadAdresseAInventory() throws Exception {
        assertThat(verify(issuer.issue(CATALOG, "inventory:read", null).value(), INVENTORY).getAudience())
                .containsExactly(INVENTORY);
    }

    @Test
    void orderObtientInventoryReserveEtRienDautre() throws Exception {
        Jwt jwt = verify(issuer.issue(ORDER, "inventory:reserve", null).value(), INVENTORY);

        assertThat(jwt.getSubject()).isEqualTo(ORDER);
        assertThat(jwt.getClaimAsString(JwtKeys.SCOPE_CLAIM)).isEqualTo("inventory:reserve");
        refused(ORDER, "pricing:read", null, "invalid_scope");
    }

    @Test
    void chaqueJetonASonPropreJti() throws Exception {
        String first = verify(issuer.issue(CATALOG, "pricing:read", null).value(), PRICING).getId();
        String second = verify(issuer.issue(CATALOG, "pricing:read", null).value(), PRICING).getId();

        assertThat(first).isNotEqualTo(second);
    }

    // --- Ce que la matrice refuse ---------------------------------------------------

    @Test
    void catalogNeReservePasDeStock() {
        refused(CATALOG, "inventory:reserve", null, "invalid_scope");
    }

    @Test
    void uneSeulePermissionInterditeFaitRefuserToutLaDemande() {
        refused(CATALOG, "pricing:read inventory:reserve", null, "invalid_scope");
    }

    @Test
    void unServiceHorsMatriceNObtientRien() {
        refused("billing-service", "pricing:read", null, "invalid_scope");
    }

    @Test
    void uneDemandeSansScopeOuAvecUnScopeInconnuOuIllisibleEstRefusee() {
        refused(CATALOG, null, null, "invalid_scope");
        refused(CATALOG, " ", null, "invalid_scope");
        refused(CATALOG, "pricing:write", null, "invalid_scope");
        refused(CATALOG, "PRICING:READ", null, "invalid_scope");
        refused(CATALOG, "pricing:read ".repeat(9), null, "invalid_scope");
        refused(CATALOG, "x".repeat(300), null, "invalid_scope");
    }

    // --- Plusieurs permissions et audience --------------------------------------------

    @Test
    void desPermissionsDeDeuxDestinatairesSontRefusees() {
        refused(CATALOG, "pricing:read inventory:read", null, "invalid_scope");
    }

    @Test
    void desPermissionsCompatiblesSontAccordeesEnsembleSansDoublon() throws Exception {
        // Matrice de test : aujourd'hui, aucun service n'a deux permissions sur un même destinataire.
        List<ServicePermission> catalog = List.of(
                new ServicePermission("inventory:read", INVENTORY, Set.of("stock-audit-service")),
                new ServicePermission("inventory:reserve", INVENTORY, Set.of("stock-audit-service")));
        ServiceTokenIssuer withTwo = new ServiceTokenIssuer(KEY, Duration.ofMinutes(5), clock, catalog);

        IssuedServiceToken issued = withTwo.issue("stock-audit-service", "inventory:reserve inventory:read inventory:read", null);

        assertThat(issued.scope()).isEqualTo("inventory:read inventory:reserve");
        assertThat(verify(issued.value(), INVENTORY).getAudience()).containsExactly(INVENTORY);
    }

    @Test
    void uneAudienceAnnonceeDoitEtreCelleQueDeduitLaMatrice() throws Exception {
        assertThat(verify(issuer.issue(CATALOG, "pricing:read", PRICING).value(), PRICING).getAudience())
                .containsExactly(PRICING);
        refused(CATALOG, "pricing:read", INVENTORY, "invalid_target");
    }
}
