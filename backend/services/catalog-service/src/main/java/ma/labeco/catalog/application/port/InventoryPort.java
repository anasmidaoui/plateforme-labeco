package ma.labeco.catalog.application.port;

import java.time.LocalDate;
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
     * Depots qui ont du stock (ou un reapprovisionnement date), pour la fiche
     * produit. Vide si inventory-service ne repond pas : la fiche garde sa pastille.
     */
    default Map<Long, List<Depot>> depotsFor(List<Long> variantIds) {
        return Map.of();
    }

    /** Un depot vu de la boutique : son nom, sa ville, ce qu'il peut expedier. */
    record Depot(String name, String city, int qtyAvailable, String leadTime, LocalDate restockEta) {
    }

    /**
     * @param stockStatus l'une des cinq valeurs attendues par le front :
     *                    in-stock, low-stock, out-of-stock, on-order, average-delay
     *                    (délai moyen d'approvisionnement : leadTime vaut alors « 5 j »)
     */
    record Availability(String stockStatus, int qtyAvailable, String leadTime) {

        public static Availability unknown() {
            return new Availability("out-of-stock", 0, "sur commande");
        }
    }
}
