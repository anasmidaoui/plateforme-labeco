package ma.labeco.inventory.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Répartition d'une quantité commandée entre les dépôts d'une référence.
 *
 * <p>Le dépôt le mieux fourni d'abord : une commande part d'un seul dépôt
 * chaque fois que c'est possible.
 */
public final class StockAllocation {

    private StockAllocation() {
    }

    /** Stock d'une référence dans un dépôt, verrouillé pour la transaction. */
    public record Shelf(long warehouseId, int onHand, int reserved, boolean restockPlanned) {

        public int available() {
            return Math.max(onHand - reserved, 0);
        }
    }

    /** Quantité prélevée dans un dépôt. */
    public record Take(long warehouseId, int quantity) {
    }

    /**
     * Réservation à la commande. Ce qui manque n'est accepté que si un
     * réapprovisionnement est prévu : la référence est alors « Sur commande »
     * en boutique, vendable sans stock. Sinon elle est « Rupture » et la
     * commande est refusée.
     *
     * @return ce qui est réservé, au plus {@code quantity}
     */
    public static List<Take> forOrder(long variantId, List<Shelf> shelves, int quantity) {
        return forOrder(variantId, shelves, quantity, false);
    }

    /**
     * @param onDemand la référence a un délai moyen : LabEco l'approvisionne à
     *     la demande, elle se commande comme une référence « Sur commande »
     */
    public static List<Take> forOrder(long variantId, List<Shelf> shelves, int quantity, boolean onDemand) {
        List<Take> takes = take(shelves, quantity);
        int available = total(takes);
        if (available < quantity && !onDemand && shelves.stream().noneMatch(Shelf::restockPlanned)) {
            throw new InsufficientStock(variantId, available, quantity);
        }
        return takes;
    }

    /**
     * Ce qui n'avait pas été réservé à la commande (référence « Sur commande »)
     * doit être en stock pour partir : on n'expédie pas ce qu'on n'a pas.
     *
     * @param missing quantité commandée moins ce qui est déjà réservé
     */
    public static List<Take> forShipment(long variantId, List<Shelf> shelves, int missing) {
        if (missing <= 0) {
            return List.of();
        }
        List<Take> takes = take(shelves, missing);
        int available = total(takes);
        if (available < missing) {
            throw new InsufficientStock(variantId, available, missing);
        }
        return takes;
    }

    static List<Take> take(List<Shelf> shelves, int quantity) {
        List<Shelf> stocked = shelves.stream()
                .filter(shelf -> shelf.available() > 0)
                .sorted(Comparator.comparingInt(Shelf::available).reversed()
                        .thenComparingLong(Shelf::warehouseId))
                .toList();
        List<Take> takes = new ArrayList<>();
        int left = quantity;
        for (Shelf shelf : stocked) {
            if (left == 0) {
                break;
            }
            int quantityHere = Math.min(left, shelf.available());
            takes.add(new Take(shelf.warehouseId(), quantityHere));
            left -= quantityHere;
        }
        return takes;
    }

    static int total(List<Take> takes) {
        return takes.stream().mapToInt(Take::quantity).sum();
    }
}
