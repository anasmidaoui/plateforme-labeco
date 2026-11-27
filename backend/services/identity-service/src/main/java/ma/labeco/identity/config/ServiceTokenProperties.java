package ma.labeco.identity.config;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Jetons de service : délivrés par POST /oauth2/token aux autres microservices.
 * Signés par la même clé RSA que les sessions des personnes
 * ({@link SigningKeyProperties}), mais ni leur durée ni leur audience ne sont
 * partagées avec elles.
 *
 * @param ttl     durée de vie d'un jeton de service
 * @param clients service -> hachage bcrypt de son secret ; une valeur vide
 *                laisse le service sans accès
 */
@ConfigurationProperties("labeco.service-tokens")
public record ServiceTokenProperties(Duration ttl, Map<String, String> clients) {

    static final Duration DEFAULT_TTL = Duration.ofMinutes(5);

    /** Au-dessous, ServiceTokenClient (10 s de marge, renouvellement à mi-vie) redemanderait sans cesse. */
    static final Duration MIN_TTL = Duration.ofSeconds(30);

    /** Au-dessus, un jeton volé resterait utilisable trop longtemps. */
    static final Duration MAX_TTL = Duration.ofMinutes(15);

    public ServiceTokenProperties {
        ttl = ttl == null ? DEFAULT_TTL : ttl;
        if (ttl.compareTo(MIN_TTL) < 0 || ttl.compareTo(MAX_TTL) > 0) {
            throw new IllegalStateException(
                    "labeco.service-tokens.ttl (SERVICE_TOKEN_TTL) doit etre compris entre 30 s et 15 min.");
        }
        Map<String, String> copy = new LinkedHashMap<>();
        if (clients != null) {
            clients.forEach((client, hash) -> copy.put(client, hash == null ? "" : hash.trim()));
        }
        clients = Map.copyOf(copy);
    }
}
