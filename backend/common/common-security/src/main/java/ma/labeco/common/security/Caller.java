package ma.labeco.common.security;

import ma.labeco.common.core.BusinessException;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Auteur d'un appel, d'apres le jeton deja verifie par Spring Security
 * (signature, emetteur, expiration). Partage par les services qui filtrent
 * leurs donnees par laboratoire (commandes, factures).
 *
 * @param organizationId laboratoire du client ; null pour un administrateur
 */
public record Caller(boolean admin, Long organizationId) {

    public static Caller from(Jwt jwt) {
        boolean admin = "admin".equals(jwt.getClaimAsString(JwtKeys.ROLE_CLAIM));
        Object org = jwt.getClaim(JwtKeys.ORG_CLAIM);
        Long organizationId = org instanceof Number number ? number.longValue() : null;
        if (!admin && organizationId == null) {
            // Jeton emis avant que le laboratoire n'y figure : sans lui, impossible
            // de savoir quelles commandes montrer. On redemande une connexion.
            throw new BusinessException("SESSION_OUTDATED",
                    "Votre session doit être renouvelée : reconnectez-vous.");
        }
        return new Caller(admin, admin ? null : organizationId);
    }
}
