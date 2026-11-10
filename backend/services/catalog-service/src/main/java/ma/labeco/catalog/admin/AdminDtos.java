package ma.labeco.catalog.admin;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/** Contrats de la gestion du catalogue (console d'administration). */
public final class AdminDtos {

    private AdminDtos() {
    }

    /** Fiche editable, produit archive compris. */
    public record AdminProduct(
            String id,
            String slug,
            String name,
            String shortName,
            String brand,
            String categorySlug,
            String categoryName,
            String divisionSlug,
            String cas,
            String formula,
            String purity,
            String description,
            List<String> highlights,
            List<String> keywords,
            @JsonProperty("isNew") boolean isNew,
            @JsonProperty("isPromo") boolean isPromo,
            boolean active,
            String image,
            List<AdminVariant> variants) {
    }

    /** Conditionnement : prix et stock se reglent dans pricing-service et inventory-service. */
    public record AdminVariant(String id, String ref, String packaging, String unit, String designation,
                               boolean active) {
    }

    /** Champs modifiables d'une fiche. Le slug ne change jamais : les liens existants restent valides. */
    public record ProductUpdate(
            @NotBlank(message = "La désignation est obligatoire.") @Size(max = 300) String name,
            @NotBlank(message = "Le nom court est obligatoire.") @Size(max = 160) String shortName,
            @Size(max = 120) String brand,
            @NotBlank(message = "Choisissez une catégorie.") String categorySlug,
            @Size(max = 40) String cas,
            @Size(max = 120) String formula,
            @Size(max = 120) String purity,
            @Size(max = 20000) String description,
            List<String> highlights,
            List<String> keywords,
            @JsonProperty("isNew") boolean isNew,
            @JsonProperty("isPromo") boolean isPromo) {
    }

    /** Creation : la fiche et son premier conditionnement. */
    public record NewProduct(
            @NotBlank(message = "La désignation est obligatoire.") @Size(max = 300) String name,
            @NotBlank(message = "Le nom court est obligatoire.") @Size(max = 160) String shortName,
            @Size(max = 120) String brand,
            @NotBlank(message = "Choisissez une catégorie.") String categorySlug,
            @Size(max = 40) String cas,
            @Size(max = 120) String formula,
            @Size(max = 20000) String description,
            @NotBlank(message = "La référence est obligatoire.") @Size(max = 64) String ref,
            @NotBlank(message = "Le conditionnement est obligatoire.") @Size(max = 160) String packaging,
            @Size(max = 40) String unit) {
    }

    public record ActiveChange(boolean active) {
    }

    /** Reference archivee, restaurable depuis la console. */
    public record ArchivedProduct(String slug, String name, String ref, String brand, String archivedAt) {
    }

    /** Categorie de rattachement (niveau 2), avec sa division. */
    public record AdminCategory(String slug, String name, String divisionSlug, String divisionName) {
    }

    /**
     * Marque et nombre de references qui la portent, au catalogue et aux archives.
     * logoUrl est null sans logo ; sinon il change a chaque nouveau logo.
     */
    public record AdminBrand(String slug, String name, String website, String logoUrl, int activeProducts,
                             int archivedProducts, String createdAt) {
    }

    /** Creation d'une marque sans passer par une fiche produit. */
    public record NewBrand(
            @NotBlank(message = "Le nom de la marque est obligatoire.") @Size(max = 120) String name,
            @Size(max = 300, message = "L'adresse du site est trop longue.") String website) {
    }

    /** Modification d'une marque. Le slug ne change pas : filtres et liens de la boutique restent valides. */
    public record BrandUpdate(
            @NotBlank(message = "Le nom de la marque est obligatoire.") @Size(max = 120) String name,
            @Size(max = 300, message = "L'adresse du site est trop longue.") String website) {
    }

    /** Un champ modifié : valeurs lisibles, null quand le champ était (ou devient) vide. */
    public record FieldChange(String field, String before, String after) {
    }

    /**
     * Action sur une fiche.
     *
     * @param action created, updated, archived ou restored
     * @param actor  e-mail du compte qui a agi
     */
    public record ProductEvent(long id, String action, String actor, List<FieldChange> changes, Instant at) {
    }

    /** Historique d'une fiche, le plus récent d'abord. */
    public record ProductHistory(String slug, String name, boolean active, Instant createdAt, Instant updatedAt,
                                 List<ProductEvent> events) {
    }
}
