package ma.labeco.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;

/**
 * Securite des services dont l'API est publique (catalogue, tarifs, stock) et
 * dont seules les routes d'administration exigent un jeton administrateur —
 * plus, au besoin, quelques routes reservees aux comptes connectes.
 *
 * <p>Le jeton n'est lu QUE sur ces routes. Le front l'envoie sur tous ses
 * appels une fois connecte : lu partout, un jeton perime ferait echouer en 401
 * l'affichage du catalogue lui-meme.
 */
public final class AdminRoutes {

    private AdminRoutes() {
    }

    /**
     * @param adminPrefix prefixe des routes d'administration, ex. « /api/catalog/admin »
     */
    public static SecurityFilterChain publicApiWithAdmin(HttpSecurity http, String adminPrefix) throws Exception {
        return publicApiWithAdmin(http, adminPrefix, null);
    }

    /**
     * @param servicePrefix prefixe des routes appelees par les autres services
     *     seulement (jeton de {@link ServiceTokens}), ex. « /api/inventory/internal » ;
     *     null s'il n'y en a pas
     */
    public static SecurityFilterChain publicApiWithAdmin(HttpSecurity http, String adminPrefix, String servicePrefix)
            throws Exception {
        return publicApiWithAdmin(http, adminPrefix, servicePrefix, new String[0]);
    }

    /**
     * @param accountPrefixes prefixes des routes reservees a un compte connecte,
     *     client ou administrateur, ex. « /api/catalog/assistant »
     */
    public static SecurityFilterChain publicApiWithAdmin(HttpSecurity http, String adminPrefix, String servicePrefix,
            String... accountPrefixes) throws Exception {
        List<String> accounts = List.of(accountPrefixes);
        AuthenticationEntryPoint unauthenticated = (request, response, e) ->
                problem(response, HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED",
                        isUnderAny(request, accounts)
                                ? "Connectez-vous à votre espace client pour continuer."
                                : "Connectez-vous avec un compte administrateur.");
        AccessDeniedHandler forbidden = (request, response, e) ->
                problem(response, HttpStatus.FORBIDDEN, "FORBIDDEN",
                        isUnderAny(request, accounts)
                                ? "Cette action est réservée aux comptes clients."
                                : "Cette action est réservée à l'administration.");
        DefaultBearerTokenResolver bearer = new DefaultBearerTokenResolver();
        http
                // Reprend la configuration CORS de Spring MVC (WebMvcConfigurer du service).
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(adminPrefix, adminPrefix + "/**").hasRole("ADMIN");
                    if (servicePrefix != null) {
                        // role « service » -> ROLE_SERVICE (JwtKeys.roleAuthorities).
                        auth.requestMatchers(servicePrefix, servicePrefix + "/**").hasRole("SERVICE");
                    }
                    for (String account : accounts) {
                        // Une personne connectee ; un jeton de service n'y a pas sa place.
                        auth.requestMatchers(account, account + "/**").hasAnyRole("CLIENT", "ADMIN");
                    }
                    auth.anyRequest().permitAll();
                })
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(unauthenticated)
                        .accessDeniedHandler(forbidden))
                .oauth2ResourceServer(server -> server
                        .authenticationEntryPoint(unauthenticated)
                        .accessDeniedHandler(forbidden)
                        .bearerTokenResolver(request -> isUnder(request, adminPrefix)
                                || isUnder(request, servicePrefix) || isUnderAny(request, accounts)
                                ? bearer.resolve(request) : null)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(JwtKeys.authenticationConverter())));
        return http.build();
    }

    private static boolean isUnderAny(HttpServletRequest request, List<String> prefixes) {
        return prefixes.stream().anyMatch(prefix -> isUnder(request, prefix));
    }

    /** Faux pour un prefixe null : la categorie de routes n'existe pas dans ce service. */
    static boolean isUnder(HttpServletRequest request, String prefix) {
        if (prefix == null) {
            return false;
        }
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.equals(prefix) || path.startsWith(prefix + "/");
    }

    /** Meme forme que les refus metier (ProblemDetail) : le front lit detail partout pareil. */
    public static void problem(HttpServletResponse response, HttpStatus status, String code, String detail)
            throws IOException {
        response.setStatus(status.value());
        if (status == HttpStatus.UNAUTHORIZED) {
            response.setHeader("WWW-Authenticate", "Bearer");
        }
        response.setContentType("application/problem+json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"status\":%d,\"code\":\"%s\",\"detail\":\"%s\"}"
                .formatted(status.value(), code, detail));
    }
}
