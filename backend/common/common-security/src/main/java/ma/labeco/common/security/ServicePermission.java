package ma.labeco.common.security;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Permission d'un microservice sur un autre, au format « ressource:action ».
 *
 * <p>La matrice d'autorisation interservices tient ici, en un seul endroit,
 * comme le format des jetons dans {@link JwtKeys} : identity-service n'accorde
 * une permission qu'aux appelants listés, et le service destinataire ne
 * l'accepte que d'eux. Les deux côtés lisent la même table et ne peuvent pas
 * diverger. Ajouter une permission, c'est ajouter une constante à {@link #ALL}.
 *
 * @param name     valeur inscrite dans le claim scope du jeton, ex. « pricing:read »
 * @param audience service qui détient la ressource : l'audience (aud) du jeton
 * @param callers  services autorisés à obtenir puis présenter cette permission
 */
public record ServicePermission(String name, String audience, Set<String> callers) {

    /** « ressource:action », en minuscules : ni espace (séparateur du claim scope) ni joker. */
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9-]*:[a-z][a-z0-9-]*");

    /** Tarifs de référence : pages du catalogue, fiche produit, synchronisation des offres. */
    public static final ServicePermission PRICING_READ =
            new ServicePermission("pricing:read", ServiceNames.PRICING, Set.of(ServiceNames.CATALOG));

    /** Disponibilités et détail par dépôt. */
    public static final ServicePermission INVENTORY_READ =
            new ServicePermission("inventory:read", ServiceNames.INVENTORY, Set.of(ServiceNames.CATALOG));

    /**
     * Réservation, libération et sortie du stock d'une commande
     * (/api/inventory/internal/**) : order-service seul.
     */
    public static final ServicePermission INVENTORY_RESERVE =
            new ServicePermission("inventory:reserve", ServiceNames.INVENTORY, Set.of(ServiceNames.ORDER));

    /** Toutes les permissions : une permission absente de cette liste n'est jamais accordée. */
    public static final List<ServicePermission> ALL = List.of(PRICING_READ, INVENTORY_READ, INVENTORY_RESERVE);

    public ServicePermission {
        if (!isValidName(name)) {
            throw new IllegalArgumentException("Permission invalide : ressource:action attendu, ex. pricing:read.");
        }
        if (audience == null || audience.isBlank()) {
            throw new IllegalArgumentException("La permission " + name + " doit nommer le service qui la detient.");
        }
        if (callers == null || callers.isEmpty() || callers.stream().anyMatch(c -> c == null || c.isBlank())) {
            throw new IllegalArgumentException("La permission " + name + " doit nommer ses appelants autorises.");
        }
        callers = Set.copyOf(callers);
    }

    public static boolean isValidName(String name) {
        return name != null && NAME.matcher(name).matches();
    }

    /** La permission de ce nom, si elle existe. */
    public static Optional<ServicePermission> named(String name) {
        return ALL.stream().filter(permission -> permission.name().equals(name)).findFirst();
    }

    /** Ce qu'identity-service peut accorder à ce service ; rien pour un service inconnu. */
    public static List<ServicePermission> grantedTo(String caller) {
        return ALL.stream().filter(permission -> permission.isGrantedTo(caller)).toList();
    }

    public boolean isGrantedTo(String caller) {
        return caller != null && callers.contains(caller);
    }
}
