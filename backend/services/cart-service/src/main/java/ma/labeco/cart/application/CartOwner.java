package ma.labeco.cart.application;

import java.util.Locale;
import java.util.UUID;
import ma.labeco.common.core.BusinessException;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * A qui appartient un panier : un compte (d'apres son jeton) ou un visiteur
 * sans compte (d'apres l'identifiant tire au hasard par son navigateur).
 *
 * @param key cle de stockage, « user:… » ou « guest:… »
 */
public record CartOwner(String key, boolean guest) {

    /** En-tete porte par le navigateur d'un visiteur sans compte. */
    public static final String CART_ID_HEADER = "X-Cart-Id";

    public static CartOwner user(Jwt jwt) {
        return new CartOwner("user:" + jwt.getSubject(), false);
    }

    /**
     * L'identifiant d'un panier invite est un UUID aleatoire : 122 bits, donc
     * impossible a deviner. Tout autre format est refuse, pour qu'aucune valeur
     * forgee ne puisse viser une autre cle Redis.
     */
    public static CartOwner guest(String cartId) {
        try {
            UUID id = UUID.fromString(cartId.trim());
            if (!id.toString().equals(cartId.trim().toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException(cartId);
            }
            return new CartOwner("guest:" + id, true);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BusinessException("INVALID_CART_ID", "Identifiant de panier invalide.");
        }
    }

    /**
     * Le compte l'emporte : connecte, on travaille toujours sur le panier du
     * compte, meme si le navigateur envoie encore son identifiant d'invite.
     *
     * @return null si l'appel n'identifie aucun panier
     */
    public static CartOwner resolve(Jwt jwt, String cartId) {
        if (jwt != null) {
            return user(jwt);
        }
        return cartId == null || cartId.isBlank() ? null : guest(cartId);
    }
}
