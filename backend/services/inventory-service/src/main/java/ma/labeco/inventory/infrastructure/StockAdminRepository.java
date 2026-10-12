package ma.labeco.inventory.infrastructure;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Stock par entrepot, tel que saisi par la console d'administration. */
@Repository
public class StockAdminRepository {

    private final JdbcClient db;

    public StockAdminRepository(JdbcClient db) {
        this.db = db;
    }

    /** Ligne de stock d'un entrepot ; un entrepot sans ligne vaut zero. */
    public record WarehouseStock(String code, String name, String city, int qtyOnHand, int qtyReserved,
                                 int lowStockThreshold, String leadTime, LocalDate restockEta) {
    }

    public List<WarehouseStock> stock(long variantId) {
        return db.sql("""
                        SELECT w.code, w.name, w.city,
                               COALESCE(s.qty_on_hand, 0)         AS qty_on_hand,
                               COALESCE(s.qty_reserved, 0)        AS qty_reserved,
                               COALESCE(s.low_stock_threshold, 5) AS low_stock_threshold,
                               COALESCE(s.lead_time_label, '48h') AS lead_time,
                               s.restock_eta
                        FROM warehouse w
                        LEFT JOIN stock s ON s.warehouse_id = w.id AND s.variant_id = :variant
                        WHERE w.is_active
                        ORDER BY w.id
                        """)
                .param("variant", variantId)
                .query((rs, n) -> new WarehouseStock(
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("city"),
                        rs.getInt("qty_on_hand"),
                        rs.getInt("qty_reserved"),
                        rs.getInt("low_stock_threshold"),
                        rs.getString("lead_time"),
                        rs.getObject("restock_eta", LocalDate.class)))
                .list();
    }

    /** Quantite reservee, verrouillee jusqu'a la fin de la transaction. */
    public Optional<Integer> lockReserved(long variantId, String warehouseCode) {
        return db.sql("""
                        SELECT COALESCE(
                          (SELECT s.qty_reserved FROM stock s
                           WHERE s.variant_id = :variant AND s.warehouse_id = w.id FOR UPDATE), 0)
                        FROM warehouse w
                        WHERE w.code = :code AND w.is_active
                        """)
                .param("variant", variantId)
                .param("code", warehouseCode)
                .query(Integer.class)
                .optional();
    }

    public void upsert(long variantId, String warehouseCode, int qtyOnHand, int threshold, String leadTime,
                       LocalDate restockEta) {
        Map<String, Object> params = new HashMap<>();
        params.put("variant", variantId);
        params.put("code", warehouseCode);
        params.put("qty", qtyOnHand);
        params.put("threshold", threshold);
        params.put("lead", leadTime);
        params.put("eta", restockEta);
        db.sql("""
                        INSERT INTO stock (variant_id, warehouse_id, qty_on_hand, low_stock_threshold,
                                           lead_time_label, restock_eta, updated_at)
                        SELECT :variant, w.id, :qty, :threshold, :lead, CAST(:eta AS date), now()
                        FROM warehouse w WHERE w.code = :code
                        ON CONFLICT (variant_id, warehouse_id) DO UPDATE
                        SET qty_on_hand = EXCLUDED.qty_on_hand,
                            low_stock_threshold = EXCLUDED.low_stock_threshold,
                            lead_time_label = EXCLUDED.lead_time_label,
                            restock_eta = EXCLUDED.restock_eta,
                            updated_at = now()
                        """)
                .params(params)
                .update();
    }
}
