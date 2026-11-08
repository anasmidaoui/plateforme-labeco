package ma.labeco.inventory.api;

import java.util.List;
import ma.labeco.common.core.BusinessException;
import ma.labeco.inventory.domain.WarehouseRules;
import ma.labeco.inventory.infrastructure.WarehouseRepository;
import ma.labeco.inventory.infrastructure.WarehouseRepository.WarehouseView;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Depots geres depuis la console (administration seulement, voir
 * SecurityConfig). Un depot cree ici apparait aussitot dans l'editeur de
 * stock de chaque reference. Son code ne change pas une fois cree.
 */
@RestController
@RequestMapping("/api/inventory/admin/warehouses")
public class AdminWarehouseController {

    private final WarehouseRepository warehouses;

    public AdminWarehouseController(WarehouseRepository warehouses) {
        this.warehouses = warehouses;
    }

    public record WarehouseInput(String code, String name, String city) {
    }

    @GetMapping
    public List<WarehouseView> list() {
        return warehouses.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public WarehouseView create(@RequestBody WarehouseInput input) {
        String code = WarehouseRules.code(input == null ? null : input.code());
        String name = WarehouseRules.name(input.name());
        String city = WarehouseRules.city(input.city());
        if (warehouses.codeTaken(code)) {
            throw new BusinessException("WAREHOUSE_EXISTS", "Un dépôt porte déjà le code « " + code + " ».");
        }
        warehouses.create(code, name, city);
        return warehouses.find(code).orElseThrow();
    }

    /** Nom et ville ; le code, cle de la saisie du stock, reste le meme. */
    @PutMapping("/{code}")
    @Transactional
    public WarehouseView update(@PathVariable String code, @RequestBody WarehouseInput input) {
        String key = WarehouseRules.code(code);
        if (input == null || !warehouses.update(key, WarehouseRules.name(input.name()), WarehouseRules.city(input.city()))) {
            throw notFound(key);
        }
        return warehouses.find(key).orElseThrow();
    }

    /** Seulement vide : le stock d'un depot ne disparait jamais sans avoir ete ramene a zero. */
    @DeleteMapping("/{code}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable String code) {
        String key = WarehouseRules.code(code);
        WarehouseView warehouse = warehouses.find(key).orElseThrow(() -> notFound(key));
        if (warehouse.unitsOnHand() > 0) {
            throw new BusinessException("WAREHOUSE_NOT_EMPTY", "Le dépôt « " + warehouse.name() + " » contient encore "
                    + warehouse.unitsOnHand() + " unité(s) : ramenez son stock à zéro avant de le supprimer.");
        }
        if (warehouses.openReservations(key) > 0) {
            throw new BusinessException("WAREHOUSE_NOT_EMPTY",
                    "Des commandes en cours réservent encore du stock dans ce dépôt.");
        }
        warehouses.delete(key);
    }

    private static BusinessException notFound(String code) {
        return new BusinessException("WAREHOUSE_NOT_FOUND", "Dépôt introuvable : " + code);
    }

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail refused(BusinessException e) {
        HttpStatus status = switch (e.getCode()) {
            case "WAREHOUSE_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "WAREHOUSE_EXISTS", "WAREHOUSE_NOT_EMPTY" -> HttpStatus.CONFLICT;
            default -> HttpStatus.BAD_REQUEST;
        };
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.getMessage());
        problem.setProperty("code", e.getCode());
        return problem;
    }
}
