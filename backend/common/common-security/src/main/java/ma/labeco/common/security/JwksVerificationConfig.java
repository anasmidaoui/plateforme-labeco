package ma.labeco.common.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * Vérification des jetons chez un service autre qu'identity-service, importée
 * par sa configuration de sécurité ({@code @Import}) :
 * <ul>
 *   <li>les clés publiques d'identity-service, lues dans son JWKS
 *       ({@value #JWK_SET_URI}, variable JWT_JWKS_URI) ;</li>
 *   <li>le bean JwtDecoder, celui des chaînes des personnes : sessions RS256
 *       seulement ({@link IdentityPublicKeys#sessions}).</li>
 * </ul>
 * Les routes de service, quand le service en a, prennent leur propre
 * vérificateur sur les mêmes clés ({@link ServiceRoutes}) : un seul cache JWKS.
 *
 * <p>Aucune clé privée, aucun secret : un service vérificateur ne peut pas
 * fabriquer de jeton. identity-service ne l'importe pas : il vérifie les
 * sessions qu'il signe avec ses propres clés publiques, sans réseau.
 */
@Configuration(proxyBeanMethods = false)
public class JwksVerificationConfig {

    /** Adresse du JWKS d'identity-service, ex. http://identity-service:8081/.well-known/jwks.json. */
    public static final String JWK_SET_URI = "labeco.jwt.jwk-set-uri";

    @Bean
    IdentityPublicKeys identityPublicKeys(@Value("${" + JWK_SET_URI + "}") String jwkSetUri) {
        return IdentityPublicKeys.jwks(jwkSetUri);
    }

    @Bean
    JwtDecoder jwtDecoder(IdentityPublicKeys identityPublicKeys) {
        return identityPublicKeys.sessions();
    }
}
