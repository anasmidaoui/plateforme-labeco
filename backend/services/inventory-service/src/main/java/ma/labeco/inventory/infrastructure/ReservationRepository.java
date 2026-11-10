package ma.labeco.inventory.infrastructure;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import ma.labeco.inventory.domain.StockAllocation.Shelf;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Réservations des commandes. Toujours appelé dans une transaction : les
 * lignes de stock sont verrouillées avant d'être modifiées, deux commandes
 * simultanées ne peuvent donc pas réserver la même unité.
 */
@Repository
public class ReservationRepository {

    private final JdbcClient db;

    public ReservationRepository(JdbcClient db) {
        this.db = db;
    }

    /** Une réservation encore ouverte d'une commande. */
    public record OpenReservation(long id, long variantId, long warehouseId, int quantity) {
    }

    /**
     * Stock des dépôts actifs pour ces références, verrouillé jusqu'à la fin de
     * la transaction. Toujours dans le même ordre (référence, puis dépôt) :
     * deux transactions ne s'attendent pas l'une l'autre en boucle.
     */
    public Map<Long, List<Shelf>> lockShelves(Collection<Long> variantIds) {
        record Row(long variantId, Shelf shelf) {
        }
        return db.sql("""
                        SELECT s.variant_id, s.warehouse_id, s.qty_on_hand, s.qty_reserved,
                               s.restock_eta IS NOT NULL AS restock_planned
                        FROM stock s
                        JOIN warehouse w ON w.id = s.warehouse_id
                        WHERE s.variant_id = ANY(:ids) AND w.is_active
                        ORDER BY s.variant_id, s.warehouse_id
                        FOR UPDATE OF s
                        """)
                .param("ids", variantIds.toArray(Long[]::new))
                .query((rs, n) -> new Row(rs.getLong("variant_id"), new Shelf(
                        rs.getLong("warehouse_id"),
                        rs.getInt("qty_on_hand"),
                        rs.getInt("qty_reserved"),
                        rs.getBoolean("restock_planned"))))
                .list().stream()
                .collect(Collectors.groupingBy(Row::variantId,
                        Collectors.mapping(Row::shelf, Collectors.toList())));
    }

    /** Références approvisionnées à la demande (délai moyen réglé dans la console). */
    public Set<Long> onDemand(Collection<Long> variantIds) {
        return Set.copyOf(db.sql("SELECT variant_id FROM variant_supply WHERE variant_id = ANY(:ids)")
                .param("ids", variantIds.toArray(Long[]::new))
                .query(Long.class)
                .list());
    }

    /** Vrai si la commande a déjà réservé (ou expédié) quelque chose. */
    public boolean hasAny(long orderId) {
        return db.sql("SELECT EXISTS (SELECT 1 FROM stock_reservation WHERE order_id = :order)")
                .param("order", orderId)
                .query(Boolean.class)
                .single();
    }

    public boolean shipped(long orderId) {
        return db.sql("""
                        SELECT EXISTS (SELECT 1 FROM stock_reservation
                                       WHERE order_id = :order AND outcome = 'shipped')
                        """)
                .param("order", orderId)
                .query(Boolean.class)
                .single();
    }

    public List<OpenReservation> lockOpen(long orderId) {
        return db.sql("""
                        SELECT id, variant_id, warehouse_id, quantity
                        FROM stock_reservation
                        WHERE order_id = :order AND released_at IS NULL
                        ORDER BY id
                        FOR UPDATE
                        """)
                .param("order", orderId)
                .query((rs, n) -> new OpenReservation(
                        rs.getLong("id"),
                        rs.getLong("variant_id"),
                        rs.getLong("warehouse_id"),
                        rs.getInt("quantity")))
                .list();
    }

    /** Bloque la quantité pour la commande : elle n'est plus disponible à la vente. */
    public void reserve(long orderId, long variantId, long warehouseId, int quantity) {
        adjust(variantId, warehouseId, 0, quantity);
        db.sql("""
                        INSERT INTO stock_reservation (order_id, variant_id, warehouse_id, quantity)
                        VALUES (:order, :variant, :warehouse, :qty)
                        """)
                .param("order", orderId)
                .param("variant", variantId)
                .param("warehouse", warehouseId)
                .param("qty", quantity)
                .update();
    }

    /** Annulation : la quantité redevient disponible. */
    public void release(OpenReservation reservation) {
        adjust(reservation.variantId(), reservation.warehouseId(), 0, -reservation.quantity());
        close(reservation.id(), "released");
    }

    /** Expédition : la quantité réservée quitte le stock physique. */
    public void ship(OpenReservation reservation) {
        adjust(reservation.variantId(), reservation.warehouseId(), -reservation.quantity(), -reservation.quantity());
        close(reservation.id(), "shipped");
    }

    /**
     * Expédition de ce qui n'avait pas été réservé (référence « Sur commande »
     * arrivée depuis) : prélevé sur le disponible, et tracé comme une
     * réservation déjà fermée.
     */
    public void shipUnreserved(long orderId, long variantId, long warehouseId, int quantity) {
        adjust(variantId, warehouseId, -quantity, 0);
        db.sql("""
                        INSERT INTO stock_reservation (order_id, variant_id, warehouse_id, quantity,
                                                       released_at, outcome)
                        VALUES (:order, :variant, :warehouse, :qty, now(), 'shipped')
                        """)
                .param("order", orderId)
                .param("variant", variantId)
                .param("warehouse", warehouseId)
                .param("qty", quantity)
                .update();
    }

    private void adjust(long variantId, long warehouseId, int onHandDelta, int reservedDelta) {
        db.sql("""
                        UPDATE stock
                        SET qty_on_hand  = qty_on_hand + :onHand,
                            qty_reserved = qty_reserved + :reserved,
                            updated_at   = now()
                        WHERE variant_id = :variant AND warehouse_id = :warehouse
                        """)
                .param("onHand", onHandDelta)
                .param("reserved", reservedDelta)
                .param("variant", variantId)
                .param("warehouse", warehouseId)
                .update();
    }

    private void close(long reservationId, String outcome) {
        db.sql("UPDATE stock_reservation SET released_at = now(), outcome = :outcome WHERE id = :id")
                .param("outcome", outcome)
                .param("id", reservationId)
                .update();
    }
}
