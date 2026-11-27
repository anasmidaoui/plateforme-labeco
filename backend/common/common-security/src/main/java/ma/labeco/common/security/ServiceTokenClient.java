package ma.labeco.common.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.util.JSONObjectUtils;
import com.nimbusds.jwt.JWT;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.JWTParser;
import com.nimbusds.jwt.SignedJWT;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.URLEncoder;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import ma.labeco.common.security.ServiceTokenException.Reason;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Jetons de service obtenus auprès d'identity-service et gardés en mémoire.
 *
 * <p>Protocole : sous-ensemble du flux « client credentials » d'OAuth 2.0
 * (RFC 6749 §4.4), pas un client OAuth 2.0 complet. {@code POST /oauth2/token},
 * le service s'authentifie en HTTP Basic (§2.3.1) et envoie
 * {@code grant_type=client_credentials} et {@code scope} ; la réponse JSON porte
 * access_token, token_type, expires_in et éventuellement scope (§5.1) ; un refus
 * porte un code error (§5.2). Pas de jeton de rafraîchissement : le flux n'en
 * prévoit pas (§4.4.3), on redemande simplement un jeton.
 *
 * <p>Cache : un jeton par client, destinataire et ensemble de permissions —
 * celui de pricing-service ne part jamais vers inventory-service. Il est
 * renouvelé avant son expiration, et des appels simultanés n'entraînent qu'une
 * seule demande à identity-service. Si identity-service ne répond pas, un jeton
 * encore valable est conservé ; sinon l'appel échoue avec une
 * {@link ServiceTokenException}. Jamais de jeton expiré, jamais de jeton
 * fabriqué sur place.
 *
 * <p>Ni le secret ni les jetons ne sont journalisés, ni repris dans les messages
 * d'erreur ; le corps brut des réponses d'identity-service non plus.
 */
public final class ServiceTokenClient {

    private static final Logger log = LoggerFactory.getLogger(ServiceTokenClient.class);

    /** Point d'émission des jetons d'identity-service. */
    public static final String TOKEN_PATH = "/oauth2/token";

    /** Renouvellement une minute avant l'expiration (à mi-vie pour un jeton plus court). */
    public static final Duration DEFAULT_RENEW_BEFORE = Duration.ofSeconds(60);

    /**
     * Validité restante minimale d'un jeton remis à l'appelant : il doit encore
     * être valable quand il arrive chez le destinataire.
     */
    static final Duration MIN_REMAINING = Duration.ofSeconds(10);

    /** Syntaxe b64token d'un jeton Bearer (RFC 6750 §2.1) : ni espace ni retour à la ligne dans l'en-tête. */
    private static final Pattern BEARER_TOKEN = Pattern.compile("[A-Za-z0-9\\-._~+/]+=*");

    /** Code d'erreur OAuth seul : le reste du corps d'une erreur n'est jamais recopié. */
    private static final Pattern OAUTH_ERROR = Pattern.compile("\"error\"\\s*:\\s*\"([A-Za-z_]{1,64})\"");

    private static final Pattern SERVICE_NAME = Pattern.compile("[a-z][a-z0-9-]*");

    private final RestClient identity;
    private final ServiceCredentials credentials;
    private final Clock clock;
    private final Duration renewBefore;
    private final ConcurrentMap<Key, Slot> slots = new ConcurrentHashMap<>();

    /**
     * @param identity    client HTTP vers identity-service, avec ses délais (le service le construit)
     * @param credentials identifiants de ce service
     */
    public ServiceTokenClient(RestClient identity, ServiceCredentials credentials, Clock clock) {
        this(identity, credentials, clock, DEFAULT_RENEW_BEFORE);
    }

    public ServiceTokenClient(RestClient identity, ServiceCredentials credentials, Clock clock, Duration renewBefore) {
        if (identity == null || credentials == null || clock == null) {
            throw new IllegalArgumentException("Client HTTP, identifiants et horloge sont requis.");
        }
        if (renewBefore == null || renewBefore.isNegative() || renewBefore.isZero()) {
            throw new IllegalArgumentException("La marge de renouvellement doit etre positive.");
        }
        this.identity = identity;
        this.credentials = credentials;
        this.clock = clock;
        this.renewBefore = renewBefore;
    }

    /** Jeton pour une permission de la matrice, adressé au service qui la détient. */
    public String token(ServicePermission permission) {
        return token(keyOf(permission));
    }

    /**
     * Jeton adressé à {@code audience}, portant ces permissions.
     *
     * @throws ServiceTokenException si identity-service ne délivre pas de jeton
     *     et qu'aucun jeton encore valable n'est en cache
     */
    public String token(String audience, Collection<String> permissions) {
        return token(key(audience, permissions));
    }

    /** Oublie le jeton en cache, ex. après un refus du destinataire : le prochain appel en redemande un. */
    public void invalidate(ServicePermission permission) {
        invalidate(keyOf(permission));
    }

    public void invalidate(String audience, Collection<String> permissions) {
        invalidate(key(audience, permissions));
    }

    /**
     * Intercepteur pour le RestClient d'un service destinataire : ajoute
     * {@code Authorization: Bearer <jeton de service>} à chaque requête, et
     * oublie le jeton si le destinataire le refuse (401). Ne se place que sur les
     * clients des services internes, jamais sur celui d'une API externe.
     */
    public ClientHttpRequestInterceptor bearer(ServicePermission permission) {
        return bearer(keyOf(permission));
    }

    public ClientHttpRequestInterceptor bearer(String audience, Collection<String> permissions) {
        return bearer(key(audience, permissions));
    }

    // --- Cache ---------------------------------------------------------------

    /** Un jeton par client, destinataire et ensemble de permissions (triées : l'ordre ne compte pas). */
    private record Key(String clientId, String audience, List<String> permissions) {

        String scope() {
            return String.join(" ", permissions);
        }

        @Override
        public String toString() {
            return clientId + " -> " + audience + " [" + scope() + "]";
        }
    }

    /** Jeton en cache : sa valeur n'apparaît pas dans toString(). */
    private record Issued(String value, Instant expiresAt, Instant renewAt) {

        @Override
        public String toString() {
            return "Issued[expiresAt=" + expiresAt + ", renewAt=" + renewAt + "]";
        }
    }

    private static final class Slot {

        private volatile Issued current;

        /** Demande en cours auprès d'identity-service ; gardée par le moniteur du Slot. */
        private CompletableFuture<Issued> renewal;
    }

    private String token(Key key) {
        Slot slot = slots.computeIfAbsent(key, ignored -> new Slot());
        Issued cached = slot.current;
        if (cached != null && clock.instant().isBefore(cached.renewAt())) {
            return cached.value();
        }
        CompletableFuture<Issued> renewal;
        boolean leader = false;
        synchronized (slot) {
            cached = slot.current;
            if (cached != null && clock.instant().isBefore(cached.renewAt())) {
                return cached.value();
            }
            // Une seule demande à la fois par jeton : les autres appelants attendent sa réponse.
            if (slot.renewal == null) {
                slot.renewal = new CompletableFuture<>();
                leader = true;
            }
            renewal = slot.renewal;
        }
        if (leader) {
            renew(key, slot, renewal);
        }
        try {
            return renewal.join().value();
        } catch (CompletionException e) {
            return fallback(cached, (ServiceTokenException) e.getCause());
        }
    }

    private void renew(Key key, Slot slot, CompletableFuture<Issued> renewal) {
        try {
            Issued issued = request(key);
            slot.current = issued;
            renewal.complete(issued);
        } catch (RuntimeException e) {
            ServiceTokenException failure = e instanceof ServiceTokenException known ? known
                    : new ServiceTokenException(Reason.INVALID_RESPONSE,
                            key + " : erreur inattendue (" + e.getClass().getSimpleName() + ").", e);
            // Une ligne par échec, écrite par le seul appelant qui a interrogé identity-service.
            Issued previous = slot.current;
            if (usable(previous)) {
                log.warn("Jeton de service {} : renouvellement impossible ({}), le jeton actuel reste utilise "
                        + "jusqu'a {}", key, failure.reason(), previous.expiresAt());
            } else {
                log.warn("Jeton de service indisponible : {}", failure.getMessage());
            }
            renewal.completeExceptionally(failure);
        } finally {
            if (!renewal.isDone()) {
                // Erreur de la JVM : ceux qui attendent ne doivent pas rester bloqués.
                renewal.completeExceptionally(
                        new ServiceTokenException(Reason.INVALID_RESPONSE, key + " : demande interrompue."));
            }
            synchronized (slot) {
                slot.renewal = null;
            }
        }
    }

    /**
     * Renouvellement impossible : le jeton actuel sert encore s'il lui reste
     * assez de validité, sinon l'appel échoue. Jamais de jeton expiré.
     */
    private String fallback(Issued previous, ServiceTokenException failure) {
        if (usable(previous)) {
            return previous.value();
        }
        throw failure;
    }

    /** Encore assez valable pour arriver valide chez le destinataire. */
    private boolean usable(Issued issued) {
        return issued != null && clock.instant().isBefore(issued.expiresAt().minus(MIN_REMAINING));
    }

    private void invalidate(Key key) {
        Slot slot = slots.get(key);
        if (slot != null) {
            slot.current = null;
        }
    }

    private ClientHttpRequestInterceptor bearer(Key key) {
        return (request, body, execution) -> {
            if (request.getHeaders().containsKey(HttpHeaders.AUTHORIZATION)) {
                throw new IllegalStateException("Requete vers " + key.audience() + " deja munie d'un en-tete "
                        + "Authorization : un jeton de service ne remplace jamais celui d'un utilisateur.");
            }
            request.getHeaders().setBearerAuth(token(key));
            ClientHttpResponse response = execution.execute(request, body);
            if (response.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()) {
                // Clé tournée, identity-service redémarré… : le prochain appel redemandera un jeton.
                log.warn("Jeton de service {} refuse (401) par le destinataire : il sera redemande.", key);
                invalidate(key);
            }
            return response;
        };
    }

    // --- Demande à identity-service --------------------------------------------

    private Issued request(Key key) {
        Instant requestedAt = clock.instant();
        ResponseEntity<String> response;
        try {
            response = identity.post()
                    .uri(TOKEN_PATH)
                    // RFC 6749 §2.3.1 : identifiant et secret encodés en formulaire, puis en Basic.
                    .headers(headers -> headers.setBasicAuth(formEncoded(credentials.clientId()),
                            formEncoded(credentials.secret()), StandardCharsets.UTF_8))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .accept(MediaType.APPLICATION_JSON)
                    .body("grant_type=client_credentials&scope=" + formEncoded(key.scope()))
                    .retrieve()
                    .toEntity(String.class);
        } catch (RestClientResponseException e) {
            throw refused(key, e);
        } catch (RestClientException e) {
            throw transport(key, e);
        }
        Issued issued = read(key, response, requestedAt);
        log.debug("Jeton de service obtenu : {}, valable jusqu'a {}", key, issued.expiresAt());
        return issued;
    }

    private Issued read(Key key, ResponseEntity<String> response, Instant requestedAt) {
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw invalid(key, "statut HTTP " + response.getStatusCode().value() + " inattendu");
        }
        MediaType type = response.getHeaders().getContentType();
        if (type == null || !MediaType.APPLICATION_JSON.isCompatibleWith(type)) {
            throw invalid(key, "JSON attendu");
        }
        Map<String, Object> body;
        try {
            body = JSONObjectUtils.parse(response.getBody() == null ? "" : response.getBody());
        } catch (ParseException e) {
            throw invalid(key, "JSON illisible");
        }

        String accessToken = text(body, "access_token");
        if (accessToken == null || accessToken.isBlank()) {
            throw invalid(key, "access_token absent");
        }
        if (!BEARER_TOKEN.matcher(accessToken).matches()) {
            throw invalid(key, "access_token malforme");
        }
        if (!"bearer".equalsIgnoreCase(text(body, "token_type"))) {
            throw invalid(key, "token_type Bearer attendu");
        }
        long expiresIn = body.get("expires_in") instanceof Number number ? number.longValue() : 0;
        if (expiresIn <= 0) {
            throw invalid(key, "expires_in absent ou invalide");
        }
        // Absent : identique à la demande (RFC 6749 §5.1). Présent : il doit tout couvrir.
        String granted = text(body, "scope");
        if (granted != null && !split(granted).containsAll(key.permissions())) {
            throw new ServiceTokenException(Reason.PERMISSION_DENIED,
                    key + " : identity-service n'a accorde qu'une partie des permissions.");
        }

        JWTClaimsSet claims = claims(key, accessToken);
        if (!credentials.clientId().equals(claims.getSubject())) {
            throw invalid(key, "sujet du jeton inattendu");
        }
        List<String> audience = claims.getAudience();
        if (audience == null || !audience.contains(key.audience())) {
            throw invalid(key, "audience du jeton inattendue");
        }
        Date exp = claims.getExpirationTime();
        if (exp == null) {
            throw invalid(key, "jeton sans expiration");
        }

        Instant expiresAt = earliest(requestedAt.plusSeconds(expiresIn), exp.toInstant());
        if (!clock.instant().isBefore(expiresAt.minus(MIN_REMAINING))) {
            throw new ServiceTokenException(Reason.EXPIRED_TOKEN,
                    key + " : jeton deja expire, ou presque, a sa reception.");
        }
        Duration lifetime = Duration.between(requestedAt, expiresAt);
        Duration margin = longest(MIN_REMAINING, shortest(renewBefore, lifetime.dividedBy(2)));
        return new Issued(accessToken, expiresAt, expiresAt.minus(margin));
    }

    /**
     * Claims du jeton, lus SANS vérifier sa signature : ils servent seulement à
     * refuser une réponse incohérente et à borner la durée du cache. Rien n'est
     * accordé ici sur leur foi ; le destinataire, lui, vérifie la signature.
     */
    private static JWTClaimsSet claims(Key key, String accessToken) {
        try {
            JWT jwt = JWTParser.parse(accessToken);
            if (!(jwt instanceof SignedJWT signed) || !JWSAlgorithm.RS256.equals(signed.getHeader().getAlgorithm())) {
                throw invalid(key, "jeton signe en RS256 attendu");
            }
            return jwt.getJWTClaimsSet();
        } catch (ParseException e) {
            throw invalid(key, "JWT attendu");
        }
    }

    /**
     * Réponse d'erreur d'identity-service : seul le code error en est retenu.
     * Sur un 401, HttpURLConnection (SimpleClientHttpRequestFactory, en mode
     * flux pour un POST) perd le corps : le statut suffit alors à conclure.
     */
    private static ServiceTokenException refused(Key key, RestClientResponseException e) {
        int status = e.getStatusCode().value();
        String error = oauthError(e.getResponseBodyAsString());
        String detail = " (HTTP " + status + (error == null ? "" : ", " + error) + ")";
        if (status >= 500) {
            return new ServiceTokenException(Reason.UNREACHABLE, key + " : identity-service en erreur" + detail + ".");
        }
        if (status == 401 || "invalid_client".equals(error)) {
            return new ServiceTokenException(Reason.INVALID_CLIENT,
                    key + " : identifiants du service refuses par identity-service" + detail + ".");
        }
        if (status == 403 || "invalid_scope".equals(error) || "unauthorized_client".equals(error)) {
            return new ServiceTokenException(Reason.PERMISSION_DENIED,
                    key + " : permission refusee par identity-service" + detail + ".");
        }
        return new ServiceTokenException(Reason.REJECTED, key + " : demande refusee par identity-service" + detail + ".");
    }

    /**
     * Échec de transport, classé d'après sa cause réelle. Avec HttpURLConnection
     * (SimpleClientHttpRequestFactory), le statut n'est lu qu'avec la réponse :
     * un délai de lecture dépassé arrive alors dans une RestClientException
     * générique, pas dans une ResourceAccessException.
     */
    private static ServiceTokenException transport(Key key, RestClientException e) {
        if (cause(e, SocketTimeoutException.class) != null || cause(e, HttpTimeoutException.class) != null) {
            return new ServiceTokenException(Reason.TIMEOUT, key + " : identity-service n'a pas repondu a temps.", e);
        }
        if (e instanceof ResourceAccessException || cause(e, IOException.class) != null) {
            return new ServiceTokenException(Reason.UNREACHABLE, key + " : identity-service injoignable.", e);
        }
        return invalid(key, "reponse illisible");
    }

    private static ServiceTokenException invalid(Key key, String problem) {
        return new ServiceTokenException(Reason.INVALID_RESPONSE,
                key + " : reponse d'identity-service invalide (" + problem + ").");
    }

    // --- Outils ------------------------------------------------------------------

    private Key keyOf(ServicePermission permission) {
        if (permission == null) {
            throw new IllegalArgumentException("Permission absente.");
        }
        return key(permission.audience(), List.of(permission.name()));
    }

    private Key key(String audience, Collection<String> permissions) {
        if (audience == null || !SERVICE_NAME.matcher(audience).matches()) {
            throw new IllegalArgumentException("Destinataire invalide : nom de service attendu, ex. pricing-service.");
        }
        if (permissions == null || permissions.isEmpty()) {
            throw new IllegalArgumentException("Au moins une permission est requise.");
        }
        TreeSet<String> sorted = new TreeSet<>();
        for (String permission : permissions) {
            if (!ServicePermission.isValidName(permission)) {
                throw new IllegalArgumentException("Permission invalide : ressource:action attendu, ex. pricing:read.");
            }
            ServicePermission.named(permission)
                    .filter(known -> !known.audience().equals(audience))
                    .ifPresent(known -> {
                        throw new IllegalArgumentException(
                                permission + " appartient a " + known.audience() + ", pas a " + audience + ".");
                    });
            sorted.add(permission);
        }
        return new Key(credentials.clientId(), audience, List.copyOf(sorted));
    }

    private static String formEncoded(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String text(Map<String, Object> body, String name) {
        return body.get(name) instanceof String value ? value : null;
    }

    private static Set<String> split(String scope) {
        return Arrays.stream(scope.trim().split("\\s+")).collect(Collectors.toSet());
    }

    private static String oauthError(String body) {
        if (body == null) {
            return null;
        }
        Matcher matcher = OAUTH_ERROR.matcher(body);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static <T extends Throwable> T cause(Throwable error, Class<T> type) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return type.cast(cause);
            }
        }
        return null;
    }

    private static Instant earliest(Instant first, Instant second) {
        return first.isBefore(second) ? first : second;
    }

    private static Duration shortest(Duration first, Duration second) {
        return first.compareTo(second) <= 0 ? first : second;
    }

    private static Duration longest(Duration first, Duration second) {
        return first.compareTo(second) >= 0 ? first : second;
    }
}
