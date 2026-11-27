package ma.labeco.common.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Durees des sessions des personnes, lues par l'emetteur seul
 * (identity-service) : la session d'un administrateur (console) est plus
 * courte que celle d'un client (boutique).
 *
 * <p>Plus aucun secret ici : les sessions sont signees RS256 par la cle privee
 * d'identity-service (labeco.jwt.rsa) et verifiees ailleurs avec ses cles
 * publiques (labeco.jwt.jwk-set-uri, {@link JwksVerificationConfig}).
 *
 * @param ttl      session d'un client (JWT_TTL), 8 h par defaut
 * @param adminTtl session d'un administrateur (JWT_ADMIN_TTL), 2 h par defaut
 */
@ConfigurationProperties("labeco.jwt")
public record JwtProperties(Duration ttl, Duration adminTtl) {

    public JwtProperties {
        if (ttl == null) {
            ttl = Duration.ofHours(8);
        }
        if (adminTtl == null) {
            adminTtl = Duration.ofHours(2);
        }
    }
}
