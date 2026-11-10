package ma.labeco.catalog.review;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import ma.labeco.catalog.review.ReviewDtos.ModeratedReview;
import ma.labeco.catalog.review.ReviewDtos.OwnReview;
import ma.labeco.catalog.review.ReviewDtos.PublicReview;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Avis des laboratoires (table review) et note des produits qui en découle. */
@Repository
public class ReviewRepository {

    /** Date affichée au Maroc, pas en UTC : un avis écrit le soir ne change pas de jour. */
    private static final ZoneId MOROCCO = ZoneId.of("Africa/Casablanca");

    private final JdbcClient db;

    public ReviewRepository(JdbcClient db) {
        this.db = db;
    }

    /** Produit noté et ses références : ce que les commandes ont pu contenir. */
    public record ReviewedProduct(long id, List<String> refs) {
    }

    public record NewReview(long productId, Long organizationId, UUID authorId, String authorLabel,
                            int rating, String title, String body) {
    }

    public Optional<ReviewedProduct> product(String slug) {
        return db.sql("SELECT id FROM product WHERE slug = :slug")
                .param("slug", slug)
                .query(Long.class)
                .optional()
                .map(id -> new ReviewedProduct(id, db.sql("SELECT ref FROM variant WHERE product_id = :id ORDER BY ref")
                        .param("id", id)
                        .query(String.class)
                        .list()));
    }

    public List<PublicReview> published(long productId, int limit) {
        return db.sql("""
                        SELECT id, rating, title, body, author_label, updated_at
                        FROM review
                        WHERE product_id = :product AND status = 'published'
                        ORDER BY updated_at DESC, id DESC
                        LIMIT :limit
                        """)
                .param("product", productId)
                .param("limit", limit)
                .query((rs, n) -> new PublicReview(
                        rs.getLong("id"),
                        rs.getInt("rating"),
                        rs.getString("title"),
                        rs.getString("body"),
                        rs.getString("author_label"),
                        instant(rs, "updated_at").atZone(MOROCCO).toLocalDate()))
                .list();
    }

    public Optional<OwnReview> own(long productId, UUID authorId) {
        return db.sql("""
                        SELECT rating, title, body, status, updated_at
                        FROM review
                        WHERE product_id = :product AND author_id = :author
                        """)
                .param("product", productId)
                .param("author", authorId)
                .query((rs, n) -> new OwnReview(
                        rs.getInt("rating"),
                        rs.getString("title"),
                        rs.getString("body"),
                        rs.getString("status"),
                        instant(rs, "updated_at")))
                .optional();
    }

    /**
     * Crée l'avis, ou remplace celui que ce compte avait déjà écrit. Dans les
     * deux cas il repasse en attente de validation : un texte modifié doit être
     * relu. S'il était publié, la note du produit est recalculée sans lui.
     */
    @Transactional
    public void save(NewReview review) {
        db.sql("""
                        INSERT INTO review (product_id, organization_id, author_id, author_label,
                                            rating, title, body, status, updated_at, moderated_at)
                        VALUES (:product, :org, :author, :label, :rating, :title, :body, 'pending', now(), NULL)
                        ON CONFLICT (product_id, author_id) DO UPDATE SET
                          organization_id = EXCLUDED.organization_id,
                          author_label    = EXCLUDED.author_label,
                          rating          = EXCLUDED.rating,
                          title           = EXCLUDED.title,
                          body            = EXCLUDED.body,
                          status          = 'pending',
                          updated_at      = now(),
                          moderated_at    = NULL
                        """)
                .param("product", review.productId())
                .param("org", review.organizationId())
                .param("author", review.authorId())
                .param("label", review.authorLabel())
                .param("rating", review.rating())
                .param("title", review.title())
                .param("body", review.body())
                .update();
        refreshRating(review.productId());
    }

    /** @param status null pour tous les avis ; les avis en attente d'abord */
    public List<ModeratedReview> forModeration(String status, int limit) {
        String where = status == null ? "" : "WHERE r.status = :status ";
        JdbcClient.StatementSpec sql = db.sql("""
                        SELECT r.id, r.status, r.rating, r.title, r.body, r.author_label,
                               r.created_at, r.updated_at, r.moderated_at, p.slug, p.name
                        FROM review r
                        JOIN product p ON p.id = r.product_id
                        """ + where + """
                        ORDER BY (r.status = 'pending') DESC, r.updated_at DESC, r.id DESC
                        LIMIT :limit
                        """)
                .param("limit", limit);
        if (status != null) {
            sql = sql.param("status", status);
        }
        return sql.query((rs, n) -> moderated(rs)).list();
    }

    public Optional<ModeratedReview> moderated(long id) {
        return db.sql("""
                        SELECT r.id, r.status, r.rating, r.title, r.body, r.author_label,
                               r.created_at, r.updated_at, r.moderated_at, p.slug, p.name
                        FROM review r
                        JOIN product p ON p.id = r.product_id
                        WHERE r.id = :id
                        """)
                .param("id", id)
                .query((rs, n) -> moderated(rs))
                .optional();
    }

    /** Publie ou refuse l'avis, puis recalcule la note du produit. Faux si l'avis n'existe pas. */
    @Transactional
    public boolean moderate(long id, String status) {
        Optional<Long> productId = db.sql("""
                        UPDATE review SET status = :status, moderated_at = now()
                        WHERE id = :id
                        RETURNING product_id
                        """)
                .param("status", status)
                .param("id", id)
                .query(Long.class)
                .optional();
        productId.ifPresent(this::refreshRating);
        return productId.isPresent();
    }

    /** Avis qui attendent une décision de l'administration (mesure de supervision). */
    public long pendingCount() {
        return db.sql("SELECT count(*) FROM review WHERE status = 'pending'").query(Long.class).single();
    }

    /** Moyenne (au dixième) et nombre des avis publiés, recopiés sur le produit. */
    void refreshRating(long productId) {
        db.sql("""
                        UPDATE product p
                        SET rating = COALESCE(s.rating, 0),
                            review_count = s.n
                        FROM (SELECT round(avg(rating), 1) AS rating, count(*) AS n
                              FROM review
                              WHERE product_id = :product AND status = 'published') s
                        WHERE p.id = :product
                        """)
                .param("product", productId)
                .update();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static ModeratedReview moderated(ResultSet rs) throws SQLException {
        return new ModeratedReview(
                rs.getLong("id"),
                rs.getString("status"),
                rs.getInt("rating"),
                rs.getString("title"),
                rs.getString("body"),
                rs.getString("author_label"),
                rs.getString("slug"),
                rs.getString("name"),
                instant(rs, "created_at"),
                instant(rs, "updated_at"),
                instant(rs, "moderated_at"));
    }
}
