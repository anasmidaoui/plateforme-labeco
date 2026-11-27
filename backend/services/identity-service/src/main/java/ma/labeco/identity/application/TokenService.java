package ma.labeco.identity.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.JwtProperties;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/**
 * Emet les jetons de session des personnes, signes RS256 par la cle privee
 * d'identity-service (en-tete alg RS256, typ JWT, kid de la cle publiee dans
 * le JWKS) : les autres services les verifient sans pouvoir en fabriquer.
 *
 * <p>Le sujet est l'identifiant public (uuid) et non l'id interne : un jeton
 * ne revele pas combien de comptes existent. Le laboratoire (claim org) est en
 * revanche son id, celui que les autres services stockent deja dans leurs
 * colonnes organization_id.
 *
 * <p>L'audience {@value JwtKeys#SESSION_AUDIENCE} marque le jeton comme une
 * session : les routes des services ne l'acceptent pas, et un jeton de service
 * (audience d'un service, role service) n'ouvre pas les routes des personnes.
 *
 * <p>Chaque session dit comment la personne s'est authentifiee : amr (RFC 8176)
 * et auth_time. Une session d'administrateur n'est emise qu'apres le deuxieme
 * facteur (amr contient « mfa ») ; tous les services le verifient
 * (JwtKeys.adminMfaValidator). Pas d'acr : un seul niveau d'assurance par role,
 * que amr suffit a prouver.
 */
@Service
public class TokenService {

    private final JwtEncoder encoder;
    private final Duration ttl;
    private final Duration adminTtl;
    private final Clock clock;

    /** @param encoder l'encodeur RS256 de la cle d'identity-service (bean de SecurityConfig) */
    public TokenService(JwtEncoder encoder, JwtProperties properties, Clock clock) {
        this.encoder = encoder;
        this.ttl = properties.ttl();
        this.adminTtl = properties.adminTtl();
        this.clock = clock;
    }

    public record IssuedToken(String value, Instant expiresAt) {
    }

    /** Session apres le mot de passe seul : un client. */
    public IssuedToken issue(UUID subject, String email, String role, Long organizationId) {
        return issue(subject, email, role, organizationId, List.of(JwtKeys.AMR_PASSWORD));
    }

    /**
     * @param role           « client » ou « admin » ; jamais « service », qui n'est pas celui d'une personne
     * @param organizationId laboratoire du client ; null pour un administrateur LabEco
     * @param methods        methodes d'authentification effectivement verifiees (amr)
     * @throws IllegalArgumentException une session d'administrateur sans « mfa »
     */
    public IssuedToken issue(UUID subject, String email, String role, Long organizationId, List<String> methods) {
        if (role == null || !JwtKeys.SESSION_ROLES.contains(role)) {
            throw new IllegalArgumentException("Role de session inconnu : " + role + ".");
        }
        if (methods == null || methods.isEmpty()) {
            throw new IllegalArgumentException("Methodes d'authentification (amr) obligatoires.");
        }
        if (JwtKeys.ADMIN_ROLE.equals(role) && !methods.contains(JwtKeys.AMR_MULTI_FACTOR)) {
            throw new IllegalArgumentException("Une session d'administrateur exige l'authentification multifacteur.");
        }
        Instant now = clock.instant();
        // Session d'administrateur plus courte : un jeton vole sert moins longtemps.
        Instant expiresAt = now.plus("admin".equals(role) ? adminTtl : ttl);
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject(subject.toString())
                .audience(List.of(JwtKeys.SESSION_AUDIENCE))
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim(JwtKeys.EMAIL_CLAIM, email)
                .claim(JwtKeys.ROLE_CLAIM, role)
                .claim(JwtKeys.AMR_CLAIM, List.copyOf(methods))
                // L'authentification vient d'avoir lieu : c'est elle qui ouvre la session.
                .claim(JwtKeys.AUTH_TIME_CLAIM, now.getEpochSecond());
        if (organizationId != null) {
            claims.claim(JwtKeys.ORG_CLAIM, organizationId);
        }
        String value = encoder.encode(JwtEncoderParameters.from(JwtKeys.header(), claims.build())).getTokenValue();
        return new IssuedToken(value, expiresAt);
    }
}
