package ma.labeco.inventory.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Historique du stock d'une référence : saisies de la console (stock_event)
 * et mouvements des commandes (stock_reservation), réunis et datés.
 */
@Repository
public class StockHistoryRepository {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<List<FieldChange>> CHANGES = new TypeReference<>() {
    };
    private static final int LIMIT = 300;

    /** Un champ modifié, valeurs lisibles ; null quand il était (ou devient) vide. */
    public record FieldChange(String field, String before, String after) {
    }

    /**
     * Un événement de stock.
     *
     * @param kind     adjustment (saisie d'un dépôt), average_delay (délai moyen du produit),
     *                 reserved, shipped ou released (commandes)
     * @param actor    e-mail de l'administrateur pour une saisie ; null pour une commande
     * @param orderId  commande à l'origine d'un mouvement ; null pour une saisie
     * @param quantity quantité réservée, expédiée ou rendue
     */
    public record StockEvent(String kind, Instant at, String actor, Long variantId, String warehouse,
                             List<FieldChange> changes, Long orderId, Integer quantity) {
    }

    private final JdbcClient db;

    public StockHistoryRepository(JdbcClient db) {
        this.db = db;
    }

    public void record(long variantId, String warehouseCode, String kind, String actor, List<FieldChange> changes) {
        String json;
        try {
            json = JSON.writeValueAsString(changes == null ? List.of() : changes);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        db.sql("""
                        INSERT INTO stock_event (variant_id, warehouse_code, kind, actor, changes)
                        VALUES (:variant, :warehouse, :kind, :actor, CAST(:changes AS jsonb))
                        """)
                .param("variant", variantId)
                .param("warehouse", warehouseCode)
                .param("kind", kind)
                .param("actor", actor)
                .param("changes", json)
                .update();
    }

    /** Tout l'historique d'une référence, le plus récent d'abord. */
    public List<StockEvent> forVariant(long variantId) {
        List<StockEvent> events = new ArrayList<>(db.sql("""
                        SELECT e.kind, e.at, e.actor, e.variant_id, e.changes::text AS changes,
                               COALESCE(w.name, e.warehouse_code) AS warehouse
                        FROM stock_event e
                        LEFT JOIN warehouse w ON w.code = e.warehouse_code
                        WHERE e.variant_id = :variant
                        ORDER BY e.at DESC, e.id DESC
                        LIMIT :limit
                        """)
                .param("variant", variantId)
                .param("limit", LIMIT)
                .query((rs, n) -> new StockEvent(rs.getString("kind"), instant(rs, "at"), rs.getString("actor"),
                        rs.getLong("variant_id"), rs.getString("warehouse"), readChanges(rs.getString("changes")),
                        null, null))
                .list());
        events.addAll(movements("r.variant_id = :key", variantId));
        return newestFirst(events);
    }

    /** Mouvements de stock d'une commande : réservé, expédié, rendu. */
    public List<StockEvent> forOrder(long orderId) {
        return newestFirst(movements("r.order_id = :key", orderId));
    }

    /**
     * Une réservation raconte jusqu'à deux événements : réservée à la commande,
     * puis expédiée ou rendue. Une ligne « expédiée sans réservation » (référence
     * arrivée après la commande) est créée et fermée au même instant : elle n'en
     * raconte qu'un.
     */
    private List<StockEvent> movements(String where, long key) {
        List<StockEvent> events = new ArrayList<>();
        db.sql("""
                        SELECT r.order_id, r.variant_id, r.quantity, r.created_at, r.released_at, r.outcome,
                               w.name AS warehouse
                        FROM stock_reservation r
                        JOIN warehouse w ON w.id = r.warehouse_id
                        WHERE %s
                        ORDER BY r.created_at DESC, r.id DESC
                        LIMIT :limit
                        """.formatted(where))
                .param("key", key)
                .param("limit", LIMIT)
                .query((RowCallbackHandler) rs -> {
                    Long orderId = rs.getObject("order_id", Long.class);
                    long variantId = rs.getLong("variant_id");
                    int quantity = rs.getInt("quantity");
                    String warehouse = rs.getString("warehouse");
                    Instant created = instant(rs, "created_at");
                    Instant closed = instant(rs, "released_at");
                    String outcome = rs.getString("outcome");
                    boolean shippedWithoutReservation = "shipped".equals(outcome) && created.equals(closed);
                    if (!shippedWithoutReservation) {
                        events.add(new StockEvent("reserved", created, null, variantId, warehouse, List.of(),
                                orderId, quantity));
                    }
                    if (outcome != null && closed != null) {
                        events.add(new StockEvent(outcome, closed, null, variantId, warehouse, List.of(),
                                orderId, quantity));
                    }
                });
        return events;
    }

    private static List<StockEvent> newestFirst(List<StockEvent> events) {
        events.sort(Comparator.comparing(StockEvent::at).reversed());
        return events.size() > LIMIT ? new ArrayList<>(events.subList(0, LIMIT)) : events;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static List<FieldChange> readChanges(String json) {
        try {
            return json == null ? List.of() : JSON.readValue(json, CHANGES);
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }
}
