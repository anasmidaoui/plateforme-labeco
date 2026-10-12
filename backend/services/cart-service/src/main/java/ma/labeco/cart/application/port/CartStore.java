package ma.labeco.cart.application.port;

import java.util.function.UnaryOperator;
import ma.labeco.cart.application.CartOwner;
import ma.labeco.cart.domain.Cart;

/** Conservation des paniers. Redis en production, une Map en test. */
public interface CartStore {

    /** @return le panier, vide s'il n'existe pas ou a expire */
    Cart load(CartOwner owner);

    /**
     * Applique une modification de facon atomique : si le panier change entre
     * la lecture et l'ecriture (deux onglets, deux clics), la modification est
     * rejouee sur la version a jour plutot que d'ecraser l'autre.
     *
     * @return le panier enregistre
     */
    Cart update(CartOwner owner, UnaryOperator<Cart> change);

    void delete(CartOwner owner);
}
