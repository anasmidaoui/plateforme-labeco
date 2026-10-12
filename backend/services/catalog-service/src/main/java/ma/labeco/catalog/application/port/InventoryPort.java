package ma.labeco.catalog.application.port;

import java.util.List;
import java.util.Map;

/**
 * Acces a la disponibilite, detenue par inventory-service.
 *
 * <p>Meme principe que {@link PricingPort} : un appel par page, jamais par
 * ligne.
 */
public interface InventoryPort {

    /** Disponibilite des variantes demandees. */
    Map<Long, Availability> availabilityFor(List<Long> variantIds);

    /**
     * @param stockStatus l'une des quatre valeurs attendues par le front :
     *                    in-stock, low-stock, out-of-stock, on-order
     */
    record Availability(String stockStatus, int qtyAvailable, String leadTime) {

        public static Availability unknown() {
            return new Availability("out-of-stock", 0, "sur commande");
        }
    }
}
