package ma.labeco.common.security;

import static ma.labeco.common.security.ServiceAuthorization.Reason.CALLER_NOT_ALLOWED;
import static ma.labeco.common.security.ServiceAuthorization.Reason.GRANTED;
import static ma.labeco.common.security.ServiceAuthorization.Reason.MISSING_PERMISSION;
import static ma.labeco.common.security.ServiceAuthorization.Reason.NOT_AUTHENTICATED;
import static ma.labeco.common.security.ServiceAuthorization.Reason.NOT_A_SERVICE;
import static ma.labeco.common.security.ServiceAuthorization.Reason.NOT_A_VERIFIED_JWT;
import static ma.labeco.common.security.ServiceAuthorization.Reason.WRONG_AUDIENCE;
import static ma.labeco.common.security.ServiceNames.CATALOG;
import static ma.labeco.common.security.ServiceNames.INVENTORY;
import static ma.labeco.common.security.ServiceNames.ORDER;
import static ma.labeco.common.security.ServiceNames.PRICING;
import static ma.labeco.common.security.ServicePermission.INVENTORY_READ;
import static ma.labeco.common.security.ServicePermission.INVENTORY_RESERVE;
import static ma.labeco.common.security.ServicePermission.PRICING_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.nimbusds.jose.jwk.JWKSet;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import ma.labeco.common.security.ServiceAuthorization.Decision;
import ma.labeco.common.security.ServiceAuthorization.Reason;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/** Matrice interservices : qui peut appeler quoi, et pourquoi un appel est refusé. */
class ServiceAuthorizationTest {

    private static final ServiceAuthorization PRICING_RULE = ServiceAuthorization.require(PRICING_READ);
    private static final ServiceAuthorization INVENTORY_RULE = ServiceAuthorization.require(INVENTORY_READ);

    private static Jwt.Builder token(String subject, String role) {
        Instant now = Instant.now();
        Jwt.Builder jwt = Jwt.withTokenValue("valeur-du-jeton-a-ne-jamais-journaliser")
                .header("alg", "RS256")
                .issuer(JwtKeys.ISSUER)
                .subject(subject)
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300));
        return role == null ? jwt : jwt.claim(JwtKeys.ROLE_CLAIM, role);
    }

    /** Jeton de service : appelant (sub), rôle service, destinataire (aud), permissions (scope). */
    private static Jwt.Builder service(String caller, String audience, String scope) {
        Jwt.Builder jwt = token(caller, JwtKeys.SERVICE_ROLE);
        if (audience != null) {
            jwt.audience(List.of(audience));
        }
        if (scope != null) {
            jwt.claim(JwtKeys.SCOPE_CLAIM, scope);
        }
        return jwt;
    }

    /** Authentification telle que Spring la remet après vérification du jeton : convertisseur des services. */
    private static Authentication verified(Jwt.Builder jwt) {
        return JwtKeys.authenticationConverter().convert(jwt.build());
    }

    private static Reason reason(ServiceAuthorization rule, Authentication authentication) {
        return rule.decide(authentication).reason();
    }

    // --- Cas autorisés -----------------------------------------------------------

    @Test
    void catalogLitLesTarifsAvecPricingReadAdresseAPricing() {
        Decision decision = PRICING_RULE.decide(verified(service(CATALOG, PRICING, "pricing:read")));

        assertThat(decision.isGranted()).isTrue();
        assertThat(decision.reason()).isEqualTo(GRANTED);
    }

    @Test
    void catalogLitLesDisponibilitesAvecInventoryReadAdresseAInventory() {
        assertThat(INVENTORY_RULE.decide(verified(service(CATALOG, INVENTORY, "inventory:read"))).isGranted())
                .isTrue();
    }

    // --- Identité ----------------------------------------------------------------

    @Test
    void unServiceInconnuEstRefuse() {
        assertThat(reason(PRICING_RULE, verified(service("unknown-service", PRICING, "pricing:read"))))
                .isEqualTo(CALLER_NOT_ALLOWED);
    }

    @Test
    void unServiceConnuQueLaMatriceNAutorisePasEstRefuse() {
        // order-service existe, mais n'a pas besoin des tarifs : il ne les obtient pas.
        assertThat(reason(PRICING_RULE, verified(service(ORDER, PRICING, "pricing:read"))))
                .isEqualTo(CALLER_NOT_ALLOWED);
    }

    // --- Rôle --------------------------------------------------------------------

    @Test
    void sansRoleServiceLAppelEstRefuse() {
        Jwt.Builder withoutRole = token(CATALOG, null)
                .audience(List.of(PRICING))
                .claim(JwtKeys.SCOPE_CLAIM, "pricing:read");

        assertThat(reason(PRICING_RULE, verified(withoutRole))).isEqualTo(NOT_A_SERVICE);
    }

    @Test
    void unJetonDeSessionPresenteCommeJetonDeServiceEstRefuse() {
        // Administrateur de la console : ni rôle service, ni audience, ni permission.
        Authentication admin = verified(token(UUID.randomUUID().toString(), "admin")
                .claim(JwtKeys.EMAIL_CLAIM, "admin@labeco.ma"));
        // Compte client qui recopierait sujet, audience et scope d'un service : il reste un client.
        Authentication disguised = verified(token(CATALOG, "client")
                .audience(List.of(PRICING))
                .claim(JwtKeys.SCOPE_CLAIM, "pricing:read"));

        assertThat(reason(PRICING_RULE, admin)).isEqualTo(NOT_A_SERVICE);
        assertThat(reason(PRICING_RULE, disguised)).isEqualTo(NOT_A_SERVICE);
    }

    @Test
    void plusieursRolesSontAcceptesSiServiceEnFaitPartieEtRefusesSinon() {
        Jwt jwt = service(CATALOG, PRICING, "pricing:read").build();
        Authentication withService = new JwtAuthenticationToken(jwt,
                AuthorityUtils.createAuthorityList("ROLE_SERVICE", "ROLE_AUDITOR"));
        Authentication withoutService = new JwtAuthenticationToken(jwt,
                AuthorityUtils.createAuthorityList("ROLE_ADMIN", "ROLE_CLIENT"));

        assertThat(PRICING_RULE.decide(withService).isGranted()).isTrue();
        assertThat(reason(PRICING_RULE, withoutService)).isEqualTo(NOT_A_SERVICE);
    }

    // --- Permission --------------------------------------------------------------

    @Test
    void unePermissionIncorrecteEstRefusee() {
        // inventory:read n'ouvre pas les tarifs, même dans un jeton adressé à pricing-service.
        assertThat(reason(PRICING_RULE, verified(service(CATALOG, PRICING, "inventory:read"))))
                .isEqualTo(MISSING_PERMISSION);
    }

    @Test
    void sansPermissionLAppelEstRefuse() {
        assertThat(reason(PRICING_RULE, verified(service(CATALOG, PRICING, null)))).isEqualTo(MISSING_PERMISSION);
    }

    @Test
    void parmiPlusieursPermissionsCelleExigeeSuffitPourSonDestinataire() {
        Authentication catalog = verified(service(CATALOG, PRICING, "catalog:read pricing:read inventory:read"));

        assertThat(PRICING_RULE.decide(catalog).isGranted()).isTrue();
        // inventory:read figure dans le jeton, mais il est adressé à pricing-service.
        assertThat(reason(INVENTORY_RULE, catalog)).isEqualTo(WRONG_AUDIENCE);
    }

    // --- Audience ----------------------------------------------------------------

    @Test
    void unJetonDestineAInventoryEstRefuseParPricing() {
        Authentication forInventory = verified(service(CATALOG, INVENTORY, "pricing:read"));

        assertThat(reason(PRICING_RULE, forInventory)).isEqualTo(WRONG_AUDIENCE);
        // Et inventory-service le refuse aussi : il ne porte pas inventory:read.
        assertThat(reason(INVENTORY_RULE, forInventory)).isEqualTo(MISSING_PERMISSION);
    }

    @Test
    void unJetonSansAudienceNEstPasUnJetonDeServiceValide() {
        assertThat(reason(PRICING_RULE, verified(service(CATALOG, null, "pricing:read")))).isEqualTo(WRONG_AUDIENCE);
    }

    // --- Authentification --------------------------------------------------------

    @Test
    void sansJetonLaDecisionEstNegativeEtSpringRepondra401() {
        Authentication anonymous = new AnonymousAuthenticationToken("cle", "anonymousUser",
                AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"));

        assertThat(reason(PRICING_RULE, null)).isEqualTo(NOT_AUTHENTICATED);
        assertThat(reason(PRICING_RULE, anonymous)).isEqualTo(NOT_AUTHENTICATED);
    }

    @Test
    void unNomDeServiceSansJwtVerifieNeProuveRien() {
        // Ce qu'on obtiendrait en croyant un en-tête « X-Service: catalog-service ».
        Authentication claimed = UsernamePasswordAuthenticationToken.authenticated(CATALOG, null,
                AuthorityUtils.createAuthorityList("ROLE_SERVICE", "SCOPE_pricing:read"));

        assertThat(reason(PRICING_RULE, claimed)).isEqualTo(NOT_A_VERIFIED_JWT);
    }

    @Test
    void chaineCompleteSignatureRs256VerificationPuisAutorisation() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keys = generator.generateKeyPair();
        JwtEncoder identity = JwtKeys.encoder(RsaKeys.signingKey((RSAPrivateKey) keys.getPrivate()));
        JwtDecoder pricingDecoder = IdentityPublicKeys
                .of(new JWKSet(RsaKeys.verificationKey((RSAPublicKey) keys.getPublic())))
                .services(PRICING);
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject(CATALOG)
                .audience(List.of(PRICING))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .claim(JwtKeys.ROLE_CLAIM, JwtKeys.SERVICE_ROLE)
                .claim(JwtKeys.SCOPE_CLAIM, "pricing:read")
                .build();
        String token = identity.encode(JwtEncoderParameters.from(JwtKeys.header(), claims)).getTokenValue();

        Authentication authentication = JwtKeys.authenticationConverter().convert(pricingDecoder.decode(token));
        AuthorizationManager<RequestAuthorizationContext> manager = PRICING_RULE;
        RequestAuthorizationContext request =
                new RequestAuthorizationContext(new MockHttpServletRequest("POST", "/api/pricing/prices"));

        assertThat(manager.authorize(() -> authentication, request).isGranted()).isTrue();
    }

    @Test
    void unRefusEstJournaliseAvecSonMotifMaisSansLeJeton() {
        Logger logger = (Logger) LoggerFactory.getLogger(ServiceAuthorization.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            Authentication unknown = verified(service("unknown-service", PRICING, "pricing:read"));
            PRICING_RULE.authorize(() -> unknown,
                    new RequestAuthorizationContext(new MockHttpServletRequest("POST", "/api/pricing/prices")));
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).singleElement().satisfies(event -> assertThat(event.getFormattedMessage())
                .contains("unknown-service", "pricing:read", "CALLER_NOT_ALLOWED")
                .doesNotContain("valeur-du-jeton-a-ne-jamais-journaliser"));
    }

    // --- Matrice et permissions --------------------------------------------------

    @Test
    void laMatriceDonneAuCatalogueLesTarifsEtLeStockEtRienAUnInconnu() {
        assertThat(ServicePermission.grantedTo(CATALOG)).containsExactly(PRICING_READ, INVENTORY_READ);
        assertThat(ServicePermission.grantedTo(ORDER)).containsExactly(INVENTORY_RESERVE);
        assertThat(ServicePermission.grantedTo("unknown-service")).isEmpty();
        assertThat(ServicePermission.grantedTo(null)).isEmpty();
        assertThat(ServicePermission.named("pricing:read")).contains(PRICING_READ);
        assertThat(ServicePermission.named("pricing:write")).isEmpty();
    }

    @Test
    void unePermissionSeDeclareEnUneLigneEtSonNomEstControle() {
        ServicePermission quoteRead = new ServicePermission("quote:read", "quote-service", Set.of(ORDER));

        assertThat(quoteRead.isGrantedTo(ORDER)).isTrue();
        assertThat(quoteRead.isGrantedTo(CATALOG)).isFalse();
        assertThatThrownBy(() -> new ServicePermission("pricing read", PRICING, Set.of(CATALOG)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ServicePermission("pricing:*", PRICING, Set.of(CATALOG)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ServicePermission("pricing:read", PRICING, Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ServiceAuthorization.require(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void lesPermissionsSontLuesDansLeClaimScope() {
        assertThat(JwtKeys.permissions(service(CATALOG, PRICING, "  pricing:read   inventory:read ").build()))
                .containsExactlyInAnyOrder("pricing:read", "inventory:read");
        assertThat(JwtKeys.permissions(token(CATALOG, JwtKeys.SERVICE_ROLE)
                .claim(JwtKeys.SCOPE_CLAIM, List.of("pricing:read")).build()))
                .containsExactly("pricing:read");
        assertThat(JwtKeys.permissions(token(CATALOG, JwtKeys.SERVICE_ROLE).build())).isEmpty();
    }
}
