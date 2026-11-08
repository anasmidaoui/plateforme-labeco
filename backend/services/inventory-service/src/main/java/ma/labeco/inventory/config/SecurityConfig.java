package ma.labeco.inventory.config;

import ma.labeco.common.security.AdminRoutes;
import ma.labeco.common.security.DeploymentGuard;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.JwtProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Les disponibilites restent publiques : catalog-service les demande en lot
 * sans jeton. Leur saisie (/api/inventory/admin) exige un jeton administrateur
 * emis par identity-service ; les reservations des commandes
 * (/api/inventory/internal), le jeton de service d'order-service.
 */
@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    static final String ADMIN_PREFIX = "/api/inventory/admin";
    /** Non relayé par nginx : /api/ y part vers catalog-service. */
    static final String INTERNAL_PREFIX = "/api/inventory/internal";

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return AdminRoutes.publicApiWithAdmin(http, ADMIN_PREFIX, INTERNAL_PREFIX);
    }

    @Bean
    JwtDecoder jwtDecoder(JwtProperties properties, Environment environment) {
        DeploymentGuard.requireRealJwtSecret(environment, properties, log);
        return JwtKeys.decoder(properties.key());
    }
}
