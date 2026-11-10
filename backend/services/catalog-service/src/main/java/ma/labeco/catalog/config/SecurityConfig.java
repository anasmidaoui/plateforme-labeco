package ma.labeco.catalog.config;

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
 * Le catalogue reste public, avis publies compris ; sa gestion
 * (/api/catalog/admin, moderation des avis incluse) exige un jeton
 * administrateur emis par identity-service. Un compte connecte est requis pour
 * l'assistant IA (chaque question consomme le quota Gemini) et pour ecrire un
 * avis (/api/catalog/my-reviews).
 */
@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    static final String ADMIN_PREFIX = "/api/catalog/admin";
    static final String ASSISTANT_PATH = "/api/catalog/assistant";
    static final String MY_REVIEWS_PREFIX = "/api/catalog/my-reviews";

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return AdminRoutes.publicApiWithAdmin(http, ADMIN_PREFIX, null, ASSISTANT_PATH, MY_REVIEWS_PREFIX);
    }

    @Bean
    JwtDecoder jwtDecoder(JwtProperties properties, Environment environment) {
        DeploymentGuard.requireRealJwtSecret(environment, properties, log);
        return JwtKeys.decoder(properties.key());
    }
}
