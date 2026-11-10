package ma.labeco.catalog.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import ma.labeco.catalog.admin.AdminDtos.AdminBrand;
import ma.labeco.catalog.admin.AdminDtos.AdminCategory;
import ma.labeco.catalog.admin.AdminDtos.AdminProduct;
import ma.labeco.catalog.admin.AdminDtos.AdminVariant;
import ma.labeco.catalog.admin.AdminDtos.ArchivedProduct;
import ma.labeco.catalog.admin.AdminDtos.FieldChange;
import ma.labeco.catalog.admin.AdminDtos.ProductEvent;
import ma.labeco.catalog.domain.ProductRules;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Ecritures du catalogue. A la difference de CatalogRepository, les produits
 * archives (is_active = false) sont visibles : c'est d'ici qu'on les restaure.
 *
 * <p>L'index de recherche se met a jour seul : le declencheur
 * product_search_vector_trg recalcule search_vector a chaque modification du
 * nom, du CAS, de la formule, des mots-cles ou de la description.
 */
@Repository
public class CatalogAdminRepository {

    private static final ZoneId MOROCCO = ZoneId.of("Africa/Casablanca");

    private final JdbcClient db;

    public CatalogAdminRepository(JdbcClient db) {
        this.db = db;
    }

    /** Identifiant et CAS actuel d'un produit, archive compris. */
    public record ProductKey(long id, String cas) {
    }

    public Optional<ProductKey> findKey(String slug) {
        return db.sql("SELECT id, cas FROM product WHERE slug = :slug")
                .param("slug", slug)
                .query((rs, n) -> new ProductKey(rs.getLong("id"), rs.getString("cas")))
                .optional();
    }

    public Optional<AdminProduct> find(String slug) {
        return db.sql("""
                        SELECT p.id, p.slug, p.name, p.short_name, COALESCE(b.name, '') AS brand,
                               c.slug AS category_slug, c.name AS category_name, par.slug AS division_slug,
                               p.cas, p.formula, p.purity, p.description,
                               array_to_string(p.highlights, E'\\n') AS highlights,
                               array_to_string(p.keywords, E'\\n') AS keywords,
                               p.is_new, p.is_promo, p.is_active, m.storage_key AS image
                        FROM product p
                        JOIN category c        ON c.id = p.category_id
                        LEFT JOIN category par ON par.id = c.parent_id
                        LEFT JOIN brand b      ON b.id = p.brand_id
                        LEFT JOIN media m      ON m.id = p.primary_media_id
                        WHERE p.slug = :slug
                        """)
                .param("slug", slug)
                .query((rs, n) -> new AdminProduct(
                        String.valueOf(rs.getLong("id")),
                        rs.getString("slug"),
                        rs.getString("name"),
                        rs.getString("short_name"),
                        rs.getString("brand"),
                        rs.getString("category_slug"),
                        rs.getString("category_name"),
                        rs.getString("division_slug"),
                        rs.getString("cas"),
                        rs.getString("formula"),
                        rs.getString("purity"),
                        rs.getString("description"),
                        lines(rs.getString("highlights")),
                        lines(rs.getString("keywords")),
                        rs.getBoolean("is_new"),
                        rs.getBoolean("is_promo"),
                        rs.getBoolean("is_active"),
                        rs.getString("image"),
                        variants(rs.getLong("id"))))
                .optional();
    }

    private List<AdminVariant> variants(long productId) {
        return db.sql("""
                        SELECT id, ref, packaging, unit, designation, is_active
                        FROM variant
                        WHERE product_id = :pid
                        ORDER BY position, id
                        """)
                .param("pid", productId)
                .query((rs, n) -> new AdminVariant(
                        String.valueOf(rs.getLong("id")),
                        rs.getString("ref"),
                        rs.getString("packaging"),
                        rs.getString("unit"),
                        rs.getString("designation"),
                        rs.getBoolean("is_active")))
                .list();
    }

    /** Seules les categories de niveau 2 portent des produits ; les divisions (niveau 1) les regroupent. */
    public Optional<Long> productCategoryId(String slug) {
        return db.sql("SELECT id FROM category WHERE slug = :slug AND level = 2 AND is_active")
                .param("slug", slug)
                .query(Long.class)
                .optional();
    }

    public List<AdminCategory> productCategories() {
        return db.sql("""
                        SELECT c.slug, c.name, par.slug AS division_slug, par.name AS division_name
                        FROM category c
                        JOIN category par ON par.id = c.parent_id
                        WHERE c.level = 2 AND c.is_active
                        ORDER BY par.position, c.name
                        """)
                .query((rs, n) -> new AdminCategory(rs.getString("slug"), rs.getString("name"),
                        rs.getString("division_slug"), rs.getString("division_name")))
                .list();
    }

    /** Marque retrouvee par son nom, sans tenir compte de la casse ; creee si elle n'existe pas. */
    public Long brandId(String name) {
        String clean = ProductRules.optional(name);
        if (clean == null) {
            return null;
        }
        Optional<Long> existing = db.sql("SELECT id FROM brand WHERE lower(name) = lower(:name)")
                .param("name", clean)
                .query(Long.class)
                .optional();
        return existing.orElseGet(() -> insertBrand(clean, null));
    }

    public boolean brandExists(String name) {
        return db.sql("SELECT EXISTS (SELECT 1 FROM brand WHERE lower(name) = lower(:name))")
                .param("name", name)
                .query(Boolean.class)
                .single();
    }

    /** Nom deja porte par une autre marque que celle-ci, casse ignoree. */
    public boolean brandNameTaken(String name, String exceptSlug) {
        return db.sql("SELECT EXISTS (SELECT 1 FROM brand WHERE lower(name) = lower(:name) AND slug <> :slug)")
                .param("name", name)
                .param("slug", exceptSlug)
                .query(Boolean.class)
                .single();
    }

    /** @return false si la marque n'existe pas */
    public boolean updateBrand(String slug, String name, String website) {
        Map<String, Object> params = new HashMap<>();
        params.put("slug", slug);
        params.put("name", name);
        params.put("website", website);
        return db.sql("UPDATE brand SET name = :name, website = :website WHERE slug = :slug")
                .params(params)
                .update() > 0;
    }

    /** Remplace le logo de la marque. @return false si la marque n'existe pas */
    public boolean saveLogo(String slug, byte[] content, String mimeType) {
        return db.sql("""
                        INSERT INTO brand_logo (brand_id, content, mime_type)
                        SELECT id, :content, :mime FROM brand WHERE slug = :slug
                        ON CONFLICT (brand_id) DO UPDATE
                        SET content = EXCLUDED.content, mime_type = EXCLUDED.mime_type, updated_at = now()
                        """)
                .param("slug", slug)
                .param("content", content)
                .param("mime", mimeType)
                .update() > 0;
    }

    public void deleteLogo(String slug) {
        db.sql("DELETE FROM brand_logo WHERE brand_id = (SELECT id FROM brand WHERE slug = :slug)")
                .param("slug", slug)
                .update();
    }

    /** @return l'identifiant de la marque creee */
    public long insertBrand(String name, String website) {
        String base = ProductRules.slugOf(name);
        String slug = base;
        for (int n = 2; slugTaken("brand", slug); n++) {
            slug = base + "-" + n;
        }
        Map<String, Object> params = new HashMap<>();
        params.put("slug", slug);
        params.put("name", name);
        params.put("website", website);
        return db.sql("INSERT INTO brand (slug, name, website) VALUES (:slug, :name, :website) RETURNING id")
                .params(params)
                .query(Long.class)
                .single();
    }

    private static final String BRANDS = """
            SELECT b.slug, b.name, b.website, b.created_at,
                   (SELECT l.updated_at FROM brand_logo l WHERE l.brand_id = b.id) AS logo_at,
                   COUNT(p.id) FILTER (WHERE p.is_active)     AS active_products,
                   COUNT(p.id) FILTER (WHERE NOT p.is_active) AS archived_products
            FROM brand b
            LEFT JOIN product p ON p.brand_id = b.id
            """;

    /** Toutes les marques, celles sans aucune reference comprises. */
    public List<AdminBrand> brands() {
        return db.sql(BRANDS + "GROUP BY b.id ORDER BY lower(b.name)")
                .query(CatalogAdminRepository::brand)
                .list();
    }

    public Optional<AdminBrand> findBrand(long id) {
        return db.sql(BRANDS + "WHERE b.id = :id GROUP BY b.id")
                .param("id", id)
                .query(CatalogAdminRepository::brand)
                .optional();
    }

    public Optional<AdminBrand> findBrand(String slug) {
        return db.sql(BRANDS + "WHERE b.slug = :slug GROUP BY b.id")
                .param("slug", slug)
                .query(CatalogAdminRepository::brand)
                .optional();
    }

    private static AdminBrand brand(ResultSet rs, int n) throws SQLException {
        String slug = rs.getString("slug");
        OffsetDateTime logoAt = rs.getObject("logo_at", OffsetDateTime.class);
        return new AdminBrand(
                slug,
                rs.getString("name"),
                rs.getString("website"),
                // Servi par CatalogController ; ?v= change a chaque logo, le navigateur garde l'ancien sinon.
                logoAt == null ? null : "/api/catalog/brands/" + slug + "/logo?v=" + logoAt.toEpochSecond(),
                rs.getInt("active_products"),
                rs.getInt("archived_products"),
                rs.getObject("created_at", OffsetDateTime.class)
                        .atZoneSameInstant(MOROCCO).toLocalDate().toString());
    }

    public String uniqueProductSlug(String name) {
        String base = ProductRules.slugOf(name);
        String slug = base;
        for (int n = 2; slugTaken("product", slug); n++) {
            slug = base + "-" + n;
        }
        return slug;
    }

    private boolean slugTaken(String table, String slug) {
        // table est une constante du code, jamais une saisie.
        return db.sql("SELECT EXISTS (SELECT 1 FROM " + table + " WHERE slug = :slug)")
                .param("slug", slug)
                .query(Boolean.class)
                .single();
    }

    public boolean refTaken(String ref) {
        return db.sql("SELECT EXISTS (SELECT 1 FROM variant WHERE lower(ref) = lower(:ref))")
                .param("ref", ref)
                .query(Boolean.class)
                .single();
    }

    /** Valeurs d'une fiche deja nettoyees par le service. */
    public record ProductFields(String name, String shortName, Long brandId, long categoryId, String cas,
                                String formula, String purity, String description, List<String> highlights,
                                List<String> keywords, boolean isNew, boolean isPromo) {
    }

    public void update(long id, ProductFields f) {
        Map<String, Object> params = params(f);
        params.put("id", id);
        db.sql("""
                        UPDATE product
                        SET name = :name, short_name = :shortName, brand_id = :brand, category_id = :category,
                            cas = :cas, formula = :formula, purity = :purity, description = :description,
                            highlights = CAST(:highlights AS text[]), keywords = CAST(:keywords AS text[]),
                            is_new = :isNew, is_promo = :isPromo, updated_at = now()
                        WHERE id = :id
                        """)
                .params(params)
                .update();
    }

    /** @return l'identifiant du produit cree */
    public long insert(String slug, ProductFields f) {
        Map<String, Object> params = params(f);
        params.put("slug", slug);
        return db.sql("""
                        INSERT INTO product (slug, name, short_name, brand_id, category_id, cas, formula, purity,
                            description, highlights, keywords, is_new, is_promo)
                        VALUES (:slug, :name, :shortName, :brand, :category, :cas, :formula, :purity,
                            :description, CAST(:highlights AS text[]), CAST(:keywords AS text[]), :isNew, :isPromo)
                        RETURNING id
                        """)
                .params(params)
                .query(Long.class)
                .single();
    }

    public long insertVariant(long productId, String ref, String packaging, String unit) {
        Map<String, Object> params = new HashMap<>();
        params.put("pid", productId);
        params.put("ref", ref);
        params.put("packaging", packaging);
        params.put("unit", unit);
        return db.sql("""
                        INSERT INTO variant (product_id, ref, packaging, unit, position)
                        VALUES (:pid, :ref, :packaging, COALESCE(CAST(:unit AS text), 'unite'), 0)
                        RETURNING id
                        """)
                .params(params)
                .query(Long.class)
                .single();
    }

    /** @return false si le produit n'existe pas */
    public boolean setActive(String slug, boolean active) {
        return db.sql("UPDATE product SET is_active = :active, updated_at = now() WHERE slug = :slug")
                .param("active", active)
                .param("slug", slug)
                .update() == 1;
    }

    public List<ArchivedProduct> archived() {
        return db.sql("""
                        SELECT p.slug, p.name, COALESCE(b.name, '') AS brand, p.updated_at,
                               (SELECT v.ref FROM variant v WHERE v.product_id = p.id
                                ORDER BY v.position, v.id LIMIT 1) AS ref
                        FROM product p
                        LEFT JOIN brand b ON b.id = p.brand_id
                        WHERE NOT p.is_active
                        ORDER BY p.updated_at DESC, p.id DESC
                        LIMIT 500
                        """)
                .query((rs, n) -> new ArchivedProduct(
                        rs.getString("slug"),
                        rs.getString("name"),
                        rs.getString("ref"),
                        rs.getString("brand"),
                        rs.getObject("updated_at", OffsetDateTime.class)
                                .atZoneSameInstant(MOROCCO).toLocalDate().toString()))
                .list();
    }

    private static Map<String, Object> params(ProductFields f) {
        Map<String, Object> params = new HashMap<>();
        params.put("name", f.name());
        params.put("shortName", f.shortName());
        params.put("brand", f.brandId());
        params.put("category", f.categoryId());
        params.put("cas", f.cas());
        params.put("formula", f.formula());
        params.put("purity", f.purity());
        params.put("description", f.description());
        params.put("highlights", f.highlights().toArray(String[]::new));
        params.put("keywords", f.keywords().toArray(String[]::new));
        params.put("isNew", f.isNew());
        params.put("isPromo", f.isPromo());
        return params;
    }

    /** text[] relu par array_to_string(…, E'\n') : une valeur par ligne. */
    private static List<String> lines(String joined) {
        return joined == null || joined.isEmpty() ? List.of() : List.of(joined.split("\n"));
    }

    // --- Historique des fiches ---------------------------------------------------

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<List<FieldChange>> CHANGES = new TypeReference<>() {
    };

    /** Dates et état d'une fiche, pour l'en-tête de son historique. */
    public record ProductDates(long id, String slug, String name, boolean active, Instant createdAt,
                               Instant updatedAt) {
    }

    public Optional<ProductDates> productDates(String slug) {
        return db.sql("""
                        SELECT id, slug, name, is_active, created_at, updated_at
                        FROM product WHERE slug = :slug
                        """)
                .param("slug", slug)
                .query((rs, n) -> new ProductDates(rs.getLong("id"), rs.getString("slug"), rs.getString("name"),
                        rs.getBoolean("is_active"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("updated_at", OffsetDateTime.class).toInstant()))
                .optional();
    }

    public void recordEvent(long productId, String action, String actor, List<FieldChange> changes) {
        String json;
        try {
            json = JSON.writeValueAsString(changes == null ? List.of() : changes);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        db.sql("""
                        INSERT INTO product_event (product_id, action, actor, changes)
                        VALUES (:product, :action, :actor, CAST(:changes AS jsonb))
                        """)
                .param("product", productId)
                .param("action", action)
                .param("actor", actor)
                .param("changes", json)
                .update();
    }

    public List<ProductEvent> events(long productId, int limit) {
        return db.sql("""
                        SELECT id, action, actor, changes::text AS changes, at
                        FROM product_event
                        WHERE product_id = :product
                        ORDER BY at DESC, id DESC
                        LIMIT :limit
                        """)
                .param("product", productId)
                .param("limit", limit)
                .query((rs, n) -> new ProductEvent(rs.getLong("id"), rs.getString("action"), rs.getString("actor"),
                        readChanges(rs.getString("changes")),
                        rs.getObject("at", OffsetDateTime.class).toInstant()))
                .list();
    }

    private static List<FieldChange> readChanges(String json) {
        try {
            return json == null ? List.of() : JSON.readValue(json, CHANGES);
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }
}
