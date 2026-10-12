package ma.labeco.billing.domain;

import java.util.Arrays;
import java.util.Optional;

/**
 * Etat d'une facture. Les codes sont ceux du type PostgreSQL
 * {@code invoice_status} et du front.
 *
 * <p>« En retard » n'est jamais enregistre : c'est une facture emise dont
 * l'echeance est passee, calculee a la lecture. Enregistre, il faudrait une
 * tache planifiee pour le tenir a jour, et il serait faux entre deux passages.
 */
public enum InvoiceStatus {
    EMISE("emise", "Émise"),
    EN_RETARD("en-retard", "En retard"),
    PAYEE("payee", "Payée"),
    ANNULEE("annulee", "Annulée");

    private final String code;
    private final String label;

    InvoiceStatus(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    public static Optional<InvoiceStatus> fromCode(String code) {
        return Arrays.stream(values()).filter(status -> status.code.equals(code)).findFirst();
    }

    /** Encore due : compte dans l'encours du client. */
    public boolean isOpen() {
        return this == EMISE || this == EN_RETARD;
    }

    /**
     * Une facture ouverte peut etre reglee ou annulee ; une facture reglee ou
     * annulee ne bouge plus. On ne passe jamais « en retard » a la main.
     */
    public boolean canTransitionTo(InvoiceStatus target) {
        return isOpen() && (target == PAYEE || target == ANNULEE);
    }
}
