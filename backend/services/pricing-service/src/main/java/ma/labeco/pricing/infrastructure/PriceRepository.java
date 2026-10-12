package ma.labeco.pricing.infrastructure;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Lecture des tarifs courants et du bareme applicable. */
@Repository
public class PriceRepository {

    private final JdbcClient db;

    public PriceRepository(JdbcClient db) {
        this.db = db;
    }

    /**
     * Prix courants des variantes demandees, dans la liste tarifaire par defaut.
     * Une seule requete quel que soit le nombre de variantes.
     */
    public List<Map<String, Object>> currentPrices(List<Long> variantIds) {
        return db.sql("""
                SELECT pr.variant_id, pr.amount_ht
                FROM price pr
                JOIN price_list pl ON pl.id = pr.price_list_id
                WHERE pr.valid_to IS NULL
                  AND pl.is_default
                  AND pr.variant_id = ANY(:ids)
                """).param("ids", variantIds.toArray(Long[]::new)).query().listOfRows();
    }

    /** Paliers du bareme par defaut, communs a toutes les variantes. */
    public List<Map<String, Object>> defaultTiers() {
        return db.sql("""
                SELECT t.min_qty, t.discount_pct
                FROM discount_scale_tier t
                JOIN discount_scale s ON s.id = t.scale_id
                WHERE s.is_default
                ORDER BY t.min_qty
                """).query().listOfRows();
    }

    public static BigDecimal decimal(Object v) {
        return v instanceof BigDecimal b ? b
                : v instanceof Number n ? BigDecimal.valueOf(n.doubleValue()) : null;
    }
}
