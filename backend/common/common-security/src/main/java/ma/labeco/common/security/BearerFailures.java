package ma.labeco.common.security;

import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;

/**
 * Échec de la lecture d'un jeton porteur. Deux cas, jamais confondus :
 * <ul>
 *   <li>jeton invalide (signature, algorithme, émetteur, expiration, audience,
 *       rôle) : le point d'entrée de la chaîne répond 401 ;</li>
 *   <li>vérification impossible, les clés publiques d'identity-service étant
 *       illisibles (JWKS injoignable, aucune clé en cache) : 503. Le jeton n'est
 *       pas accepté ; il n'est pas non plus déclaré invalide, car sur un 401 le
 *       front déconnecterait une personne dont la session est peut-être valide.</li>
 * </ul>
 * Sans ce réglage, Spring Security relance l'erreur de vérification, qui
 * finirait en 500.
 */
public final class BearerFailures {

    private BearerFailures() {
    }

    /** Chaînes des personnes : sessions vérifiées par le JWKS. */
    public static ObjectPostProcessor<BearerTokenAuthenticationFilter> sessions(
            AuthenticationEntryPoint unauthenticated) {
        return keysUnavailable(unauthenticated, "SESSION_KEYS_UNAVAILABLE",
                "Vérification de la session momentanément impossible : réessayez dans un instant.");
    }

    /** Chaîne des routes de service ({@link ServiceRoutes}). */
    static ObjectPostProcessor<BearerTokenAuthenticationFilter> services(AuthenticationEntryPoint unauthenticated) {
        return keysUnavailable(unauthenticated, "SERVICE_KEYS_UNAVAILABLE",
                "Verification des jetons de service momentanement impossible.");
    }

    private static ObjectPostProcessor<BearerTokenAuthenticationFilter> keysUnavailable(
            AuthenticationEntryPoint unauthenticated, String code, String detail) {
        AuthenticationFailureHandler failures = (request, response, e) -> {
            if (e instanceof AuthenticationServiceException) {
                AdminRoutes.problem(response, HttpStatus.SERVICE_UNAVAILABLE, code, detail);
                return;
            }
            unauthenticated.commence(request, response, e);
        };
        return new ObjectPostProcessor<BearerTokenAuthenticationFilter>() {
            @Override
            public <O extends BearerTokenAuthenticationFilter> O postProcess(O filter) {
                filter.setAuthenticationFailureHandler(failures);
                return filter;
            }
        };
    }
}
