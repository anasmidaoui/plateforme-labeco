package ma.labeco.inventory.domain;

import ma.labeco.common.core.BusinessException;

/** Saisie du stock d'un entrepot par l'administration. */
public final class StockRules {

    /** Au-dela, c'est presque surement une faute de frappe. */
    static final int MAX_QUANTITY = 1_000_000;

    private StockRules() {
    }

    /**
     * Quantite physique saisie apres inventaire. Elle ne peut pas descendre
     * sous ce qui est deja reserve pour des commandes : ces articles sont
     * promis, les faire disparaitre du stock creerait une vente a decouvert.
     */
    public static int onHand(Integer quantity, int reserved, String warehouse) {
        if (quantity == null || quantity < 0 || quantity > MAX_QUANTITY) {
            throw new BusinessException("INVALID_QUANTITY",
                    "Quantité invalide pour %s : entre 0 et %d.".formatted(warehouse, MAX_QUANTITY));
        }
        if (quantity < reserved) {
            throw new BusinessException("BELOW_RESERVED",
                    "%s : %d unité(s) déjà réservée(s) pour des commandes, le stock ne peut pas descendre en dessous."
                            .formatted(warehouse, reserved));
        }
        return quantity;
    }

    /** Seuil d'alerte « stock limité ». */
    public static int threshold(Integer value) {
        if (value == null) {
            return 5;
        }
        if (value < 0 || value > MAX_QUANTITY) {
            throw new BusinessException("INVALID_THRESHOLD", "Seuil d'alerte invalide.");
        }
        return value;
    }

    /** Delai moyen d'approvisionnement : null le retire, sinon 1 a 365 jours. */
    public static Integer averageDelay(Integer days) {
        if (days == null) {
            return null;
        }
        if (days < 1 || days > 365) {
            throw new BusinessException("INVALID_AVERAGE_DELAY", "Le délai moyen doit être compris entre 1 et 365 jours.");
        }
        return days;
    }

    /** Delai affiche sur la pastille, ex. « 48h » ou « 2 semaines ». */
    public static String leadTime(String value) {
        if (value == null || value.isBlank()) {
            return "48h";
        }
        String clean = value.trim();
        if (clean.length() > 40) {
            throw new BusinessException("INVALID_LEAD_TIME", "Délai trop long à afficher (40 caractères au plus).");
        }
        return clean;
    }
}
