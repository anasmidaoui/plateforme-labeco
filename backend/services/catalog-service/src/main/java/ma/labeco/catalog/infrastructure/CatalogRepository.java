package ma.labeco.catalog.infrastructure;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import ma.labeco.catalog.application.SearchText;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Accès en lecture au catalogue.
 *
 * <p>SQL direct plutôt que JPA : ce service est massivement en lecture, ses
 * réponses sont des projections et non des agrégats à modifier. Mapper
 * quinze tables en entités pour n'en lire que des colonnes coûterait plus
 * qu'il ne rapporte.
 */
@Repository
public class CatalogRepository {

    private final JdbcClient db;

    public CatalogRepository(JdbcClient db) {
        this.db = db;
    }

    /** Colonnes d'une carte produit : la famille et son conditionnement par défaut. */
    private static final String CARD_COLUMNS = """
            p.id            AS product_id,
            p.slug          AS slug,
            p.name          AS name,
            p.short_name    AS short_name,
            COALESCE(b.name, '') AS brand,
            COALESCE(par.slug, c.slug) AS category_slug,
            c.name          AS category_name,
            p.cas           AS cas,
            p.formula       AS formula,
            p.rating        AS rating,
            p.review_count  AS review_count,
            m.storage_key   AS image,
            COALESCE(m.alt, p.name) AS image_alt,
            p.is_new        AS is_new,
            p.is_promo      AS is_promo,
            v.id            AS variant_id,
            v.ref           AS ref,
            v.packaging     AS packaging,
            v.unit          AS unit,
            (SELECT count(*) FROM variant v2
              WHERE v2.product_id = p.id AND v2.is_active) AS variant_count
            """;

    /**
     * Le LATERAL retient le conditionnement de plus petite position : c'est
     * celui que VWR présente en premier, donc le format de référence.
     */
    private static final String CARD_FROM = """
            FROM product p
            JOIN LATERAL (
              SELECT v.* FROM variant v
              WHERE v.product_id = p.id AND v.is_active
              ORDER BY v.position, v.id LIMIT 1
            ) v ON true
            JOIN category c     ON c.id = p.category_id
            LEFT JOIN category par ON par.id = c.parent_id
            LEFT JOIN brand b   ON b.id = p.brand_id
            LEFT JOIN media m   ON m.id = p.primary_media_id
            LEFT JOIN variant_offer vo ON vo.variant_id = v.id
            WHERE p.is_active
            """;

    /**
     * Paliers de pertinence, identiques a ceux du front (product-match.ts) :
     * reference ou CAS exacts, puis contenus, puis nom qui commence par la
     * saisie, nom qui la contient, marque, et enfin tout autre champ.
     */
    private static final String RELEVANCE_TIER = """
            CASE
              WHEN p.cas = :raw OR EXISTS (SELECT 1 FROM variant vx
                   WHERE vx.product_id = p.id AND vx.is_active AND lower(vx.ref) = lower(:raw)) THEN 100
              WHEN p.cas ILIKE :like OR EXISTS (SELECT 1 FROM variant vx
                   WHERE vx.product_id = p.id AND vx.is_active AND vx.ref ILIKE :like)         THEN 80
              WHEN unaccent(lower(p.name)) LIKE :namePrefix                                    THEN 60
              WHEN unaccent(lower(p.name)) LIKE :nameLike                                      THEN 40
              WHEN unaccent(lower(COALESCE(b.name, ''))) LIKE :nameLike                        THEN 20
              ELSE 10
            END""";

    /**
     * Disponible immediatement : en stock ou stock limite. « Sur commande »
     * n'en fait pas partie — c'est le cas de 89 % du catalogue, et le filtre
     * « Stock immediat » ne retirait alors rien.
     */
    private static final String AVAILABLE_NOW =
            "COALESCE(vo.stock_status, 'out-of-stock') IN ('in-stock', 'low-stock')";

    /** A pertinence egale, un produit disponible passe devant les autres. */
    private static final String UNAVAILABLE_LAST = "(NOT " + AVAILABLE_NOW + ")";

    /** Critères de filtrage du catalogue et de la recherche. */
    public record Criteria(String query, String categorySlug, List<String> brands,
                           boolean stockOnly, String sort, int page, int size) {
    }

    private record Filter(String sql, Map<String, Object> params) {
    }

    private Filter buildFilter(Criteria c) {
        StringBuilder sql = new StringBuilder();
        Map<String, Object> p = new java.util.HashMap<>();

        if (c.query() != null && !c.query().isBlank()) {
            queryParams(c.query(), p);
            // Deux chemins : plein texte pondéré PAR PRÉFIXE (« nitr » trouve
            // « nitrile » pendant la frappe), ou correspondance sur la
            // référence et le CAS — un acheteur en saisit souvent un bout.
            sql.append("""
                     AND ((:prefix <> '' AND p.search_vector @@ to_tsquery('fr_unaccent', :prefix))
                          OR p.cas ILIKE :like
                          OR EXISTS (SELECT 1 FROM variant vq
                                     WHERE vq.product_id = p.id AND vq.is_active AND vq.ref ILIKE :like))
                    """);
        }
        if (c.stockOnly()) {
            sql.append(" AND ").append(AVAILABLE_NOW);
        }
        if (c.categorySlug() != null && !c.categorySlug().isBlank()) {
            // Une rubrique doit ramener tout ce qu'elle contient : on filtre sur
            // le chemin matérialisé, pas sur l'égalité stricte.
            sql.append(" AND (c.slug = :cat OR c.path LIKE (SELECT path || '.%' FROM category WHERE slug = :cat))");
            p.put("cat", c.categorySlug());
        }
        if (c.brands() != null && !c.brands().isEmpty()) {
            sql.append(" AND b.slug = ANY(:brands)");
            p.put("brands", c.brands().toArray(String[]::new));
        }
        return new Filter(sql.toString(), p);
    }

    /** Paramètres communs au filtre et au classement d'une recherche texte. */
    private static void queryParams(String query, Map<String, Object> p) {
        String raw = query.trim();
        String folded = SearchText.escapeLike(SearchText.normalize(raw));
        String prefix = SearchText.prefixQuery(raw);
        p.put("raw", raw);
        p.put("prefix", prefix);
        // ts_rank exige une requête valide même quand la saisie n'a aucun mot.
        p.put("rankQuery", prefix.isEmpty() ? "x" : prefix);
        p.put("like", "%" + SearchText.escapeLike(raw) + "%");
        p.put("namePrefix", folded + "%");
        p.put("nameLike", "%" + folded + "%");
    }

    private String orderBy(String sort, boolean hasQuery) {
        return switch (sort == null ? "" : sort) {
            case "prix-croissant"   -> "vo.price_ht ASC NULLS LAST, p.id";
            case "prix-decroissant" -> "vo.price_ht DESC NULLS LAST, p.id";
            case "nouveautes"       -> "p.is_new DESC, p.created_at DESC, p.id";
            case "notes"            -> "p.rating DESC, p.review_count DESC, p.id";
            case "alpha"            -> "p.name, p.id";
            default -> hasQuery
                    ? RELEVANCE_TIER + " DESC, " + UNAVAILABLE_LAST + ", "
                      + "ts_rank(p.search_vector, to_tsquery('fr_unaccent', :rankQuery)) DESC, "
                      + "p.rating DESC, p.id"
                    : UNAVAILABLE_LAST + ", p.rating DESC, p.id";
        };
    }

    public List<Map<String, Object>> findCards(Criteria c) {
        Filter f = buildFilter(c);
        boolean hasQuery = f.params().containsKey("raw");
        String sql = "SELECT " + CARD_COLUMNS + CARD_FROM + f.sql()
                + " ORDER BY " + orderBy(c.sort(), hasQuery)
                + " LIMIT :size OFFSET :offset";

        var spec = db.sql(sql).param("size", c.size()).param("offset", (long) c.page() * c.size());
        f.params().forEach(spec::param);
        return spec.query().listOfRows();
    }

    public long countCards(Criteria c) {
        Filter f = buildFilter(c);
        String sql = "SELECT count(*) " + CARD_FROM + f.sql();
        var spec = db.sql(sql);
        f.params().forEach(spec::param);
        return spec.query(Long.class).single();
    }

    /**
     * Suggestions de la barre de recherche : colonnes d'affichage seulement,
     * sans prix ni stock — elles ne coûtent donc aucun appel à pricing-service
     * ni à inventory-service, et répondent pendant la frappe.
     */
    public List<Map<String, Object>> findSuggestions(String query, int limit) {
        Filter f = buildFilter(new Criteria(query, null, null, false, null, 0, limit));
        String sql = """
                SELECT p.slug, p.name, p.short_name, v.ref, p.cas, m.storage_key AS image,
                       COALESCE(m.alt, p.name) AS image_alt
                """ + CARD_FROM + f.sql()
                + " ORDER BY " + orderBy(null, true) + " LIMIT :limit";
        var spec = db.sql(sql).param("limit", limit);
        f.params().forEach(spec::param);
        return spec.query().listOfRows();
    }

    /** Variante par défaut de chaque produit actif : celle que montre la carte. */
    public List<Long> defaultVariantIds() {
        return db.sql("""
                SELECT DISTINCT ON (v.product_id) v.id
                FROM variant v JOIN product p ON p.id = v.product_id
                WHERE v.is_active AND p.is_active
                ORDER BY v.product_id, v.position, v.id
                """).query(Long.class).list();
    }

    /** Ligne de la copie locale des prix et du stock. */
    public record Offer(long variantId, BigDecimal priceHt, String stockStatus, int qtyAvailable) {
    }

    /** Remplace en une requête les offres d'un lot de variantes. */
    public void upsertOffers(List<Offer> offers) {
        if (offers.isEmpty()) {
            return;
        }
        db.sql("""
                INSERT INTO variant_offer (variant_id, price_ht, stock_status, qty_available, synced_at)
                SELECT id, price::numeric, status, qty, now()
                FROM unnest(CAST(:ids AS bigint[]), CAST(:prices AS text[]),
                            CAST(:statuses AS text[]), CAST(:qtys AS int[])) AS o(id, price, status, qty)
                ON CONFLICT (variant_id) DO UPDATE
                SET price_ht = EXCLUDED.price_ht, stock_status = EXCLUDED.stock_status,
                    qty_available = EXCLUDED.qty_available, synced_at = EXCLUDED.synced_at
                """)
                .param("ids", offers.stream().map(Offer::variantId).toArray(Long[]::new))
                .param("prices", offers.stream()
                        .map(o -> o.priceHt() == null ? null : o.priceHt().toPlainString())
                        .toArray(String[]::new))
                .param("statuses", offers.stream().map(Offer::stockStatus).toArray(String[]::new))
                .param("qtys", offers.stream().map(Offer::qtyAvailable).toArray(Integer[]::new))
                .update();
    }

    /** Logo depose depuis la console. */
    public record BrandLogo(byte[] content, String mimeType) {
    }

    public Optional<BrandLogo> findBrandLogo(String brandSlug) {
        return db.sql("""
                        SELECT l.content, l.mime_type
                        FROM brand_logo l
                        JOIN brand b ON b.id = l.brand_id
                        WHERE b.slug = :slug
                        """)
                .param("slug", brandSlug)
                .query((rs, n) -> new BrandLogo(rs.getBytes("content"), rs.getString("mime_type")))
                .optional();
    }

    public Optional<Map<String, Object>> findProductBySlug(String slug) {
        return db.sql("""
                SELECT p.id, p.slug, p.name, p.short_name, p.cas, p.formula, p.purity,
                       p.molar_mass, p.cold_chain, p.description, p.highlights,
                       p.keywords, p.specs, p.certifications_raw, p.rating, p.review_count,
                       COALESCE(b.name, '') AS brand,
                       COALESCE(par.slug, c.slug) AS category_slug,
                       c.name AS category_name, m.storage_key AS image,
                       COALESCE(m.alt, p.name) AS image_alt
                FROM product p
                JOIN category c        ON c.id = p.category_id
                LEFT JOIN category par ON par.id = c.parent_id
                LEFT JOIN brand b ON b.id = p.brand_id
                LEFT JOIN media m ON m.id = p.primary_media_id
                WHERE p.slug = :slug AND p.is_active
                """).param("slug", slug).query().listOfRows().stream().findFirst();
    }

    public List<Map<String, Object>> findVariants(long productId) {
        return db.sql("""
                SELECT v.id, v.ref, v.sku, v.packaging, v.unit, v.designation, v.position
                FROM variant v
                WHERE v.product_id = :pid AND v.is_active
                ORDER BY v.position, v.id
                """).param("pid", productId).query().listOfRows();
    }

    /** Variantes actives d'apres leur reference, avec le nom court du produit. */
    public List<Map<String, Object>> findVariantsByRefs(List<String> refs) {
        return db.sql("""
                SELECT v.id, v.ref, COALESCE(NULLIF(p.short_name, ''), p.name) AS name
                FROM variant v
                JOIN product p ON p.id = v.product_id
                WHERE v.ref IN (:refs) AND v.is_active AND p.is_active
                """).param("refs", refs).query().listOfRows();
    }

    public List<String> findHazards(long productId) {
        return db.sql("SELECT hazard::text FROM product_hazard WHERE product_id = :pid ORDER BY hazard")
                .param("pid", productId).query(String.class).list();
    }

    public List<Map<String, Object>> findDivisions() {
        return db.sql("""
                SELECT c.id, c.slug, c.name, c.icon,
                       (SELECT count(*) FROM product p
                        JOIN category sub ON sub.id = p.category_id
                        WHERE p.is_active
                          AND (sub.id = c.id OR sub.path LIKE c.path || '.%')) AS product_count,
                       (SELECT array_agg(x.name ORDER BY x.name)
                        FROM (SELECT sub.name FROM category sub
                              WHERE sub.parent_id = c.id ORDER BY sub.name LIMIT 3) x) AS bullets,
                       -- Sous-categories completes, avec leur nombre de produits :
                       -- la page des divisions les affiche toutes.
                       (SELECT jsonb_agg(jsonb_build_object(
                                 'slug', sub.slug, 'name', sub.name, 'count', sc.n)
                               ORDER BY sc.n DESC)
                        FROM category sub
                        JOIN LATERAL (SELECT count(*) AS n FROM product p2
                                      WHERE p2.category_id = sub.id AND p2.is_active) sc ON true
                        WHERE sub.parent_id = c.id AND sub.is_active) AS subcategories
                FROM category c
                WHERE c.level = 1 AND c.is_active
                ORDER BY c.position
                """).query().listOfRows();
    }

    public List<Map<String, Object>> facetCategories(Criteria c) {
        Filter f = buildFilter(c);
        String sql = "SELECT COALESCE(par.slug, c.slug) AS slug, "
                + "COALESCE(par.name, c.name) AS name, count(*) AS n " + CARD_FROM + f.sql()
                + " GROUP BY 1, 2 ORDER BY n DESC LIMIT 40";
        var spec = db.sql(sql);
        f.params().forEach(spec::param);
        return spec.query().listOfRows();
    }

    public List<Map<String, Object>> facetBrands(Criteria c) {
        Filter f = buildFilter(c);
        String sql = "SELECT b.slug, b.name, count(*) AS n " + CARD_FROM + f.sql()
                + " AND b.id IS NOT NULL GROUP BY b.slug, b.name ORDER BY n DESC LIMIT 30";
        var spec = db.sql(sql);
        f.params().forEach(spec::param);
        return spec.query().listOfRows();
    }

    /** Identifiants de variantes d'une page, pour interroger prix et stock en lot. */
    public static List<Long> variantIds(List<Map<String, Object>> rows, String key) {
        List<Long> ids = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) {
            Object v = r.get(key);
            if (v instanceof Number n) {
                ids.add(n.longValue());
            }
        }
        return ids;
    }

    public static BigDecimal decimal(Object v) {
        return v instanceof BigDecimal b ? b : v instanceof Number n
                ? BigDecimal.valueOf(n.doubleValue()) : null;
    }
}
