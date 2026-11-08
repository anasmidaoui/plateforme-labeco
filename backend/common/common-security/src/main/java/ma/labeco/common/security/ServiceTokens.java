package ma.labeco.common.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import javax.crypto.SecretKey;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

/**
 * Jeton d'un service qui en appelle un autre (order-service vers
 * inventory-service pour réserver le stock), signé avec le même secret que
 * les sessions.
 *
 * <p>Rôle « service » : identity-service ne l'attribue jamais à un compte, un
 * client ne peut donc pas l'obtenir, même en appelant le service sans passer
 * par nginx. Valable une minute et régénéré à chaque appel : rien à stocker ni
 * à renouveler.
 */
public final class ServiceTokens {

    public static final String SERVICE_ROLE = "service";

    static final Duration TTL = Duration.ofMinutes(1);

    private final JwtEncoder encoder;
    private final String serviceName;
    private final Clock clock;

    /** @param serviceName inscrit comme sujet du jeton, pour les journaux de l'appelé */
    public ServiceTokens(SecretKey key, String serviceName, Clock clock) {
        this.encoder = JwtKeys.encoder(key);
        this.serviceName = serviceName;
        this.clock = clock;
    }

    /** Valeur à placer après « Bearer ». */
    public String issue() {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject(serviceName)
                .issuedAt(now)
                .expiresAt(now.plus(TTL))
                .claim(JwtKeys.ROLE_CLAIM, SERVICE_ROLE)
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }
}
