package ma.labeco.cart.application;

import java.time.Clock;
import java.util.List;
import ma.labeco.cart.application.port.CartStore;
import ma.labeco.cart.domain.Cart;
import ma.labeco.cart.domain.CartLine;
import ma.labeco.common.core.BusinessException;
import org.springframework.stereotype.Service;

/** Cas d'usage du panier. */
@Service
public class CartService {

    private final CartStore store;
    private final Clock clock;

    public CartService(CartStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    /** Un appel qui n'identifie aucun panier voit un panier vide. */
    public Cart get(CartOwner owner) {
        return owner == null ? Cart.empty() : store.load(owner);
    }

    public Cart add(CartOwner owner, String ref, int quantity) {
        return store.update(required(owner), cart -> cart.add(ref, quantity, clock.instant()));
    }

    public Cart setQuantity(CartOwner owner, String ref, int quantity) {
        return store.update(required(owner), cart -> cart.set(ref, quantity, clock.instant()));
    }

    public Cart remove(CartOwner owner, String ref) {
        return store.update(required(owner), cart -> cart.remove(ref, clock.instant()));
    }

    /** Remplace tout le contenu : reprise d'un panier tenu jusqu'ici par le navigateur. */
    public Cart replace(CartOwner owner, List<CartLine> lines) {
        Cart replacement = Cart.of(lines, clock.instant());
        return store.update(required(owner), cart -> replacement);
    }

    public void clear(CartOwner owner) {
        store.delete(required(owner));
    }

    /**
     * A la connexion, le panier constitue sans compte rejoint celui du compte,
     * puis disparait : rejouer la fusion (double clic, nouvel essai reseau) ne
     * double donc pas les quantites.
     */
    public Cart mergeGuest(CartOwner user, CartOwner guest) {
        if (user == null || user.guest()) {
            throw new BusinessException("AUTHENTICATION_REQUIRED", "Connectez-vous pour retrouver votre panier.");
        }
        if (guest == null || !guest.guest()) {
            return store.load(user);
        }
        Cart guestCart = store.load(guest);
        if (guestCart.isEmpty()) {
            return store.load(user);
        }
        Cart merged = store.update(user, cart -> cart.merge(guestCart, clock.instant()));
        store.delete(guest);
        return merged;
    }

    private static CartOwner required(CartOwner owner) {
        if (owner == null) {
            throw new BusinessException("CART_ID_REQUIRED",
                    "Panier non identifié : rechargez la page pour en ouvrir un.");
        }
        return owner;
    }
}
