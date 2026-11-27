package ma.labeco.identity.config;

import java.time.Clock;
import java.util.Set;
import ma.labeco.common.security.IdentityPublicKeys;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.JwtProperties;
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
 *
 * <p>identity-service signe tous les jetons de LabEco avec sa cle privee RSA
 * ({@link IdentitySigningKey}) et verifie les sessions de ses propres routes
 * avec ses cles publiques, celles de son JWKS, sans passer par le reseau.
 */
@Configuration
@EnableConfigurationProperties({JwtProperties.class, SigningKeyProperties.class})
public class SecurityConfig {

    /**
     * Ce qu'on peut faire sans etre connecte : s'inscrire, se connecter, changer
     * un mot de passe oublie, ecrire au service client.
     */
    static final Set<String> PUBLIC_ENDPOINTS = Set.of(
            "/api/auth/register",
            "/api/auth/login",
            "/api/auth/password-reset",
            "/api/auth/password-reset/confirm",
            // Deuxieme etape d'une connexion d'administrateur : l'etape MFA (jeton
            // opaque, a usage unique) tient lieu de preuve, pas une session.
            "/api/auth/mfa/verify",
            "/api/auth/mfa/enrollment",
            "/api/auth/mfa/enrollment/confirm",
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
                        // Comptes clients (desactiver, supprimer) et administrateurs : l'administration seulement.
                        .requestMatchers("/api/identity/admin", "/api/identity/admin/**").hasRole("ADMIN")
                        // Gestion du MFA (etat, codes, appareil) : une session d'administrateur,
                        // donc deja avec MFA (JwtKeys.adminMfaValidator).
                        .requestMatchers("/api/auth/mfa", "/api/auth/mfa/**").hasRole("ADMIN")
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

    /**
     * Cle privee RSA d'identity-service : le fichier JWT_RSA_PRIVATE_KEY_PATH ;
     * sans lui, une cle temporaire en developpement et en test, un refus de
     * demarrer ailleurs.
     */
    @Bean
    IdentitySigningKey identitySigningKey(SigningKeyProperties properties, Environment environment) {
        return IdentitySigningKey.load(properties, environment);
    }

    /** Le seul encodeur JWT du service : RS256, la cle d'identity-service (sessions, TokenService). */
    @Bean
    JwtEncoder jwtEncoder(IdentitySigningKey signingKey) {
        return signingKey.encoder();
    }

    /**
     * Sessions RS256 seulement, verifiees avec les cles publiees (courante et
     * precedentes d'une rotation) ; un jeton de service y est refuse.
     */
    @Bean
    JwtDecoder jwtDecoder(IdentitySigningKey signingKey) {
        return IdentityPublicKeys.of(signingKey.publicKeys()).sessions();
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
