package ma.labeco.common.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.jwk.source.RateLimitReachedException;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.DefaultResourceRetriever;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Clés publiques d'identity-service, chez un service qui vérifie des jetons.
 * Aucune clé privée n'est lue ni connue ici.
 *
 * <p>Une seule source de clés par service, donc un seul cache et une seule
 * lecture du JWKS, et un vérificateur par catégorie de jeton :
 * <ul>
 *   <li>{@link #sessions()} : jeton d'une personne ({@link JwtKeys#sessionValidator}) ;</li>
 *   <li>{@link #services(String)} : jeton d'un service, adressé au service qui
 *       vérifie ({@link JwtKeys#serviceValidator}).</li>
 * </ul>
 * Les deux catégories sont signées par la même clé : chaque vérificateur refuse
 * le jeton de l'autre. Une signature valide ne suffit jamais.
 *
 * <p>Communs aux deux, composants standard : {@link JWKSourceBuilder} de Nimbus
 * pour les clés, {@link NimbusJwtDecoder} de Spring Security pour la signature
 * et les validateurs.
 * <ul>
 *   <li>RS256 est imposé par le vérificateur, jamais lu dans le jeton : un jeton
 *       HS256 ou non signé (alg none) est refusé ;</li>
 *   <li>la clé est choisie par le kid du jeton parmi les clés publiées. Un kid
 *       inconnu fait relire le JWKS (rotation de clé), avec une fréquence limitée ;
 *       s'il n'y figure toujours pas, le jeton est refusé ;</li>
 *   <li>identity-service injoignable : les clés déjà lues servent encore pendant
 *       {@code outageTolerance}. Sans clé, aucun jeton n'est accepté : la
 *       vérification échoue en erreur de service, que les chaînes rendent en 503
 *       ({@link BearerFailures}).</li>
 * </ul>
 */
public final class IdentityPublicKeys {

    private final JWKSource<SecurityContext> keys;

    private IdentityPublicKeys(JWKSource<SecurityContext> keys) {
        this.keys = keys;
    }

    /** Clés lues dans le JWKS d'identity-service, avec les réglages par défaut. */
    public static IdentityPublicKeys jwks(String jwkSetUri) {
        return jwks(jwkSetUri, JwksSettings.DEFAULTS);
    }

    /**
     * @param jwkSetUri adresse du JWKS d'identity-service, ex. http://identity-service:8081/.well-known/jwks.json
     */
    public static IdentityPublicKeys jwks(String jwkSetUri, JwksSettings settings) {
        JWKSourceBuilder<SecurityContext> builder = JWKSourceBuilder.<SecurityContext>create(url(jwkSetUri),
                        new DefaultResourceRetriever(millis(settings.connectTimeout()), millis(settings.readTimeout()),
                                JWKSourceBuilder.DEFAULT_HTTP_SIZE_LIMIT))
                .cache(settings.cacheTtl().toMillis(), settings.refreshTimeout().toMillis())
                // Relecture anticipée (30 s avant expiration, sans bloquer l'appel), quand la
                // durée du cache la permet : les clés ne manquent jamais au moment de l'expiration.
                .refreshAheadCache(settings.cacheTtl().toMillis()
                        >= JWKSourceBuilder.DEFAULT_REFRESH_AHEAD_TIME + settings.refreshTimeout().toMillis())
                .retrying(true);
        builder = settings.minRefreshInterval().isZero()
                ? builder.rateLimited(false)
                : builder.rateLimited(settings.minRefreshInterval().toMillis());
        builder = settings.outageTolerance().isZero()
                ? builder.outageTolerant(false)
                : builder.outageTolerant(settings.outageTolerance().toMillis());
        JWKSource<SecurityContext> published = builder.build();

        // Un kid inconnu présenté pendant que les relectures sont limitées : refusé comme
        // tout kid inconnu (jeton invalide), et non comme une panne d'identity-service.
        JWKSource<SecurityContext> keys = (selector, context) -> {
            try {
                return published.get(selector, context);
            } catch (RateLimitReachedException e) {
                return List.of();
            }
        };
        return new IdentityPublicKeys(keys);
    }

    /**
     * Clés connues d'avance, sans réseau : identity-service vérifie ainsi les
     * sessions qu'il a lui-même signées (clé courante et clés précédentes).
     *
     * @param publicKeys parties publiques seulement : un vérificateur n'a pas de quoi signer
     */
    public static IdentityPublicKeys of(JWKSet publicKeys) {
        List<JWK> keys = publicKeys.getKeys();
        if (keys.isEmpty()) {
            throw new IllegalArgumentException("Au moins une cle publique est requise.");
        }
        if (keys.stream().anyMatch(JWK::isPrivate)) {
            throw new IllegalArgumentException("Un verificateur ne recoit que des cles publiques.");
        }
        return new IdentityPublicKeys(new ImmutableJWKSet<>(publicKeys));
    }

    /** Sessions des personnes : le vérificateur des routes utilisateur et administrateur. */
    public JwtDecoder sessions() {
        return decoder(JwtKeys.sessionValidator());
    }

    /**
     * Jetons de service adressés à ce service : le vérificateur des routes de
     * service ({@link ServiceRoutes}), jamais celui des personnes.
     *
     * @param audience nom du service qui vérifie, ex. « pricing-service »
     */
    public JwtDecoder services(String audience) {
        return decoder(JwtKeys.serviceValidator(audience));
    }

    private JwtDecoder decoder(OAuth2TokenValidator<Jwt> validator) {
        DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, keys));
        // Les claims sont vérifiés par les validateurs de Spring, comme partout ailleurs.
        processor.setJWTClaimsSetVerifier((claims, context) -> {
        });
        NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);
        decoder.setJwtValidator(validator);
        return decoder;
    }

    private static URL url(String jwkSetUri) {
        try {
            URI uri = URI.create(jwkSetUri == null ? "" : jwkSetUri.trim());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https")) {
                throw new IllegalArgumentException("Adresse du JWKS invalide : http(s)://... attendu.");
            }
            return uri.toURL();
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("Adresse du JWKS invalide : http(s)://... attendu.", e);
        }
    }

    private static int millis(Duration duration) {
        return (int) Math.min(Integer.MAX_VALUE, duration.toMillis());
    }
}
