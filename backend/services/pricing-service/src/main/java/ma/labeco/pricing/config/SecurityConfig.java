package ma.labeco.pricing.config;

import ma.labeco.common.security.AdminRoutes;
import ma.labeco.common.security.IdentityPublicKeys;
import ma.labeco.common.security.JwksVerificationConfig;
import ma.labeco.common.security.ServicePermission;
import ma.labeco.common.security.ServiceRoutes;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Deux chaînes, chacune sa catégorie de jeton, imposée par la route ; tous les
 * jetons sont signés RS256 par identity-service et vérifiés avec les clés
 * publiques de son JWKS ({@link JwksVerificationConfig}) :
 * <ul>
 *   <li>POST /api/pricing/prices : tarifs de référence en lot, réservés à
 *       catalog-service et à son jeton de service (permission pricing:read) ;</li>
 *   <li>tout le reste : la saisie des tarifs (/api/pricing/admin) exige une
 *       session administrateur.</li>
 * </ul>
 * Une session n'ouvre pas la route de service, un jeton de service n'ouvre pas
 * la saisie.
 */
@Configuration
@Import(JwksVerificationConfig.class)
public class SecurityConfig {

    static final String ADMIN_PREFIX = "/api/pricing/admin";

    /** Tarifs de référence : catalog-service seul, d'après la matrice ServicePermission. */
    static final ServiceRoutes.Route PRICES =
            new ServiceRoutes.Route("/api/pricing/prices", ServicePermission.PRICING_READ);

    /** Routes des services, avant la chaîne générale : seul un jeton de service y est lu. */
    @Bean
    @Order(1)
    SecurityFilterChain serviceApi(HttpSecurity http, IdentityPublicKeys identityPublicKeys) throws Exception {
        return ServiceRoutes.securityFilterChain(http, identityPublicKeys, PRICES);
    }

    /** Sessions RS256 seulement (bean JwtDecoder de JwksVerificationConfig). */
    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return AdminRoutes.publicApiWithAdmin(http, ADMIN_PREFIX);
    }
}
