package ma.labeco.identity.api;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import ma.labeco.identity.application.ServiceTokenIssuer;
import ma.labeco.identity.application.ServiceTokenIssuer.IssuedServiceToken;
import ma.labeco.identity.config.ServiceTokenSecurityConfig;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Jetons de service : sous-ensemble du flux « client credentials » d'OAuth 2.0
 * (RFC 6749 §4.4), pas un serveur d'autorisation complet.
 *
 * <p>Pris en charge : authentification HTTP Basic du service (§2.3.1),
 * {@code grant_type=client_credentials}, {@code scope}, réponse §5.1 et erreurs
 * §5.2 (invalid_client, invalid_request, unsupported_grant_type, invalid_scope),
 * plus invalid_target (RFC 8707) pour une audience incompatible. Non pris en
 * charge : autres flux, authentification par le corps (client_secret_post),
 * jeton de rafraîchissement (absent de ce flux, §4.4.3), révocation,
 * introspection, découverte.
 *
 * <p>Le service arrive ici déjà authentifié par {@link ServiceTokenSecurityConfig}.
 */
@RestController
public class ServiceTokenController {

    static final String GRANT_TYPE = "client_credentials";

    /** Une demande de jeton tient en quelques dizaines d'octets. */
    static final long MAX_BODY_BYTES = 2048;

    private final ServiceTokenIssuer issuer;

    public ServiceTokenController(ServiceTokenIssuer issuer) {
        this.issuer = issuer;
    }

    @PostMapping(ServiceTokenSecurityConfig.TOKEN_PATH)
    public ResponseEntity<Map<String, Object>> token(HttpServletRequest request, Authentication client) {
        requireWellFormed(request);
        String grantType = single(request, "grant_type");
        if (grantType == null || grantType.isBlank()) {
            throw OAuthError.invalidRequest("Parametre grant_type absent.");
        }
        if (!GRANT_TYPE.equals(grantType)) {
            throw new OAuthError(HttpStatus.BAD_REQUEST, "unsupported_grant_type",
                    "Seul grant_type=client_credentials est accepte.");
        }
        IssuedServiceToken token = issuer.issue(client.getName(), single(request, "scope"),
                single(request, "audience"));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("access_token", token.value());
        body.put("token_type", "Bearer");
        body.put("expires_in", token.expiresIn());
        body.put("scope", token.scope());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }

    @ExceptionHandler(OAuthError.class)
    public ResponseEntity<Map<String, String>> refused(OAuthError error) {
        return ResponseEntity.status(error.status()).headers(error.headers()).contentType(MediaType.APPLICATION_JSON)
                .body(error.body());
    }

    @ExceptionHandler(ServiceTokenIssuer.Refused.class)
    public ResponseEntity<Map<String, String>> refused(ServiceTokenIssuer.Refused refused) {
        return refused(new OAuthError(HttpStatus.BAD_REQUEST, refused.error(), refused.getMessage()));
    }

    /**
     * Forme de la demande, vérifiée avant de lire ses paramètres : pas de
     * paramètre dans l'URL (il finirait dans les journaux d'accès), un corps de
     * formulaire, de taille raisonnable, sans identifiants du client.
     */
    private static void requireWellFormed(HttpServletRequest request) {
        if (request.getQueryString() != null) {
            throw OAuthError.invalidRequest("Parametres dans l'URL refuses : envoyez un corps de formulaire.");
        }
        if (!isForm(request.getContentType())) {
            throw OAuthError.invalidRequest("Corps application/x-www-form-urlencoded attendu.");
        }
        if (request.getContentLengthLong() > MAX_BODY_BYTES) {
            throw OAuthError.invalidRequest("Demande trop volumineuse.");
        }
        if (request.getParameter("client_id") != null || request.getParameter("client_secret") != null) {
            throw OAuthError.invalidRequest("Le service s'authentifie par l'en-tete HTTP Basic uniquement.");
        }
    }

    /** Exactement un formulaire (charset permis) : un joker comme « *&#47;* » ne passe pas. */
    private static boolean isForm(String contentType) {
        try {
            return contentType != null
                    && MediaType.APPLICATION_FORM_URLENCODED.equalsTypeAndSubtype(MediaType.parseMediaType(contentType));
        } catch (InvalidMediaTypeException e) {
            return false;
        }
    }

    /** Un paramètre ne peut figurer qu'une fois (RFC 6749 §3.2). */
    private static String single(HttpServletRequest request, String name) {
        String[] values = request.getParameterValues(name);
        if (values == null) {
            return null;
        }
        if (values.length > 1) {
            throw OAuthError.invalidRequest("Parametre repete : " + name + ".");
        }
        return values[0];
    }
}
