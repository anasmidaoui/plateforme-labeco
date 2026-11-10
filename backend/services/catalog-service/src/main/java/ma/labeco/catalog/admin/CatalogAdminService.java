package ma.labeco.catalog.admin;

import java.util.List;
import java.util.Objects;
import ma.labeco.catalog.admin.AdminDtos.AdminBrand;
import ma.labeco.catalog.admin.AdminDtos.AdminCategory;
import ma.labeco.catalog.admin.AdminDtos.AdminProduct;
import ma.labeco.catalog.admin.AdminDtos.FieldChange;
import ma.labeco.catalog.admin.AdminDtos.ProductHistory;
import ma.labeco.catalog.admin.CatalogAdminRepository.ProductDates;
import ma.labeco.catalog.admin.AdminDtos.ArchivedProduct;
import ma.labeco.catalog.admin.AdminDtos.BrandUpdate;
import ma.labeco.catalog.admin.AdminDtos.NewBrand;
import ma.labeco.catalog.admin.AdminDtos.NewProduct;
import ma.labeco.catalog.admin.AdminDtos.ProductUpdate;
import ma.labeco.catalog.admin.CatalogAdminRepository.ProductFields;
import ma.labeco.catalog.admin.CatalogAdminRepository.ProductKey;
import ma.labeco.catalog.domain.ProductRules;
import ma.labeco.common.core.BusinessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gestion du catalogue par l'administration : fiche, archivage, creation, marques.
 *
 * <p>Prix et stock n'en font pas partie : ils appartiennent a pricing-service
 * et inventory-service, que la console appelle directement. Ici, on ne touche
 * qu'a ce que catalog-service possede.
 */
@Service
public class CatalogAdminService {

    static final int MAX_HIGHLIGHTS = 20;
    static final int MAX_KEYWORDS = 200;
    /** Un logo pese quelques dizaines de Ko ; nginx refuse de toute facon au-dela de 1 Mo. */
    static final int MAX_LOGO_BYTES = 512 * 1024;

    private final CatalogAdminRepository repo;

    public CatalogAdminService(CatalogAdminRepository repo) {
        this.repo = repo;
    }

    public AdminProduct get(String slug) {
        return repo.find(slug).orElseThrow(() -> notFound(slug));
    }

    public List<AdminCategory> categories() {
        return repo.productCategories();
    }

    public List<ArchivedProduct> archived() {
        return repo.archived();
    }

    public List<AdminBrand> brands() {
        return repo.brands();
    }

    /**
     * Ajoute une marque avant toute fiche produit. Le nom est unique sans
     * tenir compte de la casse, comme pour la creation depuis une fiche.
     */
    public AdminBrand createBrand(NewBrand request) {
        String name = request.name().trim();
        if (repo.brandExists(name)) {
            throw brandTaken(name);
        }
        try {
            long id = repo.insertBrand(name, website(request.website()));
            return repo.findBrand(id).orElseThrow();
        } catch (DuplicateKeyException e) {
            // Meme nom ajoute au meme instant par un autre poste.
            throw brandTaken(name);
        }
    }

    /** Nom et site. Le slug ne bouge pas : les filtres ?marque= de la boutique restent valides. */
    public AdminBrand updateBrand(String slug, BrandUpdate request) {
        String name = request.name().trim();
        if (repo.brandNameTaken(name, slug)) {
            throw brandTaken(name);
        }
        try {
            if (!repo.updateBrand(slug, name, website(request.website()))) {
                throw brandNotFound(slug);
            }
        } catch (DuplicateKeyException e) {
            throw brandTaken(name);
        }
        return repo.findBrand(slug).orElseThrow(() -> brandNotFound(slug));
    }

    /**
     * Le type est lu dans les premiers octets, pas dans l'en-tete Content-Type.
     * Le SVG est refuse : il peut porter du script, servi ici depuis la meme
     * origine que la console.
     */
    public AdminBrand setBrandLogo(String slug, byte[] image) {
        if (image == null || image.length == 0) {
            throw new BusinessException("INVALID_LOGO", "Le fichier du logo est vide.");
        }
        if (image.length > MAX_LOGO_BYTES) {
            throw new BusinessException("INVALID_LOGO", "Logo trop lourd : 512 Ko au plus.");
        }
        String mimeType = imageType(image);
        if (mimeType == null) {
            throw new BusinessException("INVALID_LOGO", "Le logo doit être une image PNG, JPEG ou WebP.");
        }
        if (!repo.saveLogo(slug, image, mimeType)) {
            throw brandNotFound(slug);
        }
        return repo.findBrand(slug).orElseThrow(() -> brandNotFound(slug));
    }

    public AdminBrand removeBrandLogo(String slug) {
        repo.deleteLogo(slug);
        return repo.findBrand(slug).orElseThrow(() -> brandNotFound(slug));
    }

    /** @return le type MIME d'une image PNG, JPEG ou WebP, null pour tout le reste */
    static String imageType(byte[] bytes) {
        if (startsWith(bytes, 0, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
            return "image/png";
        }
        if (startsWith(bytes, 0, 0xFF, 0xD8, 0xFF)) {
            return "image/jpeg";
        }
        if (startsWith(bytes, 0, 'R', 'I', 'F', 'F') && startsWith(bytes, 8, 'W', 'E', 'B', 'P')) {
            return "image/webp";
        }
        return null;
    }

    private static boolean startsWith(byte[] bytes, int offset, int... expected) {
        if (bytes.length < offset + expected.length) {
            return false;
        }
        for (int i = 0; i < expected.length; i++) {
            if ((bytes[offset + i] & 0xFF) != expected[i]) {
                return false;
            }
        }
        return true;
    }

    /** Adresse du site : facultative, https:// ajoute si on l'a omis. */
    static String website(String raw) {
        String clean = ProductRules.optional(raw);
        if (clean == null) {
            return null;
        }
        String url = clean.matches("(?i)^https?://.*") ? clean : "https://" + clean;
        if (!url.matches("(?i)^https?://[^\\s/]+\\.[^\\s]+$")) {
            throw new BusinessException("INVALID_WEBSITE", "Adresse de site invalide : " + clean);
        }
        return url;
    }

    private static BusinessException brandTaken(String name) {
        return new BusinessException("BRAND_TAKEN", "La marque %s existe déjà.".formatted(name));
    }

    private static BusinessException brandNotFound(String slug) {
        return new BusinessException("BRAND_NOT_FOUND", "Marque introuvable : " + slug);
    }

    public AdminProduct update(String slug, ProductUpdate update) {
        return update(slug, update, null);
    }

    /** @param actor e-mail du compte qui modifie, inscrit à l'historique de la fiche */
    @Transactional
    public AdminProduct update(String slug, ProductUpdate update, String actor) {
        ProductKey current = repo.findKey(slug).orElseThrow(() -> notFound(slug));
        AdminProduct before = get(slug);
        // Un CAS deja en base n'est pas re-verifie : une fiche importee avec un
        // CAS douteux reste modifiable sans obliger a le corriger d'abord.
        String cas = Objects.equals(ProductRules.optional(update.cas()), current.cas())
                ? current.cas()
                : ProductRules.cas(update.cas());
        repo.update(current.id(), new ProductFields(
                update.name().trim(),
                update.shortName().trim(),
                repo.brandId(update.brand()),
                categoryId(update.categorySlug()),
                cas,
                ProductRules.optional(update.formula()),
                ProductRules.optional(update.purity()),
                ProductRules.optional(update.description()),
                ProductRules.cleanList(update.highlights(), MAX_HIGHLIGHTS, "Points forts"),
                ProductRules.cleanList(update.keywords(), MAX_KEYWORDS, "Mots-clés"),
                update.isNew(),
                update.isPromo()));
        AdminProduct after = get(slug);
        List<FieldChange> changes = ProductChanges.between(before, after);
        if (!changes.isEmpty()) {
            repo.recordEvent(current.id(), "updated", actor, changes);
        }
        return after;
    }

    /**
     * Cree une fiche et son premier conditionnement. Prix et stock sont ensuite
     * saisis par la console aupres de pricing-service et d'inventory-service ;
     * d'ici la, le produit s'affiche « sans prix », comme quand pricing-service
     * ne repond pas.
     */
    public AdminProduct create(NewProduct request) {
        return create(request, null);
    }

    @Transactional
    public AdminProduct create(NewProduct request, String actor) {
        String ref = request.ref().trim();
        if (repo.refTaken(ref)) {
            throw new BusinessException("REF_TAKEN", "La référence %s existe déjà au catalogue.".formatted(ref));
        }
        String slug = repo.uniqueProductSlug(request.name());
        long id = repo.insert(slug, new ProductFields(
                request.name().trim(),
                request.shortName().trim(),
                repo.brandId(request.brand()),
                categoryId(request.categorySlug()),
                ProductRules.cas(request.cas()),
                ProductRules.optional(request.formula()),
                null,
                ProductRules.optional(request.description()),
                List.of(),
                List.of(),
                true,
                false));
        repo.insertVariant(id, ref, request.packaging().trim(), ProductRules.optional(request.unit()));
        AdminProduct created = get(slug);
        repo.recordEvent(id, "created", actor, ProductChanges.creation(created, ref, request.packaging().trim()));
        return created;
    }

    /** Archiver retire la reference du catalogue public sans rien effacer ; restaurer la remet. */
    public AdminProduct setActive(String slug, boolean active) {
        return setActive(slug, active, null);
    }

    @Transactional
    public AdminProduct setActive(String slug, boolean active, String actor) {
        AdminProduct before = get(slug);
        if (!repo.setActive(slug, active)) {
            throw notFound(slug);
        }
        if (before != null && before.active() != active) {
            repo.recordEvent(Long.parseLong(before.id()), active ? "restored" : "archived", actor, List.of());
        }
        return get(slug);
    }

    /** Historique d'une fiche : ses actions, le plus récent d'abord (300 au plus). */
    public ProductHistory history(String slug) {
        ProductDates dates = repo.productDates(slug).orElseThrow(() -> notFound(slug));
        return new ProductHistory(dates.slug(), dates.name(), dates.active(), dates.createdAt(), dates.updatedAt(),
                repo.events(dates.id(), 300));
    }

    private long categoryId(String slug) {
        return repo.productCategoryId(slug).orElseThrow(() ->
                new BusinessException("UNKNOWN_CATEGORY", "Catégorie inconnue : " + slug));
    }

    private static BusinessException notFound(String slug) {
        return new BusinessException("PRODUCT_NOT_FOUND", "Produit introuvable : " + slug);
    }
}
