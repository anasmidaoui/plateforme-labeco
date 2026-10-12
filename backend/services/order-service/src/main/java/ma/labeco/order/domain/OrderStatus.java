package ma.labeco.order.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Cycle de vie d'une commande. Les valeurs {@link #code()} sont celles du type
 * PostgreSQL {@code order_status} et du front (models/commerce.ts).
 *
 * <p>Le parcours nominal est lineaire ; l'annulation reste possible tant que la
 * commande n'est pas livree, comme dans la console d'administration.
 */
public enum OrderStatus {
    EN_ATTENTE("en-attente", "En attente de validation"),
    VALIDEE("validee", "Validée"),
    EN_PREPARATION("en-preparation", "En préparation"),
    EXPEDIEE("expediee", "Expédiée"),
    LIVREE("livree", "Livrée"),
    ANNULEE("annulee", "Annulée");

    private static final List<OrderStatus> FLOW =
            List.of(EN_ATTENTE, VALIDEE, EN_PREPARATION, EXPEDIEE, LIVREE);

    private final String code;
    private final String label;

    OrderStatus(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String code() {
        return code;
    }

    /** Libelle affiche dans les messages d'erreur, identique a celui du front. */
    public String label() {
        return label;
    }

    public static Optional<OrderStatus> fromCode(String code) {
        return Arrays.stream(values()).filter(status -> status.code.equals(code)).findFirst();
    }

    public boolean isFinal() {
        return this == LIVREE || this == ANNULEE;
    }

    /** Seuls sont permis l'etape suivante du parcours et l'annulation. */
    public boolean canTransitionTo(OrderStatus target) {
        if (isFinal()) {
            return false;
        }
        if (target == ANNULEE) {
            return true;
        }
        return FLOW.indexOf(target) == FLOW.indexOf(this) + 1;
    }
}
