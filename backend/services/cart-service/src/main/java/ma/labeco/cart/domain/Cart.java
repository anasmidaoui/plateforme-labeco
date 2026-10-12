package ma.labeco.cart.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import ma.labeco.common.core.BusinessException;

/**
 * Contenu d'un panier : des references et des quantites, dans l'ordre d'ajout.
 *
 * <p>Aucun prix ici, volontairement : un prix stocke dans le panier serait
 * perime au premier changement de tarif. Le front affiche le tarif du
 * catalogue, et order-service le reverifie a la commande.
 *
 * <p>Immuable : chaque operation rend un nouveau panier, ce qui permet de la
 * rejouer sans risque quand Redis signale une modification concurrente.
 */
public record Cart(List<CartLine> lines, Instant updatedAt) {

    /** Meme plafond que les lignes d'une commande verifiees par catalog-service. */
    public static final int MAX_LINES = 200;

    public Cart {
        lines = List.copyOf(lines);
    }

    public static Cart empty() {
        return new Cart(List.of(), null);
    }

    public boolean isEmpty() {
        return lines.isEmpty();
    }

    /** Nombre d'articles, quantites cumulees : la pastille de l'en-tete. */
    public int itemCount() {
        return lines.stream().mapToInt(CartLine::quantity).sum();
    }

    /** Ajoute une quantite ; une reference deja presente voit sa quantite augmenter. */
    public Cart add(String ref, int quantity, Instant now) {
        String key = CartLine.normalizeRef(ref);
        if (quantity < 1) {
            throw invalidQuantity();
        }
        List<CartLine> next = new ArrayList<>(lines);
        int index = indexOf(key);
        if (index >= 0) {
            CartLine current = next.get(index);
            next.set(index, new CartLine(key, capped((long) current.quantity() + quantity)));
        } else {
            requireRoom();
            next.add(new CartLine(key, capped(quantity)));
        }
        return new Cart(next, now);
    }

    /** Fixe la quantite d'une reference ; zero la retire. */
    public Cart set(String ref, int quantity, Instant now) {
        String key = CartLine.normalizeRef(ref);
        if (quantity < 0 || quantity > CartLine.MAX_QUANTITY) {
            throw invalidQuantity();
        }
        if (quantity == 0) {
            return remove(key, now);
        }
        List<CartLine> next = new ArrayList<>(lines);
        int index = indexOf(key);
        if (index >= 0) {
            next.set(index, new CartLine(key, quantity));
        } else {
            requireRoom();
            next.add(new CartLine(key, quantity));
        }
        return new Cart(next, now);
    }

    public Cart remove(String ref, Instant now) {
        String key = CartLine.normalizeRef(ref);
        List<CartLine> next = lines.stream().filter(line -> !line.ref().equals(key)).toList();
        return next.size() == lines.size() ? this : new Cart(next, now);
    }

    /**
     * Remplace tout le contenu : reprise d'un panier tenu jusqu'ici par le
     * navigateur. Une reference repetee voit ses quantites cumulees.
     */
    public static Cart of(List<CartLine> requested, Instant now) {
        if (requested.size() > MAX_LINES) {
            throw cartFull();
        }
        Cart cart = new Cart(List.of(), now);
        for (CartLine line : requested) {
            cart = cart.add(line.ref(), line.quantity(), now);
        }
        return cart;
    }

    /**
     * Verse un autre panier dans celui-ci : a la connexion, le panier constitue
     * sans compte rejoint celui du compte. Les quantites d'une meme reference
     * s'additionnent ; au-dela du nombre de lignes permis, le surplus est ecarte
     * plutot que de faire echouer la connexion.
     */
    public Cart merge(Cart other, Instant now) {
        if (other.isEmpty()) {
            return this;
        }
        Cart merged = this;
        for (CartLine line : other.lines()) {
            if (merged.indexOf(line.ref()) < 0 && merged.lines.size() >= MAX_LINES) {
                continue;
            }
            merged = merged.add(line.ref(), line.quantity(), now);
        }
        return merged;
    }

    private int indexOf(String ref) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).ref().equals(ref)) {
                return i;
            }
        }
        return -1;
    }

    private void requireRoom() {
        if (lines.size() >= MAX_LINES) {
            throw cartFull();
        }
    }

    private static int capped(long quantity) {
        return (int) Math.min(quantity, CartLine.MAX_QUANTITY);
    }

    private static BusinessException invalidQuantity() {
        return new BusinessException("INVALID_QUANTITY",
                "La quantité doit être comprise entre 1 et " + CartLine.MAX_QUANTITY + ".");
    }

    private static BusinessException cartFull() {
        return new BusinessException("CART_FULL",
                "Le panier est limité à " + MAX_LINES + " références : passez une première commande "
                        + "ou demandez un devis pour les volumes plus importants.");
    }
}
