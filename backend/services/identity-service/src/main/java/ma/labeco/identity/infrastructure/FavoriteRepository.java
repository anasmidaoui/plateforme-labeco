package ma.labeco.identity.infrastructure;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Favoris d'un utilisateur : sa liste personnelle (favorite_list), creee au
 * premier ajout, et ses references (favorite_item). variant_id est
 * l'identifiant de carte produit de catalog-service, sans cle etrangere.
 */
@Repository
public class FavoriteRepository {

    private final JdbcClient db;

    public FavoriteRepository(JdbcClient db) {
        this.db = db;
    }

    /** Les derniers ajouts d'abord. */
    public List<Long> variantIds(long userId) {
        return db.sql("""
                        SELECT i.variant_id
                        FROM favorite_item i
                        JOIN favorite_list l ON l.id = i.list_id
                        WHERE l.user_id = :user
                        GROUP BY i.variant_id
                        ORDER BY max(i.added_at) DESC
                        """)
                .param("user", userId)
                .query(Long.class)
                .list();
    }

    public Optional<Long> personalList(long userId) {
        return db.sql("SELECT id FROM favorite_list WHERE user_id = :user AND NOT is_shared ORDER BY id LIMIT 1")
                .param("user", userId)
                .query(Long.class)
                .optional();
    }

    public long createPersonalList(long organizationId, long userId) {
        return db.sql("""
                        INSERT INTO favorite_list (organization_id, user_id, name, is_shared)
                        VALUES (:org, :user, 'Mes favoris', false)
                        RETURNING id
                        """)
                .param("org", organizationId)
                .param("user", userId)
                .query(Long.class)
                .single();
    }

    public int count(long listId) {
        return db.sql("SELECT count(*) FROM favorite_item WHERE list_id = :list")
                .param("list", listId)
                .query(Integer.class)
                .single();
    }

    /** Deja present : rien ne change, l'ajout reste idempotent. */
    public void add(long listId, long variantId) {
        db.sql("""
                        INSERT INTO favorite_item (list_id, variant_id) VALUES (:list, :variant)
                        ON CONFLICT (list_id, variant_id) DO NOTHING
                        """)
                .param("list", listId)
                .param("variant", variantId)
                .update();
    }

    public void remove(long userId, long variantId) {
        db.sql("""
                        DELETE FROM favorite_item i
                        USING favorite_list l
                        WHERE l.id = i.list_id AND l.user_id = :user AND i.variant_id = :variant
                        """)
                .param("user", userId)
                .param("variant", variantId)
                .update();
    }
}
