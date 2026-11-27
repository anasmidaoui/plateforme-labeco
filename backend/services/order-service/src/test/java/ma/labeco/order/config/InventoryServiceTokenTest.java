package ma.labeco.order.config;

import static java.nio.charset.StandardCharsets.UTF_8;
import static ma.labeco.common.security.ServiceNames.INVENTORY;
import static ma.labeco.common.security.ServiceNames.ORDER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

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
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.FakeIdentity;
import ma.labeco.common.security.FakeIdentity.Reply;
import ma.labeco.common.security.FakeIdentity.Request;
import ma.labeco.common.security.ServiceCredentials;
import ma.labeco.common.security.ServiceTokenClient;
import ma.labeco.common.security.TokenFixtures;
import ma.labeco.order.application.port.InventoryPort.ShortStock;
import ma.labeco.order.application.port.InventoryPort.StockLine;
import ma.labeco.order.infrastructure.http.InventoryHttpAdapter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;

/**
 * Câblage réel des clients HTTP d'order-service (HttpClientsConfig et le
 * RestClient.Builder de Spring Boot) : le stock des commandes passe par le
 * jeton RS256 qu'identity-service délivre à order-service. identity,
 * inventory et catalog sont simulés par de vrais serveurs HTTP locaux ; les
 * appels passent par l'adaptateur existant, inchangé.
 */
class InventoryServiceTokenTest {

    /** Secret de test, jamais celui d'un déploiement. */
    private static final String SECRET = "secret-de-test-des-commandes-0123456789abcd";
    private static final List<StockLine> LINES = List.of(new StockLine(11, 2));

    private FakeIdentity identity;
    private FakeIdentity inventory;
    private FakeIdentity catalog;
    private volatile long tokenLifetimeSeconds = 300;

    @BeforeEach
    void start() throws IOException {
        identity = FakeIdentity.start();
        identity.respond(this::issueToken);
        inventory = FakeIdentity.start();
        inventory.respond(request -> Reply.of(204, "application/json", ""));
        catalog = FakeIdentity.start();
        catalog.respond(request -> Reply.json(200, "[]"));
    }

    @AfterEach
    void stop() {
        identity.close();
        inventory.close();
        catalog.close();
    }

    /** identity-service simulé : un jeton RS256 pour order-service, adressé à inventory-service. */
    private Reply issueToken(Request request) {
        String scope = request.form().get("scope");
        Instant now = Instant.now();
        String token = TokenFixtures.sign(TokenFixtures.serviceClaims(ORDER, INVENTORY, scope)
                .issuedAt(now).expiresAt(now.plusSeconds(tokenLifetimeSeconds)));
        return Reply.json(200, "{\"access_token\":\"" + token + "\",\"token_type\":\"Bearer\",\"expires_in\":"
                + tokenLifetimeSeconds + ",\"scope\":\"" + scope + "\"}");
    }

    private ApplicationContextRunner order(String identityUrl, String... properties) {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
                .withUserConfiguration(HttpClientsConfig.class)
                .withPropertyValues(
                        "spring.application.name=order-service",
                        "labeco.services.identity-url=" + identityUrl,
                        "labeco.services.inventory-url=" + inventory.url(),
                        "labeco.services.catalog-url=" + catalog.url())
                .withPropertyValues(properties);
    }

    private ApplicationContextRunner order() {
        return order(identity.url(), "labeco.service-tokens.client-secret=" + SECRET);
    }

    private static InventoryHttpAdapter adapter(org.springframework.context.ApplicationContext context) {
        return new InventoryHttpAdapter(context.getBean("inventoryClient", RestClient.class));
    }

    private static String basic(String clientId, String secret) {
        return "Basic " + Base64.getEncoder().encodeToString((clientId + ":" + secret).getBytes(UTF_8));
    }

    private long tokenRequests() {
        return identity.requests().stream().filter(r -> ServiceTokenClient.TOKEN_PATH.equals(r.path())).count();
    }

    // --- Le jeton demandé à identity-service et présenté à inventory-service ----------------

    @Test
    void laReservationPresenteLeJetonRs256DOrderAdresseAInventory() throws ParseException {
        order().run(context -> adapter(context).reserve(500L, LINES));

        Request tokenRequest = identity.requests().get(0);
        assertThat(tokenRequest.path()).isEqualTo("/oauth2/token");
        assertThat(tokenRequest.authorization()).isEqualTo(basic(ORDER, SECRET));
        assertThat(tokenRequest.form()).containsEntry("grant_type", "client_credentials")
                .containsEntry("scope", "inventory:reserve");

        Request reservation = inventory.requests().get(0);
        assertThat(reservation.method()).isEqualTo("PUT");
        assertThat(reservation.path()).isEqualTo("/api/inventory/internal/orders/500/reservation");
        SignedJWT jwt = SignedJWT.parse(reservation.authorization().substring("Bearer ".length()));
        JWTClaimsSet claims = jwt.getJWTClaimsSet();
        assertThat(jwt.getHeader().getAlgorithm().getName()).isEqualTo("RS256");
        assertThat(claims.getSubject()).isEqualTo(ORDER);
        assertThat(claims.getAudience()).containsExactly(INVENTORY);
        assertThat(claims.getStringClaim("scope")).isEqualTo("inventory:reserve");
    }

    @Test
    void lesTroisOperationsGardentLeurContratEtPartagentLeJetonEnCache() {
        order().run(context -> {
            InventoryHttpAdapter stock = adapter(context);
            stock.reserve(500L, LINES);
            stock.ship(500L, LINES);
            stock.release(501L);
        });

        assertThat(tokenRequests()).isEqualTo(1);
        assertThat(inventory.requests()).extracting(request -> request.method() + " " + request.path())
                .containsExactly(
                        "PUT /api/inventory/internal/orders/500/reservation",
                        "POST /api/inventory/internal/orders/500/shipment",
                        "DELETE /api/inventory/internal/orders/501/reservation");
        assertThat(inventory.requests()).extracting(Request::authorization).containsOnly(
                inventory.requests().get(0).authorization());
    }

    @Test
    void unJetonProcheDeSonExpirationEstRenouvele() throws Exception {
        // Jeton de 12 s, renouvelé 10 s avant son expiration, donc après deux secondes.
        // (exp est arrondi à la seconde : une seconde de marge pour une machine chargée.)
        tokenLifetimeSeconds = 12;
        order().run(context -> {
            InventoryHttpAdapter stock = adapter(context);
            stock.reserve(500L, LINES);
            Thread.sleep(2200);
            stock.reserve(501L, LINES);
        });

        assertThat(tokenRequests()).isEqualTo(2);
        assertThat(inventory.requests().get(1).authorization())
                .isNotEqualTo(inventory.requests().get(0).authorization());
    }

    @Test
    void unRefus401DInventoryFaitRedemanderUnJeton() {
        AtomicInteger calls = new AtomicInteger();
        inventory.respond(request -> calls.incrementAndGet() == 1
                ? Reply.json(401, "{\"code\":\"SERVICE_TOKEN_REQUIRED\"}")
                : Reply.of(204, "application/json", ""));

        order().run(context -> {
            InventoryHttpAdapter stock = adapter(context);
            // Le premier appel échoue proprement : rien n'est enregistré, comme avant.
            Throwable refused = catchThrowable(() -> stock.reserve(500L, LINES));
            assertThat(refused).isInstanceOfSatisfying(BusinessException.class,
                    error -> assertThat(error.getCode()).isEqualTo("INVENTORY_UNAVAILABLE"));
            stock.reserve(500L, LINES);
        });

        assertThat(tokenRequests()).isEqualTo(2);
    }

    // --- Erreurs : jamais un succès silencieux ------------------------------------------

    @Test
    void identityInjoignableLaReservationEchoueSansToucherAuStock() {
        order("http://127.0.0.1:" + closedPort(), "labeco.service-tokens.client-secret=" + SECRET).run(context -> {
            Throwable refused = catchThrowable(() -> adapter(context).reserve(500L, LINES));

            assertThat(refused).isInstanceOfSatisfying(BusinessException.class,
                    error -> assertThat(error.getCode()).isEqualTo("INVENTORY_UNAVAILABLE"));
        });

        // Aucun appel à inventory-service sans jeton.
        assertThat(inventory.count()).isZero();
    }

    @Test
    void unStockInsuffisantResteUnRefusMetierAvecSonDetail() {
        inventory.respond(request -> Reply.json(409,
                "{\"code\":\"INSUFFICIENT_STOCK\",\"variantId\":11,\"available\":1,\"requested\":2}"));

        order().run(context -> {
            Throwable refused = catchThrowable(() -> adapter(context).reserve(500L, LINES));

            assertThat(refused).isInstanceOfSatisfying(ShortStock.class, shortStock -> {
                assertThat(shortStock.variantId()).isEqualTo(11);
                assertThat(shortStock.available()).isEqualTo(1);
                assertThat(shortStock.requested()).isEqualTo(2);
            });
        });
    }

    // --- Aucun jeton de service ailleurs, aucun secret dans les journaux -------------------------

    @Test
    void leClientDeCatalogNePresenteAucunJeton() {
        order().run(context -> context.getBean("catalogClient", RestClient.class).post()
                .uri("/api/catalog/variants/prices").body("{\"refs\":[\"REF-1\"]}").retrieve().toBodilessEntity());

        assertThat(catalog.requests()).singleElement()
                .satisfies(request -> assertThat(request.authorization()).isNull());
        assertThat(tokenRequests()).isZero();
    }

    @Test
    void niLeSecretNiLeJetonNApparaissentDansLesJournaux() {
        List<ILoggingEvent> events = captureLogs(() -> {
            order().run(context -> adapter(context).reserve(500L, LINES));
            order("http://127.0.0.1:" + closedPort(), "labeco.service-tokens.client-secret=" + SECRET)
                    .run(context -> catchThrowable(() -> adapter(context).reserve(500L, LINES)));
        });
        String token = inventory.requests().get(0).authorization().substring("Bearer ".length());

        String journal = events.stream()
                .map(event -> event.getFormattedMessage() + (event.getThrowableProxy() == null ? ""
                        : ThrowableProxyUtil.asString(event.getThrowableProxy())))
                .collect(Collectors.joining("\n"));
        assertThat(journal).contains("inventory-service : impossible de");
        assertThat(journal).doesNotContain(SECRET, basic(ORDER, SECRET).substring("Basic ".length()), token);
    }

    @Test
    void sansSecretLeDeveloppementPresenteLeSecretDeDeveloppementEtLaProductionRefuseDeDemarrer() {
        order(identity.url()).run(context -> adapter(context).reserve(500L, LINES));
        assertThat(identity.requests().get(0).authorization())
                .isEqualTo(basic(ORDER, ServiceCredentials.developmentSecret(ORDER)));

        order(identity.url(), "labeco.environment=production").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining("ORDER_SERVICE_SECRET");
        });
    }

    // --- Outils ---------------------------------------------------------------------------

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
        return new ArrayList<>(appender.list);
    }

    private static int closedPort() {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
