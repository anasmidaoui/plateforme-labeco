package ma.labeco.identity.api;

import static java.nio.charset.StandardCharsets.UTF_8;
import static ma.labeco.common.security.ServiceNames.CATALOG;
import static ma.labeco.common.security.ServiceNames.INVENTORY;
import static ma.labeco.common.security.ServiceNames.ORDER;
import static ma.labeco.common.security.ServiceNames.PRICING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URLEncoder;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import ma.labeco.common.security.IdentityPublicKeys;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.ServiceAuthorization;
import ma.labeco.common.security.ServiceCredentials;
import ma.labeco.common.security.ServicePermission;
import ma.labeco.common.security.ServiceTokenClient;
import ma.labeco.common.security.ServiceTokenException;
import ma.labeco.identity.application.AuthService;
import ma.labeco.identity.application.ServiceTokenIssuer;
import ma.labeco.identity.application.TokenService;
import ma.labeco.identity.config.SecurityConfig;
import ma.labeco.identity.config.IdentitySigningKey;
import ma.labeco.identity.config.ServiceTokenSecurityConfig;
import ma.labeco.identity.domain.LoginLock;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.client.MockMvcClientHttpRequestFactory;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.client.RestClient;

/**
 * POST /oauth2/token et GET /.well-known/jwks.json, avec leurs vraies chaînes
 * de sécurité, à côté de celle des personnes (SecurityConfig), dont les
 * sessions sont signées par la même clé RSA mais restent d'une autre catégorie.
 * Secrets et clé propres au test ; aucun autre service n'est démarré.
 */
@WebMvcTest(controllers = {ServiceTokenController.class, JwksController.class, AuthController.class})
@Import({SecurityConfig.class, ServiceTokenSecurityConfig.class, ServiceTokenIssuer.class, TokenService.class})
class ServiceTokenEndpointTest {

    /** Secrets de test, jamais ceux d'un déploiement. */
    private static final String CATALOG_SECRET = "secret-de-test-du-catalogue-0123456789abcdef";  // gitleaks:allow
    private static final String ORDER_SECRET = "secret-de-test-des-commandes-0123456789abcd";

    /** Coût bcrypt réduit pour la vitesse des tests ; la vérification est la même. */
    private static final BCryptPasswordEncoder HASHER = new BCryptPasswordEncoder(4);

    private static final String FORM = "grant_type=client_credentials&scope=pricing%3Aread";

    private static final AtomicInteger ADDRESSES = new AtomicInteger();

    @DynamicPropertySource
    static void serviceClients(DynamicPropertyRegistry registry) {
        // Comme en production : identity-service ne reçoit que les hachages.
        registry.add("labeco.service-tokens.clients[catalog-service]", () -> HASHER.encode(CATALOG_SECRET));
        registry.add("labeco.service-tokens.clients[order-service]", () -> HASHER.encode(ORDER_SECRET));
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenService sessions;

    @Autowired
    private ApplicationContext context;

    @MockitoBean
    private AuthService auth;

    // --- Outils ------------------------------------------------------------------

    /** En-tête Basic tel que ServiceTokenClient l'envoie (RFC 6749 §2.3.1). */
    private static String basic(String clientId, String secret) {
        String pair = URLEncoder.encode(clientId, UTF_8) + ":" + URLEncoder.encode(secret, UTF_8);
        return "Basic " + Base64.getEncoder().encodeToString(pair.getBytes(UTF_8));
    }

    private static String form(String scope) {
        return "grant_type=client_credentials&scope=" + URLEncoder.encode(scope, UTF_8);
    }

    private static RequestPostProcessor from(String address) {
        return request -> {
            request.setRemoteAddr(address);
            return request;
        };
    }

    /** Une adresse par requête : le frein aux essais répétés ne déborde pas d'un test à l'autre. */
    private static RequestPostProcessor freshAddress() {
        int n = ADDRESSES.incrementAndGet();
        return from("10.20." + (n / 250) + "." + (n % 250 + 1));
    }

    private ResultActions requestToken(String authorization, String body, RequestPostProcessor origin) throws Exception {
        MockHttpServletRequestBuilder request = post("/oauth2/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .content(body)
                .with(origin);
        if (authorization != null) {
            request.header(AUTHORIZATION, authorization);
        }
        return mvc.perform(request);
    }

    private String accessToken(String clientId, String secret, String scope) throws Exception {
        String body = requestToken(basic(clientId, secret), form(scope), freshAddress())
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.access_token");
    }

    /** Clés publiques lues dans le JWKS publié, comme les lit un service qui vérifie. */
    private IdentityPublicKeys published() throws Exception {
        String jwks = mvc.perform(get("/.well-known/jwks.json")).andReturn().getResponse().getContentAsString();
        return IdentityPublicKeys.of(JWKSet.parse(jwks));
    }

    /** Vérifie un jeton de service comme le fera son destinataire. */
    private Jwt verified(String token, String audience) throws Exception {
        return published().services(audience).decode(token);
    }

    /** RestClient du ServiceTokenClient de l'étape 2, branché sur ce point d'émission. */
    private RestClient identityHttp() {
        return RestClient.builder()
                .baseUrl("http://identity-service:8081")
                .requestFactory(new MockMvcClientHttpRequestFactory(mvc))
                .build();
    }

    // --- JWKS ----------------------------------------------------------------------

    @Test
    void leJwksPublieLaClePubliqueQuiSigneSansSesParametresPrives() throws Exception {
        mvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"))
                .andExpect(jsonPath("$.keys[0].use").value("sig"))
                .andExpect(jsonPath("$.keys[0].alg").value("RS256"))
                .andExpect(jsonPath("$.keys[0].kid").value(context.getBean(IdentitySigningKey.class).keyId()))
                .andExpect(jsonPath("$.keys[0].n").isNotEmpty())
                .andExpect(jsonPath("$.keys[0].e").isNotEmpty())
                .andExpect(jsonPath("$.keys[0].d").doesNotExist())
                .andExpect(jsonPath("$.keys[0].p").doesNotExist())
                .andExpect(jsonPath("$.keys[0].q").doesNotExist())
                .andExpect(jsonPath("$.keys[0].dp").doesNotExist())
                .andExpect(jsonPath("$.keys[0].dq").doesNotExist())
                .andExpect(jsonPath("$.keys[0].qi").doesNotExist());
    }

    @Test
    void leJwksSeLitSansJetonEtIgnoreUnEnTeteAuthorization() throws Exception {
        mvc.perform(get("/.well-known/jwks.json").header(AUTHORIZATION, "Bearer n-importe-quoi"))
                .andExpect(status().isOk());
    }

    @Test
    void leJwksNeSeLitQuEnGet() throws Exception {
        mvc.perform(post("/.well-known/jwks.json")).andExpect(status().isMethodNotAllowed());
    }

    // --- Authentification des services ---------------------------------------------

    @Test
    void unServiceAuthentifieObtientUnJetonAuFormatOAuth() throws Exception {
        requestToken(basic(CATALOG, CATALOG_SECRET), FORM, freshAddress())
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(jsonPath("$.access_token").isNotEmpty())
                .andExpect(jsonPath("$.token_type").value("Bearer"))
                .andExpect(jsonPath("$.expires_in").value(300))
                .andExpect(jsonPath("$.scope").value("pricing:read"));
    }

    @Test
    void unClientInconnuEtUnSecretFauxRecoiventLaMemeReponse401() throws Exception {
        String unknown = requestToken(basic("billing-service", CATALOG_SECRET), FORM, freshAddress())
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"labeco-services\""))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.error").value("invalid_client"))
                .andReturn().getResponse().getContentAsString();
        String wrongSecret = requestToken(basic(CATALOG, "secret-faux"), FORM, freshAddress())
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        // Rien ne distingue un service inconnu d'un secret faux.
        assertThat(wrongSecret).isEqualTo(unknown);
    }

    @Test
    void sansAuthentificationLaDemandeEstRefusee401() throws Exception {
        requestToken(null, FORM, freshAddress())
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("invalid_client"));
    }

    @Test
    void unJetonDeSessionNOuvrePasLePointDEmission() throws Exception {
        String admin = sessions.issue(UUID.randomUUID(), "admin@labeco.ma", "admin", null, java.util.List.of("pwd", "otp", "mfa")).value();

        requestToken("Bearer " + admin, FORM, freshAddress())
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("invalid_client"));
    }

    @Test
    void unEnTeteBasicIllisibleOuUnSecretDemesureDonnent401EtNon500() throws Exception {
        requestToken("Basic %%%pas-du-base64", FORM, freshAddress()).andExpect(status().isUnauthorized());
        requestToken("Basic " + Base64.getEncoder().encodeToString("sans-separateur".getBytes(UTF_8)), FORM,
                freshAddress()).andExpect(status().isUnauthorized());
        requestToken(basic(CATALOG, "x".repeat(100)), FORM, freshAddress()).andExpect(status().isUnauthorized());
    }

    @Test
    void uneDemandeMalformeeEstRefusee400() throws Exception {
        String catalog = basic(CATALOG, CATALOG_SECRET);
        // JSON au lieu d'un formulaire.
        mvc.perform(post("/oauth2/token").with(freshAddress()).header(AUTHORIZATION, catalog)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"grant_type\":\"client_credentials\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));
        // Paramètre dans l'URL : refusé, et jamais recopié.
        mvc.perform(post("/oauth2/token?client_secret=secret-dans-l-url").with(freshAddress())
                        .header(AUTHORIZATION, catalog)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED).content(FORM))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"))
                .andExpect(content().string(not(containsString("secret-dans-l-url"))));
        // Paramètre répété, identifiants dans le corps, corps démesuré.
        requestToken(catalog, FORM + "&scope=pricing%3Aread", freshAddress())
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_request"));
        requestToken(catalog, FORM + "&client_secret=" + CATALOG_SECRET, freshAddress())
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_request"))
                .andExpect(content().string(not(containsString(CATALOG_SECRET))));
        requestToken(catalog, FORM + "&remplissage=" + "x".repeat(3000), freshAddress())
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_request"));
    }

    @Test
    void unGrantTypeAbsentOuNonPrisEnChargeEstRefuse400() throws Exception {
        requestToken(basic(CATALOG, CATALOG_SECRET), "scope=pricing%3Aread", freshAddress())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));
        requestToken(basic(CATALOG, CATALOG_SECRET), "grant_type=password&scope=pricing%3Aread", freshAddress())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("unsupported_grant_type"));
    }

    @Test
    void uneAutreMethodeQuePostEstRefusee405() throws Exception {
        mvc.perform(get("/oauth2/token").with(freshAddress()).header(AUTHORIZATION, basic(CATALOG, CATALOG_SECRET)))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(get("/oauth2/token").with(freshAddress())).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void apresCinqEchecsUneAdresseEstFreineeMemeAvecLeBonSecret() throws Exception {
        RequestPostProcessor attacker = from("10.66.0.1");
        for (int i = 0; i < LoginLock.MAX_FAILURES; i++) {
            requestToken(basic(CATALOG, "essai-" + i), FORM, attacker).andExpect(status().isUnauthorized());
        }

        requestToken(basic(CATALOG, CATALOG_SECRET), FORM, attacker)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.error").value("invalid_client"));
        // Le vrai catalog-service, depuis son adresse, n'est pas coupé.
        requestToken(basic(CATALOG, CATALOG_SECRET), FORM, from("10.66.0.2")).andExpect(status().isOk());
    }

    // --- Autorisation : la matrice ServicePermission -----------------------------------

    @Test
    void catalogObtientLesTarifsEtLeStockChacunAdresseASonDestinataire() throws Exception {
        assertThat(verified(accessToken(CATALOG, CATALOG_SECRET, "pricing:read"), PRICING).getAudience())
                .containsExactly(PRICING);
        assertThat(verified(accessToken(CATALOG, CATALOG_SECRET, "inventory:read"), INVENTORY).getAudience())
                .containsExactly(INVENTORY);
    }

    @Test
    void orderObtientLaReservationDeStock() throws Exception {
        Jwt jwt = verified(accessToken(ORDER, ORDER_SECRET, "inventory:reserve"), INVENTORY);

        assertThat(jwt.getSubject()).isEqualTo(ORDER);
        assertThat(jwt.getClaimAsString(JwtKeys.SCOPE_CLAIM)).isEqualTo("inventory:reserve");
    }

    @Test
    void unePermissionHorsMatriceEstRefusee400() throws Exception {
        requestToken(basic(CATALOG, CATALOG_SECRET), form("inventory:reserve"), freshAddress())
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_scope"));
        requestToken(basic(ORDER, ORDER_SECRET), form("pricing:read"), freshAddress())
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_scope"));
        requestToken(basic(CATALOG, CATALOG_SECRET), form("pricing:write"), freshAddress())
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_scope"));
    }

    @Test
    void desPermissionsDUnMemeDestinatairePassentEtDeDeuxDestinatairesNon() throws Exception {
        requestToken(basic(CATALOG, CATALOG_SECRET), form("pricing:read pricing:read"), freshAddress())
                .andExpect(status().isOk()).andExpect(jsonPath("$.scope").value("pricing:read"));
        requestToken(basic(CATALOG, CATALOG_SECRET), form("pricing:read inventory:read"), freshAddress())
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_scope"));
    }

    @Test
    void uneAudienceContraireALaMatriceEstRefusee() throws Exception {
        requestToken(basic(CATALOG, CATALOG_SECRET), FORM + "&audience=inventory-service", freshAddress())
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_target"));
        requestToken(basic(CATALOG, CATALOG_SECRET), FORM + "&audience=pricing-service", freshAddress())
                .andExpect(status().isOk());
    }

    @Test
    void leServiceNeChoisitNiSonIdentiteNiSonRole() throws Exception {
        // Paramètres inconnus ignorés (RFC 6749 §3.1) : le jeton reflète l'authentification, pas la demande.
        String body = requestToken(basic(CATALOG, CATALOG_SECRET), FORM + "&sub=order-service&role=admin",
                freshAddress()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Jwt jwt = verified(JsonPath.read(body, "$.access_token"), PRICING);

        assertThat(jwt.getSubject()).isEqualTo(CATALOG);
        assertThat(jwt.getClaimAsString(JwtKeys.ROLE_CLAIM)).isEqualTo("service");
    }

    // --- Le jeton RS256 ------------------------------------------------------------------

    @Test
    void leJetonEstUnRs256VerifiableAvecLeJwksEtPorteSesClaims() throws Exception {
        String token = accessToken(CATALOG, CATALOG_SECRET, "pricing:read");

        Jwt jwt = verified(token, PRICING);

        assertThat(jwt.getHeaders()).containsEntry("alg", "RS256").containsEntry("typ", "JWT")
                .containsEntry("kid", context.getBean(IdentitySigningKey.class).keyId());
        assertThat(jwt.getClaimAsString("iss")).isEqualTo(JwtKeys.ISSUER);
        assertThat(jwt.getSubject()).isEqualTo(CATALOG);
        assertThat(jwt.getAudience()).containsExactly(PRICING);
        assertThat(jwt.getClaimAsString(JwtKeys.ROLE_CLAIM)).isEqualTo("service");
        assertThat(jwt.getClaimAsString(JwtKeys.SCOPE_CLAIM)).isEqualTo("pricing:read");
        assertThat(jwt.getId()).isNotBlank();
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(5));
    }

    @Test
    void leJetonSatisfaitLaPolitiqueDePricingEtNOuvreRienChezLesPersonnes() throws Exception {
        String token = accessToken(CATALOG, CATALOG_SECRET, "pricing:read");

        Authentication service = JwtKeys.authenticationConverter().convert(verified(token, PRICING));

        assertThat(ServiceAuthorization.require(ServicePermission.PRICING_READ).decide(service).isGranted()).isTrue();
        // Les routes des personnes ne lisent que des sessions : même clé, autre catégorie.
        mvc.perform(get("/api/auth/me").header(AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    // --- Non-régression des sessions des personnes -------------------------------------------

    @Test
    void lesSessionsSontEnRs256SigneesParLaMemeCleEtOuvrentToujoursLesRoutesDesPersonnes() throws Exception {
        String session = sessions.issue(UUID.randomUUID(), "achat@labo.ma", "client", 7L).value();

        assertThat(SignedJWT.parse(session).getHeader().getAlgorithm().getName()).isEqualTo("RS256");
        Jwt verified = published().sessions().decode(session);
        assertThat(verified.getHeaders()).containsEntry("typ", "JWT")
                .containsEntry("kid", context.getBean(IdentitySigningKey.class).keyId());
        assertThat(verified.getAudience()).containsExactly(JwtKeys.SESSION_AUDIENCE);
        mvc.perform(get("/api/auth/me").header(AUTHORIZATION, "Bearer " + session)).andExpect(status().isOk());
        // Une session n'est jamais un jeton de service, même signée par la même clé.
        assertThatThrownBy(() -> verified(session, PRICING)).isInstanceOf(JwtException.class);
        // Un seul encodeur JWT dans le contexte, RS256 : plus aucun encodeur HS256.
        assertThat(context.getBeansOfType(JwtEncoder.class)).hasSize(1)
                .containsValue(context.getBean(IdentitySigningKey.class).encoder());
    }

    @Test
    void lesReglesDAdministrationSontInchangees() throws Exception {
        String client = sessions.issue(UUID.randomUUID(), "achat@labo.ma", "client", 7L).value();
        String service = accessToken(CATALOG, CATALOG_SECRET, "pricing:read");

        mvc.perform(get("/api/identity/admin/clients")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/identity/admin/clients").header(AUTHORIZATION, "Bearer " + client))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/identity/admin/clients").header(AUTHORIZATION, "Bearer " + service))
                .andExpect(status().isUnauthorized());
    }

    // --- Journaux ----------------------------------------------------------------------------

    @Test
    void niLesSecretsNiLesJetonsNApparaissentDansLesJournaux() throws Exception {
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
        String token;
        try {
            requestToken(basic(CATALOG, "secret-faux-mais-sensible"), FORM, freshAddress());
            token = accessToken(CATALOG, CATALOG_SECRET, "pricing:read");
            requestToken(basic(CATALOG, CATALOG_SECRET), form("inventory:reserve"), freshAddress());
        } finally {
            root.detachAppender(appender);
        }

        String journal = appender.list.stream()
                .map(event -> event.getFormattedMessage() + (event.getThrowableProxy() == null ? ""
                        : ThrowableProxyUtil.asString(event.getThrowableProxy())))
                .collect(Collectors.joining("\n"));
        assertThat(journal).contains("Jeton de service emis", "Jeton de service refuse");
        assertThat(journal).doesNotContain(CATALOG_SECRET, "secret-faux-mais-sensible", token,
                basic(CATALOG, CATALOG_SECRET).substring("Basic ".length()));
    }

    // --- Avec le ServiceTokenClient de l'étape 2 -------------------------------------------------

    @Test
    void leClientDeLEtape2ObtientGardeEtFaitVerifierUnJetonDIdentity() throws Exception {
        ServiceTokenClient catalog = new ServiceTokenClient(identityHttp(),
                new ServiceCredentials(CATALOG, CATALOG_SECRET), Clock.systemUTC());

        String forPricing = catalog.token(ServicePermission.PRICING_READ);
        String cached = catalog.token(ServicePermission.PRICING_READ);
        String forInventory = catalog.token(ServicePermission.INVENTORY_READ);

        assertThat(cached).isEqualTo(forPricing);
        assertThat(forInventory).isNotEqualTo(forPricing);
        assertThat(verified(forPricing, PRICING).getSubject()).isEqualTo(CATALOG);
        assertThat(verified(forInventory, INVENTORY).getAudience()).containsExactly(INVENTORY);
    }

    @Test
    void leClientDeLEtape2ComprendLesRefusDIdentity() {
        ServiceTokenClient wrongSecret = new ServiceTokenClient(identityHttp(),
                new ServiceCredentials(CATALOG, "secret-faux"), Clock.systemUTC());
        ServiceTokenClient catalog = new ServiceTokenClient(identityHttp(),
                new ServiceCredentials(CATALOG, CATALOG_SECRET), Clock.systemUTC());

        assertThatThrownBy(() -> wrongSecret.token(ServicePermission.PRICING_READ))
                .isInstanceOfSatisfying(ServiceTokenException.class,
                        error -> assertThat(error.reason()).isEqualTo(ServiceTokenException.Reason.INVALID_CLIENT));
        assertThatThrownBy(() -> catalog.token(ServicePermission.INVENTORY_RESERVE))
                .isInstanceOfSatisfying(ServiceTokenException.class,
                        error -> assertThat(error.reason()).isEqualTo(ServiceTokenException.Reason.PERMISSION_DENIED));
    }
}
