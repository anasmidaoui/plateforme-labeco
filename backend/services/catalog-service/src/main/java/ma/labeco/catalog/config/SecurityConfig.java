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
 * Le catalogue reste public ; sa gestion (/api/catalog/admin) exige un jeton
 * administrateur emis par identity-service, et l'assistant IA un compte
 * connecte : chaque question consomme le quota Gemini.
 */
@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    static final String ADMIN_PREFIX = "/api/catalog/admin";
    static final String ASSISTANT_PATH = "/api/catalog/assistant";

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return AdminRoutes.publicApiWithAdmin(http, ADMIN_PREFIX, null, ASSISTANT_PATH);
    }

    @Bean
    JwtDecoder jwtDecoder(JwtProperties properties, Environment environment) {
        DeploymentGuard.requireRealJwtSecret(environment, properties, log);
        return JwtKeys.decoder(properties.key());
    }
}
