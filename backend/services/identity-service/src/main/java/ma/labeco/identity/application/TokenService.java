package ma.labeco.identity.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.JwtProperties;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/**
 * Emet les jetons de session. Le sujet est l'identifiant public (uuid) et non
 * l'id interne : un jeton ne revele pas combien de comptes existent.
 *
 * <p>Le laboratoire (claim org) est en revanche son id, celui que les autres
 * services stockent deja dans leurs colonnes organization_id.
 */
@Service
public class TokenService {

    private final JwtEncoder encoder;
    private final Duration ttl;
    private final Duration adminTtl;
    private final Clock clock;

    public TokenService(JwtEncoder encoder, JwtProperties properties, Clock clock) {
        this.encoder = encoder;
        this.ttl = properties.ttl();
        this.adminTtl = properties.adminTtl();
        this.clock = clock;
    }

    public record IssuedToken(String value, Instant expiresAt) {
    }

    /** @param organizationId laboratoire du client ; null pour un administrateur LabEco */
    public IssuedToken issue(UUID subject, String email, String role, Long organizationId) {
        Instant now = clock.instant();
        // Session d'administrateur plus courte : un jeton vole sert moins longtemps.
        Instant expiresAt = now.plus("admin".equals(role) ? adminTtl : ttl);
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject(subject.toString())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim(JwtKeys.EMAIL_CLAIM, email)
                .claim(JwtKeys.ROLE_CLAIM, role);
        if (organizationId != null) {
            claims.claim(JwtKeys.ORG_CLAIM, organizationId);
        }
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String value = encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
        return new IssuedToken(value, expiresAt);
    }
}
