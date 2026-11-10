package ma.labeco.cart.config;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import ma.labeco.common.security.DeploymentGuard;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.JwtProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Le panier reste ouvert sans compte : un visiteur s'identifie par l'en-tete
 * X-Cart-Id, un client par son jeton. Seule la reprise du panier invite a la
 * connexion exige un jeton.
 *
 * <p>Un jeton present mais invalide (expire, forge) est refuse en 401 meme sur
 * les routes ouvertes : le front ferme alors la session, plutot que de laisser
 * croire au client qu'il travaille sur le panier de son compte.
 */
@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        AuthenticationEntryPoint unauthenticated = (request, response, e) ->
                problem(response, "Votre session a expiré : reconnectez-vous pour retrouver votre panier.");
        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/cart/merge").authenticated()
                        .requestMatchers("/api/cart", "/api/cart/**").permitAll()
                        // /error : sans lui, une erreur imprevue repondrait 401 au lieu de 500.
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info", "/error",
                                // Lu par Prometheus sur le port de gestion, jamais publié.
                                "/actuator/prometheus")
                        .permitAll()
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthenticated))
                .oauth2ResourceServer(server -> server
                        .authenticationEntryPoint(unauthenticated)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(JwtKeys.authenticationConverter())));
        return http.build();
    }

    @Bean
    JwtDecoder jwtDecoder(JwtProperties properties, Environment environment) {
        DeploymentGuard.requireRealJwtSecret(environment, properties, log);
        return JwtKeys.decoder(properties.key());
    }

    /** Meme forme que les refus metier (ProblemDetail) : le front lit detail partout pareil. */
    private static void problem(HttpServletResponse response, String detail) throws IOException {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setHeader("WWW-Authenticate", "Bearer");
        response.setContentType("application/problem+json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"status\":401,\"code\":\"AUTHENTICATION_REQUIRED\",\"detail\":\"%s\"}"
                .formatted(detail));
    }
}
