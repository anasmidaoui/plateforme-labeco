package ma.labeco.cart.domain;

import ma.labeco.common.core.BusinessException;

/** Une reference du catalogue et sa quantite. */
public record CartLine(String ref, int quantity) {

    /** Au-dela, c'est un appel d'offres : le devis est le bon canal. */
    public static final int MAX_QUANTITY = 9999;

    /** Les references VWR font une douzaine de caracteres ; 64 laisse de la marge. */
    static final int MAX_REF_LENGTH = 64;

    /**
     * Reference nettoyee des espaces de saisie. Le panier ne verifie pas
     * qu'elle existe au catalogue : il ne depend que de Redis, et order-service
     * refuse de toute facon une reference inconnue au moment de commander.
     */
    public static String normalizeRef(String ref) {
        String trimmed = ref == null ? "" : ref.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_REF_LENGTH
                || trimmed.chars().anyMatch(Character::isISOControl)) {
            throw new BusinessException("INVALID_REFERENCE", "Référence produit invalide.");
        }
        return trimmed;
    }
}
