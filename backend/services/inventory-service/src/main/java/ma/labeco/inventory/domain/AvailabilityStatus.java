package ma.labeco.inventory.domain;

/**
 * Traduit un stock physique en pastille d'affichage.
 *
 * <p>Fonction pure, sans Spring ni base : les quatre valeurs rendues sont
 * exactement celles attendues par le type StockStatus du front.
 */
public final class AvailabilityStatus {

    public static final String IN_STOCK = "in-stock";
    public static final String LOW_STOCK = "low-stock";
    public static final String OUT_OF_STOCK = "out-of-stock";
    public static final String ON_ORDER = "on-order";

    private AvailabilityStatus() {
    }

    /**
     * @param qtyAvailable quantite disponible, reservations deduites
     * @param lowThreshold seuil en dessous duquel on alerte
     * @param restockPlanned vrai si un reapprovisionnement est date
     */
    public static String of(int qtyAvailable, int lowThreshold, boolean restockPlanned) {
        if (qtyAvailable <= 0) {
            // Distinguer les deux cas change le discours commercial : « sur
            // commande » se vend, « rupture » ne se vend pas.
            return restockPlanned ? ON_ORDER : OUT_OF_STOCK;
        }
        return qtyAvailable <= lowThreshold ? LOW_STOCK : IN_STOCK;
    }
}
