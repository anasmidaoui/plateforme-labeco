package ma.labeco.inventory.config;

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
 *   <li>routes des services, jeton de service seulement :
 *       <ul>
 *         <li>POST /api/inventory/availability et /availability/warehouses :
 *             catalog-service, permission inventory:read ;</li>
 *         <li>/api/inventory/internal/** (réservation, libération, expédition
 *             d'une commande) : order-service, permission inventory:reserve ;</li>
 *       </ul></li>
 *   <li>tout le reste, inchangé : la saisie (/api/inventory/admin) exige une
 *       session administrateur.</li>
 * </ul>
 */
@Configuration
@Import(JwksVerificationConfig.class)
public class SecurityConfig {

    static final String ADMIN_PREFIX = "/api/inventory/admin";

    /**
     * Routes des services, d'après la matrice ServicePermission. Les routes
     * internes, non relayées par nginx, sont réservées en bloc : un endpoint
     * ajouté plus tard sous /internal est protégé d'office.
     */
    static final ServiceRoutes.Route[] SERVICE_ROUTES = {
        new ServiceRoutes.Route("/api/inventory/availability", ServicePermission.INVENTORY_READ),
        new ServiceRoutes.Route("/api/inventory/availability/warehouses", ServicePermission.INVENTORY_READ),
        new ServiceRoutes.Route("/api/inventory/internal/**", ServicePermission.INVENTORY_RESERVE)
    };

    /** Routes des services, avant la chaîne générale : seul un jeton de service y est lu. */
    @Bean
    @Order(1)
    SecurityFilterChain serviceApi(HttpSecurity http, IdentityPublicKeys identityPublicKeys) throws Exception {
        return ServiceRoutes.securityFilterChain(http, identityPublicKeys, SERVICE_ROUTES);
    }

    /** Sessions RS256 seulement (bean JwtDecoder de JwksVerificationConfig). */
    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return AdminRoutes.publicApiWithAdmin(http, ADMIN_PREFIX);
    }
}
