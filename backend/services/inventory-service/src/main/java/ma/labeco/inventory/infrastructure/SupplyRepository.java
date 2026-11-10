package ma.labeco.inventory.infrastructure;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Délai moyen d'approvisionnement par référence (table variant_supply). */
@Repository
public class SupplyRepository {

    private final JdbcClient db;

    public SupplyRepository(JdbcClient db) {
        this.db = db;
    }

    /** Délai moyen, en jours, des références qui en ont un. */
    public Map<Long, Integer> averageDelays(Collection<Long> variantIds) {
        Map<Long, Integer> delays = new HashMap<>();
        if (variantIds.isEmpty()) {
            return delays;
        }
        db.sql("SELECT variant_id, average_delay_days FROM variant_supply WHERE variant_id = ANY(:ids)")
                .param("ids", variantIds.toArray(Long[]::new))
                .query((rs, n) -> Map.entry(rs.getLong("variant_id"), rs.getInt("average_delay_days")))
                .list()
                .forEach(entry -> delays.put(entry.getKey(), entry.getValue()));
        return delays;
    }

    public Optional<Integer> averageDelay(long variantId) {
        return Optional.ofNullable(averageDelays(List.of(variantId)).get(variantId));
    }

    /** @param days null pour retirer le délai moyen de ces références */
    @Transactional
    public void set(Collection<Long> variantIds, Integer days) {
        for (Long variantId : variantIds) {
            if (days == null) {
                db.sql("DELETE FROM variant_supply WHERE variant_id = :id").param("id", variantId).update();
            } else {
                db.sql("""
                                INSERT INTO variant_supply (variant_id, average_delay_days, updated_at)
                                VALUES (:id, :days, now())
                                ON CONFLICT (variant_id) DO UPDATE
                                SET average_delay_days = EXCLUDED.average_delay_days, updated_at = now()
                                """)
                        .param("id", variantId)
                        .param("days", days)
                        .update();
            }
        }
    }
}
