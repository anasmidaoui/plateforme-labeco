package ma.labeco.common.security;

import java.util.Arrays;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;

/**
 * Chaîne de sécurité des routes réservées aux services (POST /api/pricing/prices…),
 * distincte de celle des personnes ({@link AdminRoutes}) et placée avant elle.
 *
 * <p>C'est la route qui impose le type de jeton, jamais le jeton lui-même : sur
 * ces chemins, seul un jeton de service vérifié par les clés publiques
 * d'identity-service ({@link IdentityPublicKeys#services}) est lu. Une session,
 * bien que signée RS256 par la même clé, y est refusée (audience
 * {@value JwtKeys#SESSION_AUDIENCE}), comme un jeton de service l'est sur les
 * routes des personnes. Puis {@link ServiceAuthorization} contrôle rôle,
 * audience, appelant et permission.
 *
 * <ul>
 *   <li>401 : pas de jeton, ou jeton invalide (signature, algorithme, émetteur,
 *       expiration, audience) ;</li>
 *   <li>403 : jeton valide, mais appel non autorisé par la matrice ;</li>
 *   <li>503 : clés publiques introuvables (identity-service injoignable et rien
 *       en cache) — le jeton n'a pas pu être vérifié, il n'est pas accepté.</li>
 * </ul>
 */
public final class ServiceRoutes {

    /**
     * Une route réservée aux services (toutes méthodes) et la permission
     * qu'elle exige : un chemin exact, ex. /api/pricing/prices, ou tout un
     * espace de chemins terminé par « /** », ex. /api/inventory/internal/**
     * dont les adresses portent un identifiant de commande. Aucun autre joker :
     * la chaîne couvre exactement ces chemins, et un futur endpoint ajouté sous
     * un espace réservé est protégé d'office.
     */
    public record Route(String path, ServicePermission permission) {

        private static final String ANY_BELOW = "/**";

        public Route {
            String base = path != null && path.endsWith(ANY_BELOW)
                    ? path.substring(0, path.length() - ANY_BELOW.length())
                    : path;
            if (base == null || base.length() < 2 || !base.startsWith("/") || base.contains("*")
                    || base.endsWith("/")) {
                throw new IllegalArgumentException(
                        "Chemin exact ou espace en /** attendu, ex. /api/pricing/prices ou /api/inventory/internal/**.");
            }
            if (permission == null) {
                throw new IllegalArgumentException("Permission exigee absente pour " + path + ".");
            }
        }
    }

    private ServiceRoutes() {
    }

    /**
     * Chaîne dont le vérificateur ne lit que des jetons de service, avec les
     * clés publiques d'identity-service (le même cache JWKS que les sessions).
     * L'audience exigée est le service qui détient les permissions de ces
     * routes, d'après la matrice {@link ServicePermission} — celle
     * qu'identity-service applique en émettant le jeton : les deux côtés ne
     * peuvent pas diverger.
     */
    public static SecurityFilterChain securityFilterChain(HttpSecurity http, IdentityPublicKeys keys,
                                                          Route... routes) throws Exception {
        if (routes.length == 0) {
            throw new IllegalArgumentException("Au moins une route de service est requise.");
        }
        return securityFilterChain(http, keys.services(audienceOf(routes)), routes);
    }

    /** Le service destinataire commun à ces routes : un service ne vérifie que les jetons qui lui sont adressés. */
    static String audienceOf(Route... routes) {
        List<String> audiences = Arrays.stream(routes).map(route -> route.permission().audience()).distinct().toList();
        if (audiences.size() != 1) {
            throw new IllegalArgumentException("Les routes de service d'une chaine doivent toutes viser le meme "
                    + "service, pas " + audiences + ".");
        }
        return audiences.get(0);
    }

    /**
     * @param serviceTokens vérificateur des jetons de service ; jamais le bean JwtDecoder
     *                      des sessions, que garde la chaîne des personnes
     */
    private static SecurityFilterChain securityFilterChain(HttpSecurity http, JwtDecoder serviceTokens,
                                                           Route... routes) throws Exception {
        AuthenticationEntryPoint unauthenticated = (request, response, e) -> AdminRoutes.problem(response,
                HttpStatus.UNAUTHORIZED, "SERVICE_TOKEN_REQUIRED", "Jeton de service valide requis.");
        AccessDeniedHandler forbidden = (request, response, e) -> AdminRoutes.problem(response,
                HttpStatus.FORBIDDEN, "SERVICE_FORBIDDEN", "Appel de service non autorise.");

        http
                .securityMatcher(Arrays.stream(routes).map(Route::path).toArray(String[]::new))
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    for (Route route : routes) {
                        auth.requestMatchers(route.path()).access(ServiceAuthorization.require(route.permission()));
                    }
                    auth.anyRequest().denyAll();
                })
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(unauthenticated)
                        .accessDeniedHandler(forbidden))
                .oauth2ResourceServer(server -> server
                        .authenticationEntryPoint(unauthenticated)
                        .accessDeniedHandler(forbidden)
                        .withObjectPostProcessor(BearerFailures.services(unauthenticated))
                        .jwt(jwt -> jwt
                                .decoder(serviceTokens)
                                .jwtAuthenticationConverter(JwtKeys.authenticationConverter())));
        return http.build();
    }
}
