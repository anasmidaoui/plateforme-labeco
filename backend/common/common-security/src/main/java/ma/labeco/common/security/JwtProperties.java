package ma.labeco.common.security;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Cle des jetons de session (HS256), commune a tous les services : identity-service
 * signe, les autres verifient. D'ou une seule variable, JWT_SECRET, partout.
 *
 * <p>ttl et adminTtl ne servent qu'a l'emetteur : la session d'un administrateur
 * (console) est plus courte que celle d'un client (boutique).
 */
@ConfigurationProperties("labeco.jwt")
public record JwtProperties(String secret, Duration ttl, Duration adminTtl) {

    /** Prefixe du secret de developpement livre dans les application.yml. */
    static final String DEV_SECRET_PREFIX = "dev-only-";

    @ConstructorBinding
    public JwtProperties {
        // HS256 exige une cle d'au moins 256 bits ; plus court, Nimbus refuse de signer.
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(
                    "labeco.jwt.secret (variable JWT_SECRET) doit faire au moins 32 octets.");
        }
        if (ttl == null) {
            ttl = Duration.ofHours(8);
        }
        if (adminTtl == null) {
            adminTtl = Duration.ofHours(2);
        }
    }

    /** Verification seule, ou emission avec la duree d'admin par defaut. */
    public JwtProperties(String secret, Duration ttl) {
        this(secret, ttl, null);
    }

    public SecretKey key() {
        return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    public boolean isDevSecret() {
        return secret.startsWith(DEV_SECRET_PREFIX);
    }
}
