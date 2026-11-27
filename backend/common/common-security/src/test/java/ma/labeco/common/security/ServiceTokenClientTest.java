package ma.labeco.common.security;

import static java.nio.charset.StandardCharsets.UTF_8;
import static ma.labeco.common.security.ServiceNames.CATALOG;
import static ma.labeco.common.security.ServiceNames.INVENTORY;
import static ma.labeco.common.security.ServiceNames.PRICING;
import static ma.labeco.common.security.ServicePermission.INVENTORY_READ;
import static ma.labeco.common.security.ServicePermission.PRICING_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.nimbusds.jwt.SignedJWT;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import ma.labeco.common.security.FakeIdentity.Reply;
import ma.labeco.common.security.FakeIdentity.Request;
import ma.labeco.common.security.ServiceTokenException.Reason;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.web.client.RestClient;

/**
 * Client de jetons de service face à un identity-service simulé par un vrai
 * serveur HTTP local. Secret et clés propres aux tests.
 */
class ServiceTokenClientTest {

    /** Secret de test, jamais celui d'un déploiement ; sans caractère à encoder, pour comparer l'en-tête. */
    private static final String SECRET = "secret-de-test-du-catalogue-0123456789";  // gitleaks:allow
    private static final ServiceCredentials CREDENTIALS = new ServiceCredentials(CATALOG, SECRET);
    private static final String BASIC_VALUE =
            Base64.getEncoder().encodeToString((CATALOG + ":" + SECRET).getBytes(UTF_8));

    private static final JwtEncoder IDENTITY_SIGNER = JwtKeys.encoder(
            RsaKeys.signingKey((RSAPrivateKey) rsa().getPrivate()));

    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-22T10:00:00Z"));
    private FakeIdentity identity;
    private ServiceTokenClient tokens;

    /** Horloge avancée à la main par le test. */
    static final class MutableClock extends Clock {

        private volatile Instant now;

        MutableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private static KeyPair rsa() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @BeforeEach
    void start() throws IOException {
        identity = FakeIdentity.start();
        tokens = client(identity.url(), 2000);
    }

    @AfterEach
    void stop() {
        identity.close();
    }

    /** Même fabrique et mêmes délais que les clients HTTP des services. */
    private static SimpleClientHttpRequestFactory factory(int readTimeoutMillis) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(readTimeoutMillis);
        return factory;
    }

    private ServiceTokenClient client(String url, int readTimeoutMillis) {
        RestClient http = RestClient.builder().baseUrl(url).requestFactory(factory(readTimeoutMillis)).build();
        return new ServiceTokenClient(http, CREDENTIALS, clock);
    }

    /** Jeton tel qu'identity-service le signera : RS256, identifiant unique (deux jetons ne se ressemblent pas). */
    private String jwt(String subject, String audience, String scope, Instant expiresAt) {
        // Un jeton déjà expiré a été émis avant son expiration (Spring refuse l'inverse).
        Instant issuedAt = expiresAt != null && !expiresAt.isAfter(clock.instant())
                ? expiresAt.minusSeconds(300) : clock.instant();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject(subject)
                .issuedAt(issuedAt)
                .id(UUID.randomUUID().toString())
                .claim(JwtKeys.ROLE_CLAIM, JwtKeys.SERVICE_ROLE)
                .claim(JwtKeys.SCOPE_CLAIM, scope);
        if (expiresAt != null) {
            claims.expiresAt(expiresAt);
        }
        if (audience != null) {
            claims.audience(List.of(audience));
        }
        return IDENTITY_SIGNER.encode(JwtEncoderParameters.from(JwtKeys.header(), claims.build())).getTokenValue();
    }

    private static String tokenResponse(String accessToken, long expiresIn, String scope) {
        return "{\"access_token\":\"" + accessToken + "\",\"token_type\":\"Bearer\",\"expires_in\":" + expiresIn
                + (scope == null ? "" : ",\"scope\":\"" + scope + "\"") + "}";
    }

    /** Réponse d'identity-service : un jeton pour les permissions demandées, adressé à leur détenteur. */
    private Reply grant(Request request) {
        return grant(request, 300);
    }

    private Reply grant(Request request, long ttlSeconds) {
        String scope = request.form().get("scope");
        String audience = ServicePermission.named(scope.split(" ")[0])
                .map(ServicePermission::audience)
                .orElse(INVENTORY);
        String token = jwt(CATALOG, audience, scope, clock.instant().plusSeconds(ttlSeconds));
        return Reply.json(200, tokenResponse(token, ttlSeconds, scope));
    }

    private static ServiceTokenException failure(ThrowingCallable call) {
        Throwable thrown = catchThrowable(call);
        assertThat(thrown).isInstanceOf(ServiceTokenException.class);
        return (ServiceTokenException) thrown;
    }

    /** Lance les appels au même instant ; chaque résultat est la valeur rendue ou l'exception levée. */
    private static List<Object> concurrently(int threads, IntFunction<String> call) throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return call.apply(index);
                }));
            }
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<String> future : futures) {
                try {
                    results.add(future.get(10, TimeUnit.SECONDS));
                } catch (ExecutionException e) {
                    results.add(e.getCause());
                } catch (TimeoutException e) {
                    throw new AssertionError("Un appel est resté bloqué.", e);
                }
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    // --- Récupération et cache -----------------------------------------------------

    @Test
    void lePremierAppelDemandeUnJetonEnClientCredentials() throws Exception {
        identity.respond(this::grant);

        String token = tokens.token(PRICING_READ);

        assertThat(identity.requests()).singleElement().satisfies(request -> {
            assertThat(request.method()).isEqualTo("POST");
            assertThat(request.path()).isEqualTo("/oauth2/token");
            assertThat(request.authorization()).isEqualTo("Basic " + BASIC_VALUE);
            assertThat(request.contentType()).startsWith("application/x-www-form-urlencoded");
            assertThat(request.form())
                    .containsEntry("grant_type", "client_credentials")
                    .containsEntry("scope", "pricing:read");
        });
        assertThat(SignedJWT.parse(token).getJWTClaimsSet().getAudience()).containsExactly(PRICING);
    }

    @Test
    void leDeuxiemeAppelReprendLeJetonEnCache() {
        identity.respond(this::grant);
        String first = tokens.token(PRICING_READ);

        clock.advance(Duration.ofSeconds(200)); // reste 100 s, au-delà de la marge de 60 s
        String second = tokens.token(PRICING_READ);

        assertThat(second).isEqualTo(first);
        assertThat(identity.count()).isEqualTo(1);
    }

    @Test
    void unJetonProcheDeSonExpirationEstRenouvele() {
        identity.respond(this::grant);
        String first = tokens.token(PRICING_READ);

        clock.advance(Duration.ofSeconds(250)); // reste 50 s, moins que la marge de 60 s
        String renewed = tokens.token(PRICING_READ);

        assertThat(renewed).isNotEqualTo(first);
        assertThat(identity.count()).isEqualTo(2);
    }

    @Test
    void unJetonExpireEstRenouveleEtJamaisRendu() {
        identity.respond(this::grant);
        String first = tokens.token(PRICING_READ);

        clock.advance(Duration.ofMinutes(10));

        assertThat(tokens.token(PRICING_READ)).isNotEqualTo(first);
        assertThat(identity.count()).isEqualTo(2);
    }

    @Test
    void unJetonDeCourteDureeEstRenouveleAMiVieSansHarcelerIdentity() {
        identity.respond(request -> grant(request, 30));
        String first = tokens.token(PRICING_READ);

        clock.advance(Duration.ofSeconds(10));
        assertThat(tokens.token(PRICING_READ)).isEqualTo(first);
        clock.advance(Duration.ofSeconds(6)); // 16 s sur 30 : moitié de vie passée
        assertThat(tokens.token(PRICING_READ)).isNotEqualTo(first);
        assertThat(identity.count()).isEqualTo(2);
    }

    @Test
    void chaqueDestinataireASonPropreJeton() {
        identity.respond(this::grant);

        String forPricing = tokens.token(PRICING_READ);
        String forInventory = tokens.token(INVENTORY_READ);

        assertThat(forPricing).isNotEqualTo(forInventory);
        assertThat(tokens.token(PRICING_READ)).isEqualTo(forPricing);
        assertThat(tokens.token(INVENTORY_READ)).isEqualTo(forInventory);
        assertThat(identity.requests()).extracting(request -> request.form().get("scope"))
                .containsExactly("pricing:read", "inventory:read");
    }

    @Test
    void desPermissionsDifferentesDonnentDesJetonsDifferentsMaisLOrdreNeComptePas() {
        identity.respond(this::grant);

        String read = tokens.token(INVENTORY, List.of("inventory:read"));
        String export = tokens.token(INVENTORY, List.of("inventory:export"));
        String both = tokens.token(INVENTORY, List.of("inventory:read", "inventory:export"));
        String bothAgain = tokens.token(INVENTORY, List.of("inventory:export", "inventory:read"));

        assertThat(List.of(read, export, both)).doesNotHaveDuplicates();
        assertThat(bothAgain).isEqualTo(both);
        assertThat(identity.count()).isEqualTo(3);
        assertThat(identity.requests().get(2).form()).containsEntry("scope", "inventory:export inventory:read");
    }

    @Test
    void invaliderLeCacheFaitRedemanderUnJeton() {
        identity.respond(this::grant);
        String first = tokens.token(PRICING_READ);

        tokens.invalidate(PRICING_READ);

        assertThat(tokens.token(PRICING_READ)).isNotEqualTo(first);
        assertThat(identity.count()).isEqualTo(2);
    }

    // --- Erreurs -------------------------------------------------------------------

    @Test
    void identityInjoignableFaitEchouerLAppel() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closedPort = socket.getLocalPort();
        }
        ServiceTokenClient offline = client("http://127.0.0.1:" + closedPort, 2000);

        ServiceTokenException error = failure(() -> offline.token(PRICING_READ));

        assertThat(error.reason()).isEqualTo(Reason.UNREACHABLE);
        assertThat(error).hasMessageContaining("catalog-service -> pricing-service [pricing:read]");
    }

    @Test
    void identityEnErreurServeurFaitEchouerLAppel() {
        identity.respond(request -> Reply.json(503, "{}"));

        assertThat(failure(() -> tokens.token(PRICING_READ)).reason()).isEqualTo(Reason.UNREACHABLE);
    }

    @Test
    void unDelaiDepasseEstSignaleCommeTel() {
        identity.respond(request -> grant(request).delayed(1500));
        ServiceTokenClient impatient = client(identity.url(), 300);

        assertThat(failure(() -> impatient.token(PRICING_READ)).reason()).isEqualTo(Reason.TIMEOUT);
    }

    @Test
    void desIdentifiantsRefusesSontSignalesSansRecopierLaReponse() {
        // Un identity-service qui renverrait le secret dans sa description : rien n'en est recopié.
        identity.respond(request -> Reply.json(401,
                "{\"error\":\"invalid_client\",\"error_description\":\"secret " + SECRET + " inconnu\"}"));

        ServiceTokenException error = failure(() -> tokens.token(PRICING_READ));

        assertThat(error.reason()).isEqualTo(Reason.INVALID_CLIENT);
        assertThat(error).hasMessageContaining("refuses").hasMessageNotContaining(SECRET);
        assertThat(error.getCause()).isNull();
    }

    @Test
    void desIdentifiantsRefusesEn400SontAussiReconnus() {
        identity.respond(request -> Reply.json(400, "{\"error\":\"invalid_client\"}"));

        ServiceTokenException error = failure(() -> tokens.token(PRICING_READ));

        assertThat(error.reason()).isEqualTo(Reason.INVALID_CLIENT);
        assertThat(error).hasMessageContaining("invalid_client");
    }

    @Test
    void unePermissionRefuseeOuAccordeeEnPartieFaitEchouerLAppel() {
        identity.respond(request -> Reply.json(400, "{\"error\":\"invalid_scope\"}"));
        assertThat(failure(() -> tokens.token(PRICING_READ)).reason()).isEqualTo(Reason.PERMISSION_DENIED);

        // Jeton délivré, mais pour moins que demandé.
        String partial = jwt(CATALOG, INVENTORY, "inventory:read", clock.instant().plusSeconds(300));
        identity.respond(request -> Reply.json(200, tokenResponse(partial, 300, "inventory:read")));
        assertThat(failure(() -> tokens.token(INVENTORY, List.of("inventory:read", "inventory:export"))).reason())
                .isEqualTo(Reason.PERMISSION_DENIED);
    }

    @Test
    void uneDemandeRefuseePourUneAutreRaisonEstDistinguee() {
        identity.respond(request -> Reply.json(400, "{\"error\":\"unsupported_grant_type\"}"));

        ServiceTokenException error = failure(() -> tokens.token(PRICING_READ));

        assertThat(error.reason()).isEqualTo(Reason.REJECTED);
        assertThat(error).hasMessageContaining("unsupported_grant_type");
    }

    @Test
    void uneReponseHttpInvalideEstRefusee() {
        identity.respond(request -> Reply.of(200, "text/html", "<html>Portail captif</html>"));
        ServiceTokenException html = failure(() -> tokens.token(PRICING_READ));
        assertThat(html.reason()).isEqualTo(Reason.INVALID_RESPONSE);
        assertThat(html).hasMessageContaining("JSON attendu");

        identity.respond(request -> Reply.json(200, "pas du JSON"));
        assertThat(failure(() -> tokens.token(PRICING_READ))).hasMessageContaining("JSON illisible");

        // Redirection : jamais suivie pour un POST, donc jamais d'identifiants envoyés ailleurs.
        identity.respond(request -> Reply.of(302, "text/plain", ""));
        assertThat(failure(() -> tokens.token(PRICING_READ))).hasMessageContaining("statut HTTP 302");
    }

    /** Réponse 200 inexploitable, et le passage du message d'erreur qui le dit. */
    private record Broken(String expectedMessage, String body) {
    }

    @Test
    void uneReponseSansJetonExploitableEstRefusee() {
        Instant in5Minutes = clock.instant().plusSeconds(300);
        String valid = jwt(CATALOG, PRICING, "pricing:read", in5Minutes);
        String hs256 = TokenFixtures.signHs256("cle-hmac-de-test-de-trente-deux-octets",
                JwtClaimsSet.builder().issuer(JwtKeys.ISSUER).subject(CATALOG).audience(List.of(PRICING))
                        .expiresAt(in5Minutes));
        List<Broken> responses = List.of(
                new Broken("access_token absent", "{\"token_type\":\"Bearer\",\"expires_in\":300}"),
                new Broken("access_token absent", "{\"access_token\":\" \",\"token_type\":\"Bearer\",\"expires_in\":300}"),
                new Broken("access_token malforme",
                        "{\"access_token\":\"abc\\r\\nX-Injecte: 1\",\"token_type\":\"Bearer\",\"expires_in\":300}"),
                new Broken("token_type Bearer attendu",
                        "{\"access_token\":\"" + valid + "\",\"token_type\":\"mac\",\"expires_in\":300}"),
                new Broken("expires_in absent", "{\"access_token\":\"" + valid + "\",\"token_type\":\"Bearer\"}"),
                new Broken("JWT attendu", tokenResponse("jeton-opaque", 300, null)),
                new Broken("RS256", tokenResponse(hs256, 300, null)),
                new Broken("audience du jeton", tokenResponse(jwt(CATALOG, INVENTORY, "pricing:read", in5Minutes), 300, null)),
                new Broken("sujet du jeton", tokenResponse(jwt(ServiceNames.ORDER, PRICING, "pricing:read", in5Minutes), 300, null)),
                new Broken("jeton sans expiration", tokenResponse(jwt(CATALOG, PRICING, "pricing:read", null), 300, null)));

        for (Broken broken : responses) {
            identity.respond(request -> Reply.json(200, broken.body()));
            ServiceTokenException error = failure(() -> tokens.token(PRICING_READ));
            assertThat(error.reason()).as(broken.expectedMessage()).isEqualTo(Reason.INVALID_RESPONSE);
            assertThat(error).hasMessageContaining(broken.expectedMessage());
        }
    }

    @Test
    void unJetonDejaExpireALaReceptionEstRefuse() {
        String expired = jwt(CATALOG, PRICING, "pricing:read", clock.instant().minusSeconds(1));
        identity.respond(request -> Reply.json(200, tokenResponse(expired, 300, "pricing:read")));

        assertThat(failure(() -> tokens.token(PRICING_READ)).reason()).isEqualTo(Reason.EXPIRED_TOKEN);
    }

    @Test
    void siIdentityTombeLeJetonEncoreValableServiJusquaSonExpirationMaisPasAuDela() {
        identity.respond(this::grant);
        String first = tokens.token(PRICING_READ);
        identity.respond(request -> Reply.json(503, "{}"));

        clock.advance(Duration.ofSeconds(250)); // à renouveler, encore valable 50 s
        assertThat(tokens.token(PRICING_READ)).isEqualTo(first);

        clock.advance(Duration.ofSeconds(45)); // plus que 5 s : il n'arriverait pas valide
        assertThat(failure(() -> tokens.token(PRICING_READ)).reason()).isEqualTo(Reason.UNREACHABLE);
        assertThat(identity.count()).isEqualTo(3);
    }

    // --- Accès concurrents -----------------------------------------------------------

    @Test
    void desAppelsSimultanesNeProvoquentQuUneDemandeParJeton() throws Exception {
        identity.respond(request -> grant(request).delayed(300));

        List<Object> results = concurrently(16, i -> tokens.token(i % 2 == 0 ? PRICING_READ : INVENTORY_READ));

        assertThat(results).allMatch(String.class::isInstance);
        assertThat(new HashSet<>(results)).hasSize(2);
        assertThat(identity.count()).isEqualTo(2);
    }

    @Test
    void desAppelsSimultanesPendantUnePanneNInterrogentIdentityQuUneFois() throws Exception {
        identity.respond(request -> Reply.json(503, "{}").delayed(300));

        List<Object> results = concurrently(12, i -> tokens.token(PRICING_READ));

        assertThat(results).hasSize(12).allSatisfy(result -> assertThat(result)
                .isInstanceOfSatisfying(ServiceTokenException.class,
                        error -> assertThat(error.reason()).isEqualTo(Reason.UNREACHABLE)));
        assertThat(identity.count()).isEqualTo(1);
    }

    // --- Journaux ------------------------------------------------------------------------

    @Test
    void niLeSecretNiLesJetonsNApparaissentDansLesJournauxNiLesErreurs() {
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        Logger clientLogger = (Logger) LoggerFactory.getLogger(ServiceTokenClient.class);
        Level previousLevel = clientLogger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
        clientLogger.setLevel(Level.DEBUG);
        List<String> issued = new ArrayList<>();
        Throwable refused;
        try {
            identity.respond(this::grant);
            issued.add(tokens.token(PRICING_READ));                  // obtenu (DEBUG)
            identity.respond(request -> Reply.json(503, "{}"));
            clock.advance(Duration.ofSeconds(250));
            issued.add(tokens.token(PRICING_READ));                  // conservé malgré la panne (WARN)
            identity.respond(request -> Reply.json(401,
                    "{\"error\":\"invalid_client\",\"error_description\":\"" + SECRET + "\"}"));
            refused = catchThrowable(() -> tokens.token(INVENTORY_READ)); // refusé (WARN)
        } finally {
            root.detachAppender(appender);
            clientLogger.setLevel(previousLevel);
        }

        String journal = appender.list.stream()
                .map(event -> event.getFormattedMessage() + (event.getThrowableProxy() == null ? ""
                        : ThrowableProxyUtil.asString(event.getThrowableProxy())))
                .collect(Collectors.joining("\n"));
        assertThat(journal).contains("catalog-service -> pricing-service [pricing:read]", "jeton actuel reste utilise",
                "catalog-service -> inventory-service [inventory:read]");
        assertThat(journal).doesNotContain(SECRET, BASIC_VALUE);
        issued.forEach(token -> assertThat(journal).doesNotContain(token));
        assertThat(refused).isInstanceOf(ServiceTokenException.class).hasMessageNotContaining(SECRET);
        assertThat(CREDENTIALS.toString()).contains(CATALOG).doesNotContain(SECRET);
    }

    // --- Intercepteur pour RestClient ------------------------------------------------------

    @Test
    void lIntercepteurAjouteLeJetonDeServiceEtLeRedemandeApresUn401() throws IOException {
        identity.respond(this::grant);
        try (FakeIdentity pricing = FakeIdentity.start()) {
            AtomicInteger calls = new AtomicInteger();
            pricing.respond(request -> calls.incrementAndGet() == 1 ? Reply.json(401, "{}") : Reply.json(200, "{}"));
            RestClient pricingClient = RestClient.builder()
                    .baseUrl(pricing.url())
                    .requestFactory(factory(2000))
                    .requestInterceptor(tokens.bearer(PRICING_READ))
                    .build();

            assertThatThrownBy(() -> pricingClient.post().uri("/api/pricing/prices").body("{}")
                    .retrieve().toBodilessEntity()).isInstanceOf(RuntimeException.class);
            pricingClient.post().uri("/api/pricing/prices").body("{}").retrieve().toBodilessEntity();

            List<Request> received = pricing.requests();
            assertThat(received).hasSize(2);
            assertThat(received.get(0).authorization()).startsWith("Bearer ey");
            assertThat(received.get(1).authorization()).startsWith("Bearer ey")
                    .isNotEqualTo(received.get(0).authorization());
            assertThat(identity.count()).isEqualTo(2);
        }
    }

    @Test
    void lIntercepteurNeRemplaceJamaisLeJetonDUnUtilisateur() throws IOException {
        identity.respond(this::grant);
        try (FakeIdentity order = FakeIdentity.start()) {
            order.respond(request -> Reply.json(200, "[]"));
            RestClient orderClient = RestClient.builder()
                    .baseUrl(order.url())
                    .requestFactory(factory(2000))
                    .requestInterceptor(tokens.bearer(PRICING_READ))
                    .build();

            assertThatThrownBy(() -> orderClient.post().uri("/api/orders/delivered-refs")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer jeton-utilisateur").body("{}")
                    .retrieve().toBodilessEntity()).isInstanceOf(IllegalStateException.class);
            assertThat(order.count()).isZero();
            assertThat(identity.count()).isZero();
        }
    }

    // --- Demandes incohérentes ------------------------------------------------------------

    @Test
    void uneDemandeIncoherenteEstRefuseeSansInterrogerIdentity() {
        assertThatThrownBy(() -> tokens.token(INVENTORY, List.of("pricing:read")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("pricing-service");
        assertThatThrownBy(() -> tokens.token(PRICING, List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tokens.token(PRICING, List.of("pricing read")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tokens.token("Pricing Service", List.of("pricing:read")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(identity.count()).isZero();
    }

    @Test
    void lesIdentifiantsSontControlesEtLeSecretMasque() {
        assertThat(CREDENTIALS.toString()).isEqualTo("ServiceCredentials[clientId=catalog-service, secret=******]");
        assertThatThrownBy(() -> new ServiceCredentials("Catalog Service", SECRET))
                .isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining(SECRET);
        assertThatThrownBy(() -> new ServiceCredentials(CATALOG, " ")).isInstanceOf(IllegalArgumentException.class);
    }
}
