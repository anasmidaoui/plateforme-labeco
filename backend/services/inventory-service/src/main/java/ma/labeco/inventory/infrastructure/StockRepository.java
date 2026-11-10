package ma.labeco.inventory.infrastructure;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Lecture de la disponibilite, tous entrepots confondus. */
@Repository
public class StockRepository {

    private final JdbcClient db;

    public StockRepository(JdbcClient db) {
        this.db = db;
    }

    /**
     * Disponibilite agregee des variantes demandees.
     *
     * <p>Le statut est derive ici et non stocke : une colonne de statut se
     * desynchronise du jour ou une reservation bouge sans passer par le code
     * qui la met a jour.
     */
    /**
     * Dépôts qui comptent pour la fiche produit : ceux qui ont du stock
     * disponible ou un réapprovisionnement daté, le mieux fourni d'abord.
     */
    public List<Map<String, Object>> byWarehouse(List<Long> variantIds) {
        return db.sql("""
                SELECT s.variant_id, w.code, w.name, w.city,
                       GREATEST(s.qty_available, 0) AS qty_available,
                       s.lead_time_label AS lead_time,
                       s.restock_eta
                FROM stock s
                JOIN warehouse w ON w.id = s.warehouse_id
                WHERE s.variant_id = ANY(:ids) AND w.is_active
                  AND (s.qty_available > 0 OR s.restock_eta IS NOT NULL)
                ORDER BY s.variant_id, s.qty_available DESC, w.city
                """).param("ids", variantIds.toArray(Long[]::new)).query().listOfRows();
    }

    public List<Map<String, Object>> availability(List<Long> variantIds) {
        return db.sql("""
                SELECT s.variant_id,
                       SUM(s.qty_available)::int        AS qty_available,
                       MIN(s.lead_time_label)           AS lead_time,
                       MAX(s.low_stock_threshold)       AS threshold,
                       bool_or(s.restock_eta IS NOT NULL) AS has_eta
                FROM stock s
                WHERE s.variant_id = ANY(:ids)
                GROUP BY s.variant_id
                """).param("ids", variantIds.toArray(Long[]::new)).query().listOfRows();
    }
}
