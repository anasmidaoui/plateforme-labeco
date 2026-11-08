package ma.labeco.inventory.domain;

import ma.labeco.common.core.BusinessException;

/**
 * Pas assez de stock pour une référence. inventory-service ne connaît pas le
 * nom des produits : order-service rédige le message pour l'utilisateur à
 * partir de variantId.
 */
public class InsufficientStock extends BusinessException {

    public static final String CODE = "INSUFFICIENT_STOCK";

    private final long variantId;
    private final int available;
    private final int requested;

    public InsufficientStock(long variantId, int available, int requested) {
        super(CODE, "Stock insuffisant pour la variante %d : %d disponible(s) pour %d demandé(s)."
                .formatted(variantId, available, requested));
        this.variantId = variantId;
        this.available = available;
        this.requested = requested;
    }

    public long variantId() {
        return variantId;
    }

    public int available() {
        return available;
    }

    public int requested() {
        return requested;
    }
}
