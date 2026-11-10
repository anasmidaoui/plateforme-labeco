package ma.labeco.inventory.domain;

/**
 * Traduit un stock physique en pastille d'affichage.
 *
 * <p>Fonction pure, sans Spring ni base : les cinq valeurs rendues sont
 * exactement celles attendues par le type StockStatus du front.
 */
public final class AvailabilityStatus {

    public static final String IN_STOCK = "in-stock";
    public static final String LOW_STOCK = "low-stock";
    public static final String OUT_OF_STOCK = "out-of-stock";
    public static final String ON_ORDER = "on-order";
    /** Pas de stock, mais LabEco approvisionne en N jours en moyenne (réglé dans la console). */
    public static final String AVERAGE_DELAY = "average-delay";

    private AvailabilityStatus() {
    }

    /**
     * @param qtyAvailable quantite disponible, reservations deduites
     * @param lowThreshold seuil en dessous duquel on alerte
     * @param restockPlanned vrai si un reapprovisionnement est date
     */
    public static String of(int qtyAvailable, int lowThreshold, boolean restockPlanned) {
        return of(qtyAvailable, lowThreshold, restockPlanned, null);
    }

    /**
     * Le stock disponible passe toujours d'abord : « En stock » promet mieux
     * qu'un délai moyen. Épuisé, le délai moyen passe avant un
     * réapprovisionnement daté : c'est l'engagement affiché au client.
     *
     * @param averageDelayDays délai moyen d'approvisionnement, null s'il n'y en a pas
     */
    public static String of(int qtyAvailable, int lowThreshold, boolean restockPlanned, Integer averageDelayDays) {
        if (qtyAvailable <= 0) {
            if (averageDelayDays != null) {
                return AVERAGE_DELAY;
            }
            // Distinguer les deux cas change le discours commercial : « sur
            // commande » se vend, « rupture » ne se vend pas.
            return restockPlanned ? ON_ORDER : OUT_OF_STOCK;
        }
        return qtyAvailable <= lowThreshold ? LOW_STOCK : IN_STOCK;
    }

    /** Délai repris sur la pastille : « Délai moyen : 5 j ». */
    public static String averageDelayLabel(int days) {
        return days + " j";
    }
}
