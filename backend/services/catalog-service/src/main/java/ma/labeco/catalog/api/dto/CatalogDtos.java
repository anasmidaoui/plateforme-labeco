package ma.labeco.catalog.api.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Contrats de sortie du catalogue.
 *
 * <p>Les noms de champs suivent l'interface {@code Product} du front
 * (src/core/models/catalog.ts) pour qu'aucune couche de traduction ne soit
 * nécessaire côté Angular.
 */
public final class CatalogDtos {

    private CatalogDtos() {
    }

    /** Carte produit du catalogue : une par FAMILLE, avec son conditionnement par défaut. */
    public record ProductCard(
            String id,
            String ref,
            String slug,
            String name,
            String shortName,
            String brand,
            String categoryId,
            String subCategory,
            String cas,
            String formula,
            String packaging,
            String unit,
            int variantCount,
            BigDecimal price,
            List<Tier> priceTiers,
            String stockStatus,
            int stockQty,
            String leadTime,
            BigDecimal rating,
            int reviewCount,
            String image,
            String imageAlt,
            List<String> hazards,
            boolean isNew,
            boolean isPromo) {
    }

    /**
     * Suggestion de la barre de recherche : de quoi afficher une ligne et
     * ouvrir la fiche, sans prix ni stock.
     */
    public record Suggestion(
            String slug,
            String name,
            String shortName,
            String ref,
            String cas,
            String image,
            String imageAlt) {
    }

    /** Palier du barème dégressif, tel qu'affiché sur la fiche produit. */
    public record Tier(int minQty, BigDecimal unitPrice) {
    }

    /** Conditionnement sélectionnable sur la fiche produit. */
    public record Variant(
            String id,
            String ref,
            String sku,
            String packaging,
            String unit,
            String designation,
            BigDecimal price,
            List<Tier> priceTiers,
            String stockStatus,
            int stockQty,
            String leadTime,
            /** Dépôts qui ont du stock ou un réapprovisionnement daté, le mieux fourni d'abord. */
            List<Depot> depots) {
    }

    /** Dépôt affiché sur la fiche produit ; restockEta au format AAAA-MM-JJ. */
    public record Depot(String name, String city, int qtyAvailable, String leadTime, String restockEta) {
    }

    /**
     * Tarif d'une référence, pour qu'order-service revérifie une commande.
     * price est null si pricing-service n'a pas répondu : une commande ne
     * doit alors pas passer, faute de prix fiable.
     */
    public record PricedVariant(
            String ref,
            String variantId,
            String name,
            BigDecimal price,
            List<Tier> priceTiers) {
    }

    /** Fiche produit complète. */
    public record ProductDetail(
            String id,
            String slug,
            String name,
            String shortName,
            String brand,
            String categoryId,
            String subCategory,
            String cas,
            String formula,
            String purity,
            String molarMass,
            String coldChain,
            String description,
            List<String> highlights,
            List<String> keywords,
            Object specs,
            String certifications,
            BigDecimal rating,
            int reviewCount,
            String image,
            String imageAlt,
            List<String> hazards,
            List<Variant> variants) {
    }

    /** Division du catalogue, telle qu'affichée sur l'accueil. */
    public record Category(
            String id,
            String slug,
            String name,
            String icon,
            List<String> bullets,
            String description,
            long productCount,
            Object subcategories) {
    }

    /** Page de résultats. */
    public record Page<T>(List<T> items, int page, int size, long total, int totalPages) {

        public static <T> Page<T> of(List<T> items, int page, int size, long total) {
            int pages = size > 0 ? (int) Math.ceil((double) total / size) : 0;
            return new Page<>(items, page, size, total, pages);
        }
    }

    /** Facette de filtrage avec son compteur. */
    public record Facet(String value, String label, long count) {
    }

    /** Ensemble des facettes du catalogue courant. */
    public record Facets(List<Facet> categories, List<Facet> brands,
                         BigDecimal minPrice, BigDecimal maxPrice) {
    }
}
