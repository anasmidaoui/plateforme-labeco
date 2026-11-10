package ma.labeco.catalog.admin;

import jakarta.validation.Valid;
import java.util.List;
import ma.labeco.catalog.admin.AdminDtos.ActiveChange;
import ma.labeco.catalog.admin.AdminDtos.AdminBrand;
import ma.labeco.catalog.admin.AdminDtos.AdminCategory;
import ma.labeco.catalog.admin.AdminDtos.AdminProduct;
import ma.labeco.catalog.admin.AdminDtos.ProductHistory;
import ma.labeco.catalog.admin.AdminDtos.ArchivedProduct;
import ma.labeco.catalog.admin.AdminDtos.BrandUpdate;
import ma.labeco.catalog.admin.AdminDtos.NewBrand;
import ma.labeco.catalog.admin.AdminDtos.NewProduct;
import ma.labeco.catalog.admin.AdminDtos.ProductUpdate;
import ma.labeco.common.security.Actor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Gestion du catalogue, reservee a l'administration (voir SecurityConfig). */
@RestController
@RequestMapping("/api/catalog/admin")
public class AdminCatalogController {

    private final CatalogAdminService admin;

    public AdminCatalogController(CatalogAdminService admin) {
        this.admin = admin;
    }

    @GetMapping("/categories")
    public List<AdminCategory> categories() {
        return admin.categories();
    }

    @GetMapping("/brands")
    public List<AdminBrand> brands() {
        return admin.brands();
    }

    @PostMapping("/brands")
    @ResponseStatus(HttpStatus.CREATED)
    public AdminBrand createBrand(@Valid @RequestBody NewBrand request) {
        return admin.createBrand(request);
    }

    @PutMapping("/brands/{slug}")
    public AdminBrand updateBrand(@PathVariable String slug, @Valid @RequestBody BrandUpdate request) {
        return admin.updateBrand(slug, request);
    }

    /** Corps brut : le fichier image tel quel, son type est verifie sur son contenu. */
    @PutMapping("/brands/{slug}/logo")
    public AdminBrand setBrandLogo(@PathVariable String slug, @RequestBody byte[] image) {
        return admin.setBrandLogo(slug, image);
    }

    @DeleteMapping("/brands/{slug}/logo")
    public AdminBrand removeBrandLogo(@PathVariable String slug) {
        return admin.removeBrandLogo(slug);
    }

    @GetMapping("/products/archived")
    public List<ArchivedProduct> archived() {
        return admin.archived();
    }

    @GetMapping("/products/{slug}")
    public AdminProduct product(@PathVariable String slug) {
        return admin.get(slug);
    }

    @PutMapping("/products/{slug}")
    public AdminProduct update(@PathVariable String slug, @Valid @RequestBody ProductUpdate update,
                               @AuthenticationPrincipal Jwt jwt) {
        return admin.update(slug, update, Actor.of(jwt));
    }

    @PatchMapping("/products/{slug}/active")
    public AdminProduct setActive(@PathVariable String slug, @RequestBody ActiveChange change,
                                  @AuthenticationPrincipal Jwt jwt) {
        return admin.setActive(slug, change.active(), Actor.of(jwt));
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    public AdminProduct create(@Valid @RequestBody NewProduct request, @AuthenticationPrincipal Jwt jwt) {
        return admin.create(request, Actor.of(jwt));
    }

    /** Création, modifications (avant → après), archivage : page Historique de la console. */
    @GetMapping("/products/{slug}/history")
    public ProductHistory history(@PathVariable String slug) {
        return admin.history(slug);
    }
}
