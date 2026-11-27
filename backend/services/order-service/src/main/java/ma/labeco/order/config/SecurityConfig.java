package ma.labeco.order.config;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import ma.labeco.common.security.BearerFailures;
import ma.labeco.common.security.JwksVerificationConfig;
import ma.labeco.common.security.JwtKeys;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;

/**
 * Commandes reservees aux comptes connectes. Les sessions sont signees RS256
 * par identity-service et verifiees ici avec les cles publiques de son JWKS
 * ({@link JwksVerificationConfig}) : aucun secret partage, et un jeton de
 * service n'y est pas accepte.
 *
 * <p>Les regles de role sont ici ; « un client ne voit que son laboratoire »
 * est applique par OrderService, a partir du jeton.
 */
@Configuration
@Import(JwksVerificationConfig.class)
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        AuthenticationEntryPoint unauthenticated = (request, response, e) ->
                problem(response, HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED",
                        "Connectez-vous pour accéder à vos commandes.");
        AccessDeniedHandler forbidden = (request, response, e) ->
                problem(response, HttpStatus.FORBIDDEN, "FORBIDDEN",
                        "Cette action est réservée à un autre type de compte.");
        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // /error : sans lui, une erreur imprevue repondrait 401 au lieu de 500.
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info", "/error",
                                // Lu par Prometheus sur le port de gestion, jamais publié.
                                "/actuator/prometheus")
                        .permitAll()
                        // Faire avancer une commande : l'administration seulement.
                        .requestMatchers(HttpMethod.PATCH, "/api/orders/*/status").hasRole("ADMIN")
                        // Extrait de facturation, lu par billing-service avec le jeton de l'admin.
                        .requestMatchers(HttpMethod.GET, "/api/orders/*/billing").hasRole("ADMIN")
                        // Historique complet (auteurs, notes) : la console seulement.
                        .requestMatchers(HttpMethod.GET, "/api/orders/*/history").hasRole("ADMIN")
                        // Commander : un client, pour son laboratoire. Un admin n'en a pas.
                        .requestMatchers(HttpMethod.POST, "/api/orders").hasRole("CLIENT")
                        .anyRequest().authenticated())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(unauthenticated)
                        .accessDeniedHandler(forbidden))
                .oauth2ResourceServer(server -> server
                        .authenticationEntryPoint(unauthenticated)
                        .accessDeniedHandler(forbidden)
                        // Clés d'identity-service illisibles : 503, ni 401 ni 500.
                        .withObjectPostProcessor(BearerFailures.sessions(unauthenticated))
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(JwtKeys.authenticationConverter())));
        return http.build();
    }

    /** Meme forme que les refus metier (ProblemDetail) : le front lit detail partout pareil. */
    private static void problem(HttpServletResponse response, HttpStatus status, String code, String detail)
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
