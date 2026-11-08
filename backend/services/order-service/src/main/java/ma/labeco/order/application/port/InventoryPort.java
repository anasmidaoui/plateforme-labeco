package ma.labeco.order.application.port;

import java.util.List;

/**
 * Stock des commandes, tenu par inventory-service : réservé à la commande,
 * retiré à l'expédition, rendu à l'annulation. Chaque appel est rejouable
 * sans effet de bord.
 */
public interface InventoryPort {

    /**
     * Tout ou rien.
     *
     * @throws ShortStock si une référence n'a pas assez de stock
     */
    void reserve(long orderId, List<StockLine> lines);

    void release(long orderId);

    /** @throws ShortStock si ce qui n'avait pas été réservé n'est pas en stock */
    void ship(long orderId, List<StockLine> lines);

    record StockLine(long variantId, int quantity) {
    }

    /** Refus d'inventory-service ; OrderService en fait un message avec le nom du produit. */
    final class ShortStock extends RuntimeException {

        private final long variantId;
        private final int available;
        private final int requested;

        public ShortStock(long variantId, int available, int requested) {
            super("Stock insuffisant pour la variante " + variantId);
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
}
