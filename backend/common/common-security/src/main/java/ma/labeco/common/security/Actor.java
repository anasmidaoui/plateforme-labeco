package ma.labeco.common.security;

import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Qui a fait une action, pour les historiques (commandes, fiches, stock) :
 * l'e-mail du compte, lu dans le jeton déjà vérifié par Spring Security.
 */
public final class Actor {

    private Actor() {
    }

    /** « admin@labeco.ma » ; à défaut d'e-mail, l'identifiant du compte ; null sans jeton. */
    public static String of(Jwt jwt) {
        if (jwt == null) {
            return null;
        }
        String email = jwt.getClaimAsString(JwtKeys.EMAIL_CLAIM);
        if (email != null && !email.isBlank()) {
            return email.trim();
        }
        return jwt.getSubject() == null ? null : "compte " + jwt.getSubject();
    }
}
