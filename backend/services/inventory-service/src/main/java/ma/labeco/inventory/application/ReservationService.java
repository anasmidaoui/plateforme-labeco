package ma.labeco.inventory.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import ma.labeco.common.core.BusinessException;
import ma.labeco.inventory.domain.StockAllocation;
import ma.labeco.inventory.domain.StockAllocation.Shelf;
import ma.labeco.inventory.domain.StockAllocation.Take;
import ma.labeco.inventory.infrastructure.ReservationRepository;
import ma.labeco.inventory.infrastructure.ReservationRepository.OpenReservation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Le stock suit les commandes, appelé par order-service :
 * <ul>
 *   <li>commande passée : la quantité est réservée (« Réservé » dans la console) ;</li>
 *   <li>commande expédiée : elle quitte le stock physique (« En stock ») ;</li>
 *   <li>commande annulée avant expédition : elle redevient disponible.</li>
 * </ul>
 *
 * <p>Chaque opération est rejouable sans effet de bord : order-service peut
 * la renvoyer après une coupure sans réserver ni retirer deux fois.
 */
@Service
public class ReservationService {

    /** Au-delà, c'est presque sûrement une erreur : même borne que la saisie du stock. */
    static final int MAX_QUANTITY = 1_000_000;

    private final ReservationRepository reservations;

    public ReservationService(ReservationRepository reservations) {
        this.reservations = reservations;
    }

    public record StockLine(Long variantId, Integer quantity) {
    }

    /** Tout ou rien : une seule ligne en rupture et rien n'est réservé. */
    @Transactional
    public void reserve(long orderId, List<StockLine> lines) {
        Map<Long, Integer> wanted = merge(lines);
        if (reservations.hasAny(orderId)) {
            return;
        }
        Map<Long, List<Shelf>> shelves = reservations.lockShelves(wanted.keySet());
        Set<Long> onDemand = reservations.onDemand(wanted.keySet());
        Map<Long, List<Take>> plan = new LinkedHashMap<>();
        wanted.forEach((variantId, quantity) -> plan.put(variantId, StockAllocation.forOrder(variantId,
                shelves.getOrDefault(variantId, List.of()), quantity, onDemand.contains(variantId))));
        plan.forEach((variantId, takes) -> takes.forEach(take ->
                reservations.reserve(orderId, variantId, take.warehouseId(), take.quantity())));
    }

    @Transactional
    public void release(long orderId) {
        reservations.lockOpen(orderId).forEach(reservations::release);
    }

    /**
     * Retire du stock toute la commande : le réservé d'abord, puis ce qui
     * manquait à la commande (référence « Sur commande »), pris sur le
     * disponible. Refusé si ce reste n'est pas en stock.
     */
    @Transactional
    public void ship(long orderId, List<StockLine> lines) {
        Map<Long, Integer> wanted = merge(lines);
        if (reservations.shipped(orderId)) {
            return;
        }
        List<OpenReservation> open = reservations.lockOpen(orderId);
        Map<Long, List<Shelf>> shelves = reservations.lockShelves(wanted.keySet());

        Map<Long, List<Take>> extra = new LinkedHashMap<>();
        wanted.forEach((variantId, quantity) -> {
            int reserved = open.stream()
                    .filter(reservation -> reservation.variantId() == variantId)
                    .mapToInt(OpenReservation::quantity)
                    .sum();
            extra.put(variantId, StockAllocation.forShipment(variantId,
                    shelves.getOrDefault(variantId, List.of()), quantity - reserved));
        });

        open.forEach(reservations::ship);
        extra.forEach((variantId, takes) -> takes.forEach(take ->
                reservations.shipUnreserved(orderId, variantId, take.warehouseId(), take.quantity())));
    }

    /** Une même référence sur deux lignes compte pour une seule, quantités additionnées. */
    static Map<Long, Integer> merge(List<StockLine> lines) {
        if (lines == null || lines.isEmpty()) {
            throw new BusinessException("INVALID_REQUEST", "Aucune ligne de stock.");
        }
        Map<Long, Integer> merged = new LinkedHashMap<>();
        for (StockLine line : lines) {
            if (line == null || line.variantId() == null || line.quantity() == null
                    || line.quantity() <= 0 || line.quantity() > MAX_QUANTITY) {
                throw new BusinessException("INVALID_REQUEST", "Ligne de stock invalide.");
            }
            merged.merge(line.variantId(), line.quantity(), Integer::sum);
        }
        return merged;
    }
}
