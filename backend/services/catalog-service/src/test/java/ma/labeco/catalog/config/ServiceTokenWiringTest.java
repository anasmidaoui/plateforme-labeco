package ma.labeco.catalog.config;

import static java.nio.charset.StandardCharsets.UTF_8;
import static ma.labeco.common.security.ServiceNames.CATALOG;
import static ma.labeco.common.security.ServiceNames.INVENTORY;
import static ma.labeco.common.security.ServiceNames.PRICING;
import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.stream.Collectors;
import ma.labeco.catalog.infrastructure.http.IdentityHttpAdapter;
import ma.labeco.catalog.infrastructure.http.InventoryHttpAdapter;
import ma.labeco.catalog.infrastructure.http.OrderHttpAdapter;
import ma.labeco.catalog.infrastructure.http.PricingHttpAdapter;
import ma.labeco.common.security.FakeIdentity.Reply;
import ma.labeco.common.security.FakeIdentity.Request;
import ma.labeco.common.security.FakeIdentity;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.ServiceCredentials;
import ma.labeco.common.security.ServicePermission;
import ma.labeco.common.security.ServiceTokenClient;
import ma.labeco.common.security.TokenFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;

/**
 * Câblage réel des clients HTTP du catalogue (HttpClientsConfig et le
 * RestClient.Builder de Spring Boot), face à identity, pricing, inventory et
 * aux autres voisins simulés par de vrais serveurs HTTP locaux. Les appels
 * passent par les adaptateurs existants, inchangés.
 */
class ServiceTokenWiringTest {

    /** Secret de test, jamais celui d'un déploiement. */
    private static final String SECRET = "secret-de-test-du-catalogue-0123456789abcdef";  // gitleaks:allow
    /** Vraie session RS256 d'un client, telle qu'identity-service l'émet : relayée telle quelle. */
    private static final String USER_TOKEN = TokenFixtures.sign(TokenFixtures.clientClaims(7L));

    private FakeIdentity identity;
    private FakeIdentity pricing;
    private FakeIdentity inventory;
    private FakeIdentity neighbours;

    @BeforeEach
    void start() throws IOException {
        identity = FakeIdentity.start();
        identity.respond(this::identityReply);
        pricing = FakeIdentity.start();
        pricing.respond(request -> Reply.json(200, "{\"11\":{\"amountHt\":42.0,\"tiers\":[]}}"));
        inventory = FakeIdentity.start();
        inventory.respond(request -> request.path().endsWith("/warehouses")
                ? Reply.json(200, "{\"11\":[{\"name\":\"Casablanca\",\"city\":\"Casablanca\",\"qtyAvailable\":7,"
                        + "\"leadTime\":\"48h\"}]}")
                : Reply.json(200, "{\"11\":{\"stockStatus\":\"in-stock\",\"qtyAvailable\":7,\"leadTime\":\"48h\"}}"));
        neighbours = FakeIdentity.start();
        neighbours.respond(request -> Reply.json(200, "[]"));
    }

    @AfterEach
    void stop() {
        identity.close();
        pricing.close();
        inventory.close();
        neighbours.close();
    }

    /** identity-service simulé : un jeton RS256 sur /oauth2/token, un profil vide ailleurs. */
    private Reply identityReply(Request request) {
        if (!ServiceTokenClient.TOKEN_PATH.equals(request.path())) {
            return Reply.json(200, "{}");
        }
        String scope = request.form().get("scope");
        String audience = ServicePermission.named(scope).map(ServicePermission::audience).orElseThrow();
        String token = TokenFixtures.sign(TokenFixtures.serviceClaims(CATALOG, audience, scope));
        return Reply.json(200, "{\"access_token\":\"" + token + "\",\"token_type\":\"Bearer\",\"expires_in\":300,"
                + "\"scope\":\"" + scope + "\"}");
    }

    private ApplicationContextRunner catalog(String identityUrl, String... properties) {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
                .withUserConfiguration(HttpClientsConfig.class)
                .withPropertyValues(
                        "spring.application.name=catalog-service",
                        "labeco.services.identity-url=" + identityUrl,
                        "labeco.services.pricing-url=" + pricing.url(),
                        "labeco.services.inventory-url=" + inventory.url(),
                        "labeco.services.order-url=" + neighbours.url(),
                        "labeco.assistant.base-url=" + neighbours.url())
                .withPropertyValues(properties);
    }

    private ApplicationContextRunner catalog() {
        return catalog(identity.url(), "labeco.service-tokens.client-secret=" + SECRET);
    }

    private static JWTClaimsSet bearerClaims(Request request) throws ParseException {
        assertThat(request.authorization()).startsWith("Bearer ");
        return SignedJWT.parse(request.authorization().substring("Bearer ".length())).getJWTClaimsSet();
    }

    private long tokenRequests(String scope) {
        return identity.requests().stream()
                .filter(request -> ServiceTokenClient.TOKEN_PATH.equals(request.path()))
                .filter(request -> scope.equals(request.form().get("scope")))
                .count();
    }

    private static String basic(String clientId, String secret) {
        return "Basic " + Base64.getEncoder().encodeToString((clientId + ":" + secret).getBytes(UTF_8));
    }

    // --- Jetons présentés à pricing et inventory -----------------------------------

    @Test
    void pricingRecoitLeJetonDuCatalogueAdresseAPricingAvecPricingRead() {
        catalog().run(context -> {
            PricingHttpAdapter adapter = new PricingHttpAdapter(context.getBean("pricingClient", RestClient.class));

            assertThat(adapter.pricesFor(List.of(11L))).containsKey(11L);

            JWTClaimsSet claims = bearerClaims(pricing.requests().get(0));
            assertThat(claims.getSubject()).isEqualTo(CATALOG);
            assertThat(claims.getAudience()).containsExactly(PRICING);
            assertThat(claims.getStringClaim("scope")).isEqualTo("pricing:read");
            // Le catalogue s'est authentifié auprès d'identity par son propre secret.
            assertThat(identity.requests().get(0).authorization()).isEqualTo(basic(CATALOG, SECRET));
        });
    }

    @Test
    void inventoryRecoitLeJetonAdresseAInventorySurSesDeuxRoutes() {
        catalog().run(context -> {
            InventoryHttpAdapter adapter =
                    new InventoryHttpAdapter(context.getBean("inventoryClient", RestClient.class));

            assertThat(adapter.availabilityFor(List.of(11L))).containsKey(11L);
            assertThat(adapter.depotsFor(List.of(11L))).containsKey(11L);

            assertThat(inventory.requests()).hasSize(2).allSatisfy(request -> {
                JWTClaimsSet claims = bearerClaims(request);
                assertThat(claims.getSubject()).isEqualTo(CATALOG);
                assertThat(claims.getAudience()).containsExactly(INVENTORY);
                assertThat(claims.getStringClaim("scope")).isEqualTo("inventory:read");
            });
        });
    }

    @Test
    void chaqueJetonEstDemandeUneFoisPuisRepris() {
        catalog().run(context -> {
            PricingHttpAdapter prices = new PricingHttpAdapter(context.getBean("pricingClient", RestClient.class));
            InventoryHttpAdapter stock = new InventoryHttpAdapter(context.getBean("inventoryClient", RestClient.class));

            for (int i = 0; i < 3; i++) {
                prices.pricesFor(List.of(11L));
                stock.availabilityFor(List.of(11L));
                stock.depotsFor(List.of(11L));
            }

            assertThat(tokenRequests("pricing:read")).isEqualTo(1);
            assertThat(tokenRequests("inventory:read")).isEqualTo(1);
            assertThat(pricing.requests()).extracting(Request::authorization).containsOnly(
                    pricing.requests().get(0).authorization());
        });
    }

    // --- Aucun jeton de service ailleurs ----------------------------------------------

    @Test
    void lesAutresClientsNEnvoientJamaisLeJetonDeService() {
        catalog().run(context -> {
            new OrderHttpAdapter(context.getBean("orderClient", RestClient.class))
                    .deliveredRefs(USER_TOKEN, List.of("REF-1"));
            new IdentityHttpAdapter(context.getBean("identityClient", RestClient.class)).profile(USER_TOKEN);
            context.getBean("geminiHttp", RestClient.class).post().uri("/v1beta/models/x:generateContent")
                    .body("{}").retrieve().toBodilessEntity();

            // order et identity relaient le jeton de l'utilisateur tel quel ; Gemini n'en reçoit aucun.
            assertThat(neighbours.requests()).extracting(Request::authorization)
                    .containsExactly("Bearer " + USER_TOKEN, null);
            assertThat(identity.requests()).singleElement()
                    .satisfies(request -> assertThat(request.authorization()).isEqualTo("Bearer " + USER_TOKEN));
            assertThat(tokenRequests("pricing:read") + tokenRequests("inventory:read")).isZero();
            // Ce qui est relayé reste la session du client (RS256, rôle client), jamais un jeton de service.
            assertThat(TokenFixtures.publicKeys().sessions().decode(USER_TOKEN).getClaimAsString(JwtKeys.ROLE_CLAIM))
                    .isEqualTo("client");
        });
    }

    // --- identity-service indisponible, secrets et journaux ------------------------------

    @Test
    void identityInjoignableLeCatalogueDegradeSansAppelerPricingNiFuiterDeSecret() {
        List<ILoggingEvent> events = captureLogs(() -> catalog("http://127.0.0.1:" + closedPort(),
                "labeco.service-tokens.client-secret=" + SECRET).run(context -> {
            PricingHttpAdapter adapter = new PricingHttpAdapter(context.getBean("pricingClient", RestClient.class));

            // Comme quand pricing-service ne répond pas : catalogue servi sans tarifs.
            assertThat(adapter.pricesFor(List.of(11L))).isEmpty();
        }));

        // Jamais d'appel à pricing-service sans jeton.
        assertThat(pricing.count()).isZero();
        String journal = journal(events);
        assertThat(journal).contains("identity-service injoignable").doesNotContain(SECRET);
    }

    @Test
    void niLeSecretNiLesJetonsNApparaissentDansLesJournaux() {
        List<String> tokens = new ArrayList<>();
        List<ILoggingEvent> events = captureLogs(() -> catalog().run(context -> {
            new PricingHttpAdapter(context.getBean("pricingClient", RestClient.class)).pricesFor(List.of(11L));
            new InventoryHttpAdapter(context.getBean("inventoryClient", RestClient.class)).availabilityFor(List.of(11L));
        }));
        pricing.requests().forEach(request -> tokens.add(request.authorization().substring("Bearer ".length())));
        inventory.requests().forEach(request -> tokens.add(request.authorization().substring("Bearer ".length())));

        String journal = journal(events);
        assertThat(tokens).hasSize(2);
        assertThat(journal).doesNotContain(SECRET, basic(CATALOG, SECRET).substring("Basic ".length()));
        tokens.forEach(token -> assertThat(journal).doesNotContain(token));
    }

    @Test
    void sansSecretConfigureLeDeveloppementPresenteLeSecretDeDeveloppementEtLaProductionRefuseDeDemarrer() {
        catalog(identity.url()).run(context -> {
            new PricingHttpAdapter(context.getBean("pricingClient", RestClient.class)).pricesFor(List.of(11L));

            assertThat(identity.requests().get(0).authorization())
                    .isEqualTo(basic(CATALOG, ServiceCredentials.developmentSecret(CATALOG)));
        });
        catalog(identity.url(), "labeco.environment=production").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining("CATALOG_SERVICE_SECRET");
        });
    }

    // --- Outils -------------------------------------------------------------------------

    private static List<ILoggingEvent> captureLogs(Runnable action) {
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
        try {
            action.run();
        } finally {
            root.detachAppender(appender);
        }
        return appender.list;
    }

    private static String journal(List<ILoggingEvent> events) {
        return events.stream()
                .map(event -> event.getFormattedMessage() + (event.getThrowableProxy() == null ? ""
                        : ThrowableProxyUtil.asString(event.getThrowableProxy())))
                .collect(Collectors.joining("\n"));
    }

    private static int closedPort() {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
