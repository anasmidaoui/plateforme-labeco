package ma.labeco.catalog.api;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import ma.labeco.catalog.api.dto.CatalogDtos.Category;
import ma.labeco.catalog.api.dto.CatalogDtos.Facets;
import ma.labeco.catalog.api.dto.CatalogDtos.Page;
import ma.labeco.catalog.api.dto.CatalogDtos.PricedVariant;
import ma.labeco.catalog.api.dto.CatalogDtos.ProductCard;
import ma.labeco.catalog.api.dto.CatalogDtos.ProductDetail;
import ma.labeco.catalog.api.dto.CatalogDtos.Suggestion;
import ma.labeco.catalog.application.CatalogQueryService;
import ma.labeco.catalog.infrastructure.CatalogRepository;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** API de lecture du catalogue. */
@RestController
@RequestMapping("/api/catalog")
public class CatalogController {

    /**
     * Plafond de taille de page. Releve a 4000 pour que le front puisse charger
     * le catalogue entier (3 870 familles) en une requete : il filtre et pagine
     * en memoire. Le plafond reste necessaire — sans lui, un ?size=10000000
     * ferait tomber le service — mais il est borne par la taille reelle du
     * catalogue, pas par une valeur arbitraire.
     */
    private static final int MAX_SIZE = 4000;

    private static final int MAX_SUGGESTIONS = 10;

    /** Lignes d'une commande au plus : au-dela, la requete est tronquee. */
    private static final int MAX_REFS = 200;

    private final CatalogQueryService catalog;

    public CatalogController(CatalogQueryService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/products")
    public Page<ProductCard> products(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) List<String> brand,
            @RequestParam(defaultValue = "false") boolean stock,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "24") int size) {
        return catalog.search(criteria(q, category, brand, stock, sort, page, size));
    }

    /** Suggestions pendant la frappe : 2 caractères minimum, 10 au plus. */
    @GetMapping("/suggest")
    public List<Suggestion> suggest(
            @RequestParam String q,
            @RequestParam(defaultValue = "6") int limit) {
        return catalog.suggest(q, Math.min(Math.max(1, limit), MAX_SUGGESTIONS));
    }

    @GetMapping("/products/{slug}")
    public ResponseEntity<ProductDetail> product(@PathVariable String slug) {
        return catalog.findBySlug(slug)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Logo d'une marque, sans authentification : la boutique peut l'afficher.
     * L'adresse donnee par la console porte ?v= (date du logo) : un nouveau
     * logo change d'adresse, l'ancienne peut donc rester en cache un an.
     */
    @GetMapping("/brands/{slug}/logo")
    public ResponseEntity<byte[]> brandLogo(@PathVariable String slug) {
        return catalog.brandLogo(slug)
                .map(logo -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(logo.mimeType()))
                        .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                        .body(logo.content()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    public record RefsRequest(List<String> refs) {
    }

    /**
     * Tarifs de reference, demandes par order-service au moment d'une commande.
     * En POST comme pricing-service : une commande peut compter de nombreuses lignes.
     */
    @PostMapping("/variants/prices")
    public List<PricedVariant> pricedVariants(@RequestBody RefsRequest request) {
        if (request == null || request.refs() == null || request.refs().isEmpty()) {
            return List.of();
        }
        List<String> refs = request.refs().stream().filter(Objects::nonNull).distinct().limit(MAX_REFS).toList();
        return catalog.pricedVariants(refs);
    }

    @GetMapping("/categories")
    public List<Category> categories() {
        return catalog.divisions();
    }

    @GetMapping("/facets")
    public Facets facets(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) List<String> brand,
            @RequestParam(defaultValue = "false") boolean stock) {
        return catalog.facets(criteria(q, category, brand, stock, null, 0, 0));
    }

    static CatalogRepository.Criteria criteria(String q, String category, List<String> brand,
                                               boolean stock, String sort, int page, int size) {
        return new CatalogRepository.Criteria(
                q, category, brand, stock, sort,
                Math.max(0, page),
                Math.min(Math.max(1, size), MAX_SIZE));
    }
}
