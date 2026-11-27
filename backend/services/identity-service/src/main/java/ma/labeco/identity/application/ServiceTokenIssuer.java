package ma.labeco.identity.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.ServicePermission;
import ma.labeco.identity.config.IdentitySigningKey;
import ma.labeco.identity.config.ServiceTokenProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/**
 * Émet les jetons de service (RS256) des microservices authentifiés.
 *
 * <p>Ce que le jeton contient n'est pas choisi par le service demandeur :
 * <ul>
 *   <li>sub : le service authentifié par son secret, jamais une valeur reçue ;</li>
 *   <li>scope : les permissions demandées, chacune accordée à ce service par la
 *       matrice {@link ServicePermission}, sinon refus (invalid_scope) ;</li>
 *   <li>aud : le service qui détient ces permissions, déduit de la matrice ;
 *       une demande qui mêle deux destinataires est refusée.</li>
 * </ul>
 * S'y ajoutent iss, role « service » (ROLE_SERVICE chez le destinataire), iat,
 * exp et un jti aléatoire. Les sessions des personnes sont l'affaire de
 * {@link TokenService} : signées par la même clé, mais d'une autre catégorie
 * (audience labeco-api, rôle client ou admin), qu'aucune route de service
 * n'accepte.
 */
@Service
public class ServiceTokenIssuer {

    private static final Logger log = LoggerFactory.getLogger(ServiceTokenIssuer.class);

    /** Une demande porte quelques permissions, toutes pour un même destinataire. */
    static final int MAX_PERMISSIONS = 8;
    static final int MAX_SCOPE_LENGTH = 256;

    /** Jeton émis ; sa valeur n'apparaît pas dans toString(). */
    public record IssuedServiceToken(String value, long expiresIn, String scope, String audience, String id) {

        @Override
        public String toString() {
            return "IssuedServiceToken[audience=" + audience + ", scope=" + scope + ", id=" + id + "]";
        }
    }

    /** Demande refusée : code d'erreur OAuth (RFC 6749 §5.2) et description ASCII. */
    public static final class Refused extends RuntimeException {

        private final String error;

        Refused(String error, String description) {
            super(description);
            this.error = error;
        }

        public String error() {
            return error;
        }
    }

    private final IdentitySigningKey signingKey;
    private final Duration ttl;
    private final Clock clock;
    private final List<ServicePermission> catalog;

    @Autowired
    public ServiceTokenIssuer(IdentitySigningKey signingKey, ServiceTokenProperties properties, Clock clock) {
        this(signingKey, properties.ttl(), clock, ServicePermission.ALL);
    }

    /** @param catalog permissions existantes : la matrice de common-security, sauf dans les tests */
    ServiceTokenIssuer(IdentitySigningKey signingKey, Duration ttl, Clock clock, List<ServicePermission> catalog) {
        this.signingKey = signingKey;
        this.ttl = ttl;
        this.clock = clock;
        this.catalog = List.copyOf(catalog);
    }

    /**
     * @param clientId          service authentifié par son secret
     * @param scope             permissions demandées, séparées par des espaces
     * @param requestedAudience destinataire annoncé par le service, facultatif ; s'il
     *                          est donné, il doit être celui que la matrice déduit
     * @throws Refused si une permission est inconnue, non accordée, ou si les permissions
     *     ou l'audience annoncée désignent plusieurs destinataires
     */
    public IssuedServiceToken issue(String clientId, String scope, String requestedAudience) {
        List<ServicePermission> permissions = permissions(clientId, scope);
        Set<String> audiences = permissions.stream().map(ServicePermission::audience).collect(Collectors.toSet());
        if (audiences.size() != 1) {
            throw refused(clientId, "invalid_scope",
                    "Permissions destinees a plusieurs services : demandez un jeton par destinataire.");
        }
        String audience = audiences.iterator().next();
        if (requestedAudience != null && !requestedAudience.equals(audience)) {
            throw refused(clientId, "invalid_target", "Audience incompatible avec les permissions demandees.");
        }
        String grantedScope = permissions.stream().map(ServicePermission::name).sorted()
                .collect(Collectors.joining(" "));

        Instant now = clock.instant();
        String id = UUID.randomUUID().toString();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject(clientId)
                .audience(List.of(audience))
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .id(id)
                .claim(JwtKeys.ROLE_CLAIM, JwtKeys.SERVICE_ROLE)
                .claim(JwtKeys.SCOPE_CLAIM, grantedScope)
                .build();
        String value = signingKey.encoder().encode(JwtEncoderParameters.from(JwtKeys.header(), claims))
                .getTokenValue();
        // Trace d'audit : qui, pour qui, quoi, quel jti. Jamais le jeton lui-même.
        log.info("Jeton de service emis : client={}, audience={}, scope={}, jti={}, valable {} s",
                clientId, audience, grantedScope, id, ttl.toSeconds());
        return new IssuedServiceToken(value, ttl.toSeconds(), grantedScope, audience, id);
    }

    /** Permissions demandées, toutes connues et accordées à ce service ; sans doublon. */
    private List<ServicePermission> permissions(String clientId, String scope) {
        if (scope == null || scope.isBlank()) {
            throw refused(clientId, "invalid_scope", "Parametre scope absent : indiquez les permissions demandees.");
        }
        if (scope.length() > MAX_SCOPE_LENGTH) {
            throw refused(clientId, "invalid_scope", "Parametre scope trop long.");
        }
        // RFC 6749 §3.3 : valeurs séparées par des espaces.
        String[] names = scope.trim().split(" +");
        if (names.length > MAX_PERMISSIONS) {
            throw refused(clientId, "invalid_scope", "Trop de permissions demandees.");
        }
        Map<String, ServicePermission> granted = new LinkedHashMap<>();
        for (String name : names) {
            ServicePermission permission = known(name).orElseThrow(() -> refused(clientId, "invalid_scope",
                    "Permission inconnue : " + (ServicePermission.isValidName(name) ? name : "illisible") + "."));
            if (!permission.isGrantedTo(clientId)) {
                throw refused(clientId, "invalid_scope", "Permission non accordee a " + clientId + " : " + name + ".");
            }
            granted.put(name, permission);
        }
        return List.copyOf(granted.values());
    }

    private Optional<ServicePermission> known(String name) {
        return catalog.stream().filter(permission -> permission.name().equals(name)).findFirst();
    }

    private static Refused refused(String clientId, String error, String description) {
        // La description ne contient que des noms déjà validés : rien de ce que le client a envoyé tel quel.
        log.warn("Jeton de service refuse : client={}, motif={} ({})", clientId, error, description);
        return new Refused(error, description);
    }
}
