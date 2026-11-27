package ma.labeco.identity.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

/**
 * Refus du point d'émission des jetons de service, au format d'OAuth 2.0
 * (RFC 6749 §5.2) : {@code {"error": "...", "error_description": "..."}}.
 *
 * <p>Les descriptions sont en ASCII, sans guillemet (exigence du §5.2), et ne
 * citent jamais un secret, un jeton ni un en-tête reçu.
 */
public class OAuthError extends RuntimeException {

    /** Domaine annoncé dans WWW-Authenticate : l'authentification des services. */
    public static final String REALM = "labeco-services";

    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpStatus status;
    private final String error;
    private final Duration retryAfter;

    public OAuthError(HttpStatus status, String error, String description) {
        this(status, error, description, Duration.ZERO);
    }

    private OAuthError(HttpStatus status, String error, String description, Duration retryAfter) {
        super(description);
        this.status = status;
        this.error = error;
        this.retryAfter = retryAfter;
    }

    /** Client inconnu, secret faux ou absent : la même réponse, pour ne rien révéler. */
    public static OAuthError invalidClient() {
        return new OAuthError(HttpStatus.UNAUTHORIZED, "invalid_client", "Authentification du client refusee.");
    }

    /** Trop d'échecs depuis cette adresse ({@code Retry-After} en secondes). */
    public static OAuthError tooManyFailures(Duration retryAfter) {
        return new OAuthError(HttpStatus.TOO_MANY_REQUESTS, "invalid_client",
                "Trop d'echecs d'authentification depuis cette adresse : reessayez plus tard.", retryAfter);
    }

    public static OAuthError invalidRequest(String description) {
        return new OAuthError(HttpStatus.BAD_REQUEST, "invalid_request", description);
    }

    public HttpStatus status() {
        return status;
    }

    public String error() {
        return error;
    }

    public Map<String, String> body() {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("error", error);
        body.put("error_description", getMessage());
        return body;
    }

    /** Jamais en cache (§5.1) ; défi Basic sur un 401 (§5.2) ; délai d'attente sur un 429. */
    public HttpHeaders headers() {
        HttpHeaders headers = new HttpHeaders();
        headers.setCacheControl("no-store");
        headers.setPragma("no-cache");
        if (status == HttpStatus.UNAUTHORIZED) {
            headers.set(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"" + REALM + "\"");
        }
        if (!retryAfter.isZero() && !retryAfter.isNegative()) {
            headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, retryAfter.toSeconds())));
        }
        return headers;
    }

    /** Pour les refus prononcés par la chaîne de sécurité, avant tout contrôleur. */
    public void writeTo(HttpServletResponse response) throws IOException {
        response.setStatus(status.value());
        headers().forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(JSON.writeValueAsString(body()));
    }
}
