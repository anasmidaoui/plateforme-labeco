package ma.labeco.identity.config;

import java.time.Clock;
import ma.labeco.common.security.ServiceTokenClient;
import ma.labeco.identity.api.OAuthError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.AuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

/**
 * Sécurité de l'autorité de jetons de service, à part de celle des personnes
 * ({@link SecurityConfig}, inchangée) : deux chaînes propres, placées avant la
 * chaîne générale qui couvre tout le reste.
 *
 * <ul>
 *   <li>GET /.well-known/jwks.json : clés publiques de tous les jetons
 *       (sessions et jetons de service), sans authentification ; un éventuel
 *       en-tête Authorization n'y est pas lu.</li>
 *   <li>POST /oauth2/token : le service s'authentifie en HTTP Basic
 *       (client_id, secret haché en bcrypt) ; aucun jeton de session n'y vaut.</li>
 * </ul>
 * Sans session, sans CSRF (aucun cookie), sans formulaire ni défi de
 * navigateur : ce sont des clients machines.
 *
 * <p>HTTP Basic transmet le secret encodé, pas chiffré : hors du réseau Docker
 * interne, ces échanges exigent TLS.
 */
@Configuration
@EnableConfigurationProperties(ServiceTokenProperties.class)
public class ServiceTokenSecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(ServiceTokenSecurityConfig.class);

    public static final String JWKS_PATH = "/.well-known/jwks.json";
    public static final String TOKEN_PATH = ServiceTokenClient.TOKEN_PATH;

    @Bean
    ClientAuthenticationThrottle clientAuthenticationThrottle(Clock clock) {
        return new ClientAuthenticationThrottle(clock);
    }

    @Bean
    @Order(1)
    SecurityFilterChain jwksEndpoint(HttpSecurity http) throws Exception {
        machineClient(http.securityMatcher(JWKS_PATH))
                // Les autres méthodes atteignent Spring MVC, qui répond 405.
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain tokenEndpoint(HttpSecurity http, ServiceTokenProperties properties,
                                      PasswordEncoder passwords, ClientAuthenticationThrottle throttle,
                                      Environment environment) throws Exception {
        ServiceClientRegistry clients = new ServiceClientRegistry(properties.clients(), passwords, environment);
        log.info("Jetons de service : {} service(s) autorise(s) a s'authentifier {}",
                clients.clientIds().size(), clients.clientIds());

        // Vérification standard de Spring Security : bcrypt, et même temps de réponse
        // pour un client inconnu que pour un secret faux.
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(clients);
        // Un ou deux hachages par service : deux pendant une rotation de secret, sans coupure.
        provider.setPasswordEncoder(ServiceClientRegistry.rotationAware(passwords));

        AuthenticationFilter authentication =
                new AuthenticationFilter(new ProviderManager(provider), new ClientSecretBasicConverter(throttle));
        authentication.setRequestMatcher(PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, TOKEN_PATH));
        authentication.setSuccessHandler((request, response, client) -> throttle.succeeded(request.getRemoteAddr()));
        authentication.setFailureHandler((request, response, failure) -> {
            if (failure instanceof LockedException) {
                OAuthError.tooManyFailures(throttle.retryAfter(request.getRemoteAddr())).writeTo(response);
                return;
            }
            throttle.failed(request.getRemoteAddr());
            OAuthError.invalidClient().writeTo(response);
        });

        machineClient(http.securityMatcher(TOKEN_PATH))
                .addFilterBefore(authentication, AuthorizationFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, TOKEN_PATH).hasRole(ServiceClientRegistry.CLIENT_ROLE)
                        // Les autres méthodes atteignent Spring MVC, qui répond 405.
                        .anyRequest().permitAll())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, e) -> OAuthError.invalidClient().writeTo(response))
                        .accessDeniedHandler((request, response, e) -> OAuthError.invalidClient().writeTo(response)));
        return http.build();
    }

    /** Ce dont un client machine n'a pas besoin : session, CSRF, formulaire, défi de navigateur. */
    private static HttpSecurity machineClient(HttpSecurity http) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
    }
}
