package ma.labeco.quote.config;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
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
 * Demander un devis est ouvert a tous : un visiteur sans compte peut le faire,
 * un client connecte y joint son jeton pour le retrouver ensuite. Lire exige
 * un jeton ; changer le statut ou le chiffrage, le role administrateur.
 *
 * <p>Sessions signees RS256 par identity-service, verifiees avec les cles
 * publiques de son JWKS ({@link JwksVerificationConfig}) ; un jeton de service
 * n'y est pas accepte.
 */
@Configuration
@Import(JwksVerificationConfig.class)
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        AuthenticationEntryPoint unauthenticated = (request, response, e) ->
                problem(response, HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED",
                        "Connectez-vous pour consulter vos devis.");
        AccessDeniedHandler forbidden = (request, response, e) ->
                problem(response, HttpStatus.FORBIDDEN, "FORBIDDEN",
                        "Cette action est réservée à l'administration LabEco.");
        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info", "/error",
                                // Lu par Prometheus sur le port de gestion, jamais publié.
                                "/actuator/prometheus")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/quotes").permitAll()
                        .requestMatchers(HttpMethod.PATCH, "/api/quotes/*").hasRole("ADMIN")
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

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** Meme forme que les refus metier (ProblemDetail) : le front lit detail partout pareil. */
    private static void problem(HttpServletResponse response, HttpStatus status, String code, String detail)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType("application/problem+json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        String body = "{\"type\":\"about:blank\",\"title\":\"%s\",\"status\":%d,\"detail\":\"%s\",\"code\":\"%s\"}"
                .formatted(status.getReasonPhrase(), status.value(), detail.replace("\"", "\\\""), code);
        response.getWriter().write(body);
    }
}
