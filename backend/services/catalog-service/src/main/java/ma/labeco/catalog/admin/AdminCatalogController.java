package ma.labeco.catalog.admin;

import jakarta.validation.Valid;
import java.util.List;
import ma.labeco.catalog.admin.AdminDtos.ActiveChange;
import ma.labeco.catalog.admin.AdminDtos.AdminBrand;
import ma.labeco.catalog.admin.AdminDtos.AdminCategory;
import ma.labeco.catalog.admin.AdminDtos.AdminProduct;
import ma.labeco.catalog.admin.AdminDtos.ArchivedProduct;
import ma.labeco.catalog.admin.AdminDtos.NewBrand;
import ma.labeco.catalog.admin.AdminDtos.NewProduct;
import ma.labeco.catalog.admin.AdminDtos.ProductUpdate;
import org.springframework.http.HttpStatus;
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

    @GetMapping("/products/archived")
    public List<ArchivedProduct> archived() {
        return admin.archived();
    }

    @GetMapping("/products/{slug}")
    public AdminProduct product(@PathVariable String slug) {
        return admin.get(slug);
    }

    @PutMapping("/products/{slug}")
    public AdminProduct update(@PathVariable String slug, @Valid @RequestBody ProductUpdate update) {
        return admin.update(slug, update);
    }

    @PatchMapping("/products/{slug}/active")
    public AdminProduct setActive(@PathVariable String slug, @RequestBody ActiveChange change) {
        return admin.setActive(slug, change.active());
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    public AdminProduct create(@Valid @RequestBody NewProduct request) {
        return admin.create(request);
    }
}
