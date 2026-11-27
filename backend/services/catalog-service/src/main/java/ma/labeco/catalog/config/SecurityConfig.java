package ma.labeco.catalog.config;

import ma.labeco.common.security.AdminRoutes;
import ma.labeco.common.security.JwksVerificationConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Le catalogue reste public, avis publies compris ; sa gestion
 * (/api/catalog/admin, moderation des avis incluse) exige une session
 * administrateur. Un compte connecte est requis pour l'assistant IA (chaque
 * question consomme le quota Gemini) et pour ecrire un avis
 * (/api/catalog/my-reviews).
 *
 * <p>Les sessions sont signees RS256 par identity-service et verifiees avec les
 * cles publiques de son JWKS ({@link JwksVerificationConfig}) ; un jeton de
 * service n'y est pas accepte.
 */
@Configuration
@Import(JwksVerificationConfig.class)
public class SecurityConfig {

    static final String ADMIN_PREFIX = "/api/catalog/admin";
    static final String ASSISTANT_PATH = "/api/catalog/assistant";
    static final String MY_REVIEWS_PREFIX = "/api/catalog/my-reviews";

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return AdminRoutes.publicApiWithAdmin(http, ADMIN_PREFIX, ASSISTANT_PATH, MY_REVIEWS_PREFIX);
    }
}
