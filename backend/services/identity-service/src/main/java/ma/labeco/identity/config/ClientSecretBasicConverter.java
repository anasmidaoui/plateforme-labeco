package ma.labeco.identity.config;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationConverter;

/**
 * Lit l'authentification d'un service sur POST /oauth2/token : en-tête
 * {@code Authorization: Basic}, identifiant et secret encodés en formulaire
 * avant base64 (RFC 6749 §2.3.1), tels que ServiceTokenClient les envoie.
 * Aucune autre forme n'est acceptée : ni paramètre d'URL, ni corps.
 *
 * <p>Les messages des exceptions ne citent jamais l'en-tête ni le secret ; le
 * client ne reçoit de toute façon qu'un invalid_client générique.
 */
final class ClientSecretBasicConverter implements AuthenticationConverter {

    /** bcrypt ne lit que 72 octets : un secret plus long est refusé plutôt que tronqué. */
    static final int MAX_SECRET_BYTES = 72;

    private static final String BASIC = "Basic ";

    private final ClientAuthenticationThrottle throttle;

    ClientSecretBasicConverter(ClientAuthenticationThrottle throttle) {
        this.throttle = throttle;
    }

    @Override
    public Authentication convert(HttpServletRequest request) {
        // Adresse bloquée : refus avant tout calcul bcrypt.
        if (throttle.isLocked(request.getRemoteAddr())) {
            throw new LockedException("Trop d'echecs d'authentification depuis cette adresse.");
        }
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null) {
            // Aucune tentative : le point d'entrée répond 401 sans compter d'échec.
            return null;
        }
        if (!header.regionMatches(true, 0, BASIC, 0, BASIC.length())) {
            throw new BadCredentialsException("Authentification HTTP Basic attendue.");
        }
        String credentials;
        try {
            credentials = new String(Base64.getDecoder().decode(header.substring(BASIC.length()).trim()),
                    StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new BadCredentialsException("En-tete Basic illisible.");
        }
        int separator = credentials.indexOf(':');
        if (separator <= 0) {
            throw new BadCredentialsException("En-tete Basic illisible.");
        }
        String clientId;
        String secret;
        try {
            clientId = URLDecoder.decode(credentials.substring(0, separator), StandardCharsets.UTF_8);
            secret = URLDecoder.decode(credentials.substring(separator + 1), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new BadCredentialsException("En-tete Basic illisible.");
        }
        if (secret.isEmpty() || secret.getBytes(StandardCharsets.UTF_8).length > MAX_SECRET_BYTES) {
            throw new BadCredentialsException("Secret refuse.");
        }
        return UsernamePasswordAuthenticationToken.unauthenticated(clientId, secret);
    }
}
