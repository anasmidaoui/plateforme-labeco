package ma.labeco.identity.config;

import java.time.Clock;
import java.util.Set;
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
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;

/**
 * API sans etat : aucune session serveur, chaque appel porte son jeton Bearer.
 * Pas de cookie, donc pas de CSRF a craindre.
 */
@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    /**
     * Ce qu'on peut faire sans etre connecte : s'inscrire, se connecter, changer
     * un mot de passe oublie, ecrire au service client.
     */
    static final Set<String> PUBLIC_ENDPOINTS = Set.of(
            "/api/auth/register",
            "/api/auth/login",
            "/api/auth/password-reset",
            "/api/auth/password-reset/confirm",
            "/api/contact");

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        DefaultBearerTokenResolver bearer = new DefaultBearerTokenResolver();
        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, PUBLIC_ENDPOINTS.toArray(String[]::new)).permitAll()
                        // /error : sans lui, une erreur imprevue repondrait 401 au lieu de 500.
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info", "/error",
                                // Lu par Prometheus sur le port de gestion, jamais publié.
                                "/actuator/prometheus")
                        .permitAll()
                        // Messages recus par le service client : l'administration seulement.
                        .requestMatchers("/api/contact/messages", "/api/contact/messages/**").hasRole("ADMIN")
                        // Comptes clients (desactiver, supprimer) : l'administration seulement.
                        .requestMatchers("/api/identity/admin", "/api/identity/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(server -> server
                        // Un jeton perime reste souvent dans le navigateur : sur les routes
                        // publiques on l'ignore, sinon il ferait echouer la connexion elle-meme.
                        .bearerTokenResolver(request -> PUBLIC_ENDPOINTS.contains(request.getRequestURI())
                                ? null
                                : bearer.resolve(request))
                        // role « admin » -> ROLE_ADMIN, comme dans les autres services.
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(JwtKeys.authenticationConverter())));
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    JwtEncoder jwtEncoder(JwtProperties properties, Environment environment) {
        // Avertit en developpement, bloque le demarrage en production.
        DeploymentGuard.requireRealJwtSecret(environment, properties, log);
        return JwtKeys.encoder(properties.key());
    }

    @Bean
    JwtDecoder jwtDecoder(JwtProperties properties) {
        return JwtKeys.decoder(properties.key());
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
