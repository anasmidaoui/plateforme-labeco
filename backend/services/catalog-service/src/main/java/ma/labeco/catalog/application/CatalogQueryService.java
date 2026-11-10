package ma.labeco.catalog.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import ma.labeco.catalog.api.dto.CatalogDtos;
import ma.labeco.catalog.api.dto.CatalogDtos.Category;
import ma.labeco.catalog.api.dto.CatalogDtos.Facet;
import ma.labeco.catalog.api.dto.CatalogDtos.Facets;
import ma.labeco.catalog.api.dto.CatalogDtos.Page;
import ma.labeco.catalog.api.dto.CatalogDtos.PricedVariant;
import ma.labeco.catalog.api.dto.CatalogDtos.ProductCard;
import ma.labeco.catalog.api.dto.CatalogDtos.ProductDetail;
import ma.labeco.catalog.api.dto.CatalogDtos.Suggestion;
import ma.labeco.catalog.api.dto.CatalogDtos.Tier;
import ma.labeco.catalog.api.dto.CatalogDtos.Variant;
import ma.labeco.catalog.application.port.InventoryPort;
import ma.labeco.catalog.application.port.PricingPort;
import ma.labeco.catalog.infrastructure.CatalogRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

/**
 * Assemble une réponse catalogue à partir des trois services.
 *
 * <p>Point d'attention : prix et stock sont demandés UNE fois par page, avec la
 * liste des variantes concernées. Une requête par ligne donnerait 72 appels
 * pour une page de 24 produits — c'est le piège classique de ce découpage.
 */
@Service
public class CatalogQueryService {

    private final CatalogRepository repo;
    private final PricingPort pricing;
    private final InventoryPort inventory;

    public CatalogQueryService(CatalogRepository repo, PricingPort pricing, InventoryPort inventory) {
        this.repo = repo;
        this.pricing = pricing;
        this.inventory = inventory;
    }

    public Page<ProductCard> search(CatalogRepository.Criteria criteria) {
        List<Map<String, Object>> rows = repo.findCards(criteria);
        List<Long> ids = CatalogRepository.variantIds(rows, "variant_id");

        Map<Long, PricingPort.Price> prices = pricing.pricesFor(ids);
        Map<Long, InventoryPort.Availability> stock = inventory.availabilityFor(ids);

        List<ProductCard> cards = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) {
            long variantId = ((Number) r.get("variant_id")).longValue();
            PricingPort.Price price = prices.get(variantId);
            InventoryPort.Availability av = stock.getOrDefault(variantId,
                    InventoryPort.Availability.unknown());

            cards.add(new ProductCard(
                    String.valueOf(variantId),
                    (String) r.get("ref"),
                    (String) r.get("slug"),
                    (String) r.get("name"),
                    (String) r.get("short_name"),
                    (String) r.get("brand"),
                    (String) r.get("category_slug"),
                    (String) r.get("category_name"),
                    (String) r.get("cas"),
                    (String) r.get("formula"),
                    (String) r.get("packaging"),
                    (String) r.get("unit"),
                    ((Number) r.get("variant_count")).intValue(),
                    price == null ? null : price.amountHt(),
                    price == null ? List.of() : toTiers(price.tiers()),
                    av.stockStatus(),
                    av.qtyAvailable(),
                    av.leadTime(),
                    CatalogRepository.decimal(r.get("rating")),
                    ((Number) r.get("review_count")).intValue(),
                    (String) r.get("image"),
                    (String) r.get("image_alt"),
                    List.of(),
                    Boolean.TRUE.equals(r.get("is_new")),
                    Boolean.TRUE.equals(r.get("is_promo"))));
        }
        return Page.of(cards, criteria.page(), criteria.size(), repo.countCards(criteria));
    }

    public List<Suggestion> suggest(String query, int limit) {
        if (query == null || query.trim().length() < 2) {
            return List.of();
        }
        return repo.findSuggestions(query, limit).stream()
                .map(r -> new Suggestion(
                        (String) r.get("slug"),
                        (String) r.get("name"),
                        (String) r.get("short_name"),
                        (String) r.get("ref"),
                        (String) r.get("cas"),
                        (String) r.get("image"),
                        (String) r.get("image_alt")))
                .toList();
    }

    /**
     * Tarifs de reference des lignes d'une commande, en un seul appel a
     * pricing-service. Une reference inconnue ou inactive est simplement absente.
     */
    public List<PricedVariant> pricedVariants(List<String> refs) {
        List<Map<String, Object>> rows = repo.findVariantsByRefs(refs);
        Map<Long, PricingPort.Price> prices = pricing.pricesFor(CatalogRepository.variantIds(rows, "id"));
        return rows.stream().map(r -> {
            long variantId = ((Number) r.get("id")).longValue();
            PricingPort.Price price = prices.get(variantId);
            return new PricedVariant(
                    (String) r.get("ref"),
                    String.valueOf(variantId),
                    (String) r.get("name"),
                    price == null ? null : price.amountHt(),
                    price == null ? List.of() : toTiers(price.tiers()));
        }).toList();
    }

    public Optional<CatalogRepository.BrandLogo> brandLogo(String brandSlug) {
        return repo.findBrandLogo(brandSlug);
    }

    public Optional<ProductDetail> findBySlug(String slug) {
        return repo.findProductBySlug(slug).map(p -> {
            long productId = ((Number) p.get("id")).longValue();
            List<Map<String, Object>> variantRows = repo.findVariants(productId);
            List<Long> ids = CatalogRepository.variantIds(variantRows, "id");

            Map<Long, PricingPort.Price> prices = pricing.pricesFor(ids);
            Map<Long, InventoryPort.Availability> stock = inventory.availabilityFor(ids);
            Map<Long, List<InventoryPort.Depot>> depots = inventory.depotsFor(ids);

            List<Variant> variants = new ArrayList<>(variantRows.size());
            for (Map<String, Object> v : variantRows) {
                long vid = ((Number) v.get("id")).longValue();
                PricingPort.Price price = prices.get(vid);
                InventoryPort.Availability av = stock.getOrDefault(vid,
                        InventoryPort.Availability.unknown());
                variants.add(new Variant(
                        String.valueOf(vid),
                        (String) v.get("ref"),
                        (String) v.get("sku"),
                        (String) v.get("packaging"),
                        (String) v.get("unit"),
                        (String) v.get("designation"),
                        price == null ? null : price.amountHt(),
                        price == null ? List.of() : toTiers(price.tiers()),
                        av.stockStatus(),
                        av.qtyAvailable(),
                        av.leadTime(),
                        depots.getOrDefault(vid, List.of()).stream()
                                .map(d -> new CatalogDtos.Depot(d.name(), d.city(), d.qtyAvailable(), d.leadTime(),
                                        d.restockEta() == null ? null : d.restockEta().toString()))
                                .toList()));
            }

            return new ProductDetail(
                    String.valueOf(productId),
                    (String) p.get("slug"),
                    (String) p.get("name"),
                    (String) p.get("short_name"),
                    (String) p.get("brand"),
                    (String) p.get("category_slug"),
                    (String) p.get("category_name"),
                    (String) p.get("cas"),
                    (String) p.get("formula"),
                    (String) p.get("purity"),
                    (String) p.get("molar_mass"),
                    (String) p.get("cold_chain"),
                    (String) p.get("description"),
                    toList(p.get("highlights")),
                    toList(p.get("keywords")),
                    parseJson(p.get("specs")),
                    (String) p.get("certifications_raw"),
                    CatalogRepository.decimal(p.get("rating")),
                    ((Number) p.get("review_count")).intValue(),
                    (String) p.get("image"),
                    (String) p.get("image_alt"),
                    repo.findHazards(productId),
                    variants);
        });
    }

    public List<Category> divisions() {
        return repo.findDivisions().stream().map(r -> new Category(
                String.valueOf(r.get("id")),
                (String) r.get("slug"),
                (String) r.get("name"),
                (String) r.get("icon"),
                toList(r.get("bullets")),
                null,
                ((Number) r.get("product_count")).longValue(),
                parseJson(r.get("subcategories")))).toList();
    }

    public Facets facets(CatalogRepository.Criteria criteria) {
        List<Facet> cats = repo.facetCategories(criteria).stream()
                .map(r -> new Facet((String) r.get("slug"), (String) r.get("name"),
                        ((Number) r.get("n")).longValue())).toList();
        List<Facet> brands = repo.facetBrands(criteria).stream()
                .map(r -> new Facet((String) r.get("slug"), (String) r.get("name"),
                        ((Number) r.get("n")).longValue())).toList();
        return new Facets(cats, brands, null, null);
    }

    /**
     * Convertit une colonne jsonb en structure Java.
     *
     * Le pilote JDBC rend le jsonb sous forme de chaîne : transmise telle
     * quelle, Jackson la sérialiserait comme du TEXTE entre guillemets et le
     * front recevrait une chaîne là où il attend un tableau.
     */
    private static Object parseJson(Object value) {
        if (value == null) {
            return List.of();
        }
        // Deja structure (certains pilotes le font) : rien a faire.
        if (value instanceof List || value instanceof Map) {
            return value;
        }
        // Sinon c'est une String ou un PGobject — les deux rendent le JSON
        // via toString(), ce qui evite de dependre du pilote a la compilation.
        String raw = value.toString();
        if (raw.isBlank()) {
            return List.of();
        }
        try {
            return JSON.readValue(raw, Object.class);
        } catch (Exception e) {
            return List.of();
        }
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private static List<Tier> toTiers(List<PricingPort.Tier> tiers) {
        if (tiers == null) {
            return List.of();
        }
        return tiers.stream().map(t -> new Tier(t.minQty(), t.unitPrice())).toList();
    }

    /** Les colonnes text[] de PostgreSQL remontent en java.sql.Array. */
    @SuppressWarnings("unchecked")
    private static List<String> toList(Object value) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof List<?> l) {
            return (List<String>) l;
        }
        if (value instanceof java.sql.Array arr) {
            try {
                Object[] items = (Object[]) arr.getArray();
                return java.util.Arrays.stream(items).filter(java.util.Objects::nonNull)
                        .map(String::valueOf).toList();
            } catch (java.sql.SQLException e) {
                return List.of();
            }
        }
        if (value instanceof Object[] items) {
            return java.util.Arrays.stream(items).filter(java.util.Objects::nonNull)
                    .map(String::valueOf).toList();
        }
        return List.of();
    }

    /** Exposé pour le test unitaire du calcul de pagination. */
    public static int pageCount(long total, int size) {
        return size > 0 ? (int) Math.ceil((double) total / size) : 0;
    }
}
