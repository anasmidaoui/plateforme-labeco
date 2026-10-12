package ma.labeco.pricing.infrastructure;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Saisie des prix. Un prix n'est jamais ecrase : l'ancien est clos (valid_to)
 * et le nouveau ouvert, ce qui garde l'historique des tarifs. L'index unique
 * price_current_idx garantit qu'il n'y a jamais deux prix courants.
 */
@Repository
public class PriceAdminRepository {

    private final JdbcClient db;

    public PriceAdminRepository(JdbcClient db) {
        this.db = db;
    }

    public Optional<BigDecimal> currentPrice(long variantId) {
        return db.sql("""
                        SELECT pr.amount_ht
                        FROM price pr
                        JOIN price_list pl ON pl.id = pr.price_list_id
                        WHERE pl.is_default AND pr.valid_to IS NULL AND pr.variant_id = :variant
                        """)
                .param("variant", variantId)
                .query(BigDecimal.class)
                .optional();
    }

    /** Clot le prix courant de la liste par defaut et ouvre le nouveau, dans la meme transaction. */
    public void replaceCurrentPrice(long variantId, BigDecimal amountHt) {
        db.sql("""
                        UPDATE price SET valid_to = now()
                        WHERE variant_id = :variant AND valid_to IS NULL
                          AND price_list_id = (SELECT id FROM price_list WHERE is_default)
                        """)
                .param("variant", variantId)
                .update();
        db.sql("""
                        INSERT INTO price (price_list_id, variant_id, amount_ht, valid_from)
                        SELECT id, :variant, :amount, now() FROM price_list WHERE is_default
                        """)
                .param("variant", variantId)
                .param("amount", amountHt)
                .update();
    }

    public record PriceChange(BigDecimal amountHt, OffsetDateTime validFrom, OffsetDateTime validTo) {
    }

    public List<PriceChange> history(long variantId) {
        return db.sql("""
                        SELECT pr.amount_ht, pr.valid_from, pr.valid_to
                        FROM price pr
                        JOIN price_list pl ON pl.id = pr.price_list_id
                        WHERE pl.is_default AND pr.variant_id = :variant
                        ORDER BY pr.valid_from DESC
                        LIMIT 20
                        """)
                .param("variant", variantId)
                .query((rs, n) -> new PriceChange(
                        rs.getBigDecimal("amount_ht"),
                        rs.getObject("valid_from", OffsetDateTime.class),
                        rs.getObject("valid_to", OffsetDateTime.class)))
                .list();
    }
}
