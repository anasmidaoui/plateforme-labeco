package ma.labeco.inventory.api;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.Actor;
import ma.labeco.inventory.domain.AvailabilityStatus;
import ma.labeco.inventory.domain.StockRules;
import ma.labeco.inventory.infrastructure.StockAdminRepository;
import ma.labeco.inventory.infrastructure.SupplyRepository;
import ma.labeco.inventory.infrastructure.StockAdminRepository.WarehouseStock;
import ma.labeco.inventory.infrastructure.StockHistoryRepository;
import ma.labeco.inventory.infrastructure.StockHistoryRepository.FieldChange;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Saisie du stock par entrepot depuis la console d'administration (voir
 * SecurityConfig). La pastille affichee au catalogue en decoule d'elle-meme :
 * elle est calculee a la lecture, jamais stockee.
 */
@RestController
@RequestMapping("/api/inventory/admin")
public class AdminStockController {

    private final StockAdminRepository stock;
    private final SupplyRepository supply;
    private final StockHistoryRepository history;

    public AdminStockController(StockAdminRepository stock, SupplyRepository supply, StockHistoryRepository history) {
        this.stock = stock;
        this.supply = supply;
        this.history = history;
    }

    /** Une ligne saisie ; les champs absents gardent leur valeur par defaut. */
    public record WarehouseInput(String code, Integer qtyOnHand, Integer lowStockThreshold, String leadTime,
                                 LocalDate restockEta) {
    }

    public record StockUpdate(List<WarehouseInput> warehouses) {
    }

    /**
     * Detail par entrepot et pastille resultante, telle que le catalogue l'affichera.
     *
     * @param averageDelayDays delai moyen d'approvisionnement, null s'il n'y en a pas
     */
    public record StockView(List<WarehouseStock> warehouses, String stockStatus, int qtyAvailable,
                            Integer averageDelayDays) {
    }

    /**
     * Délai moyen d'un produit, appliqué à tous ses conditionnements.
     *
     * @param averageDelayDays 1 à 365 jours ; null pour le retirer
     */
    public record SupplyUpdate(List<Long> variantIds, Integer averageDelayDays) {
    }

    public record SupplyView(List<Long> variantIds, Integer averageDelayDays) {
    }

    @GetMapping("/stock/{variantId}")
    public StockView get(@PathVariable long variantId) {
        return view(stock.stock(variantId), supply.averageDelay(variantId).orElse(null));
    }

    @PutMapping("/supply")
    @Transactional
    public SupplyView updateSupply(@RequestBody SupplyUpdate update, @AuthenticationPrincipal Jwt jwt) {
        if (update == null || update.variantIds() == null || update.variantIds().isEmpty()) {
            throw new BusinessException("INVALID_REQUEST", "Aucune référence à mettre à jour.");
        }
        List<Long> ids = update.variantIds().stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty() || ids.size() > 200) {
            throw new BusinessException("INVALID_REQUEST", "Entre 1 et 200 références à la fois.");
        }
        Integer days = StockRules.averageDelay(update.averageDelayDays());
        Map<Long, Integer> before = supply.averageDelays(ids);
        supply.set(ids, days);
        String actor = Actor.of(jwt);
        for (Long id : ids) {
            Integer previous = before.get(id);
            if (!Objects.equals(previous, days)) {
                history.record(id, null, "average_delay", actor,
                        List.of(new FieldChange("Délai moyen", days(previous), days(days))));
            }
        }
        return new SupplyView(ids, days);
    }

    @PutMapping("/stock/{variantId}")
    @Transactional
    public StockView update(@PathVariable long variantId, @RequestBody StockUpdate update,
                            @AuthenticationPrincipal Jwt jwt) {
        if (update == null || update.warehouses() == null || update.warehouses().isEmpty()) {
            throw new BusinessException("INVALID_REQUEST", "Aucun entrepôt à mettre à jour.");
        }
        Map<String, WarehouseStock> before = new HashMap<>();
        stock.stock(variantId).forEach(row -> before.put(row.code(), row));
        String actor = Actor.of(jwt);
        for (WarehouseInput input : update.warehouses()) {
            String code = input.code() == null ? "" : input.code().trim();
            int reserved = stock.lockReserved(variantId, code).orElseThrow(() ->
                    new BusinessException("UNKNOWN_WAREHOUSE", "Entrepôt inconnu : " + code));
            int onHand = StockRules.onHand(input.qtyOnHand(), reserved, code);
            int threshold = StockRules.threshold(input.lowStockThreshold());
            String leadTime = StockRules.leadTime(input.leadTime());
            stock.upsert(variantId, code, onHand, threshold, leadTime, input.restockEta());
            List<FieldChange> changes = changes(before.get(code), onHand, threshold, leadTime, input.restockEta());
            if (!changes.isEmpty()) {
                history.record(variantId, code, "adjustment", actor, changes);
            }
        }
        return view(stock.stock(variantId), supply.averageDelay(variantId).orElse(null));
    }

    /** Ce qu'une saisie change dans un dépôt, en mots lisibles (« En stock : 40 → 35 »). */
    static List<FieldChange> changes(WarehouseStock before, int onHand, int threshold, String leadTime,
                                     LocalDate restockEta) {
        List<FieldChange> changes = new ArrayList<>();
        add(changes, "En stock", before == null ? "0" : String.valueOf(before.qtyOnHand()), String.valueOf(onHand));
        add(changes, "Seuil d'alerte", before == null ? "5" : String.valueOf(before.lowStockThreshold()),
                String.valueOf(threshold));
        add(changes, "Délai affiché", before == null ? "48h" : before.leadTime(), leadTime);
        add(changes, "Réappro. prévu", before == null || before.restockEta() == null ? null : before.restockEta().toString(),
                restockEta == null ? null : restockEta.toString());
        return changes;
    }

    private static void add(List<FieldChange> changes, String field, String before, String after) {
        if (!Objects.equals(before, after)) {
            changes.add(new FieldChange(field, before, after));
        }
    }

    private static String days(Integer days) {
        return days == null ? null : AvailabilityStatus.averageDelayLabel(days);
    }

    /** Meme agregation que POST /api/inventory/availability : tous entrepots confondus. */
    static StockView view(List<WarehouseStock> rows, Integer averageDelayDays) {
        int available = rows.stream().mapToInt(row -> row.qtyOnHand() - row.qtyReserved()).sum();
        int threshold = rows.stream().mapToInt(WarehouseStock::lowStockThreshold).max().orElse(5);
        boolean restockPlanned = rows.stream().anyMatch(row -> row.restockEta() != null);
        return new StockView(rows, AvailabilityStatus.of(available, threshold, restockPlanned, averageDelayDays),
                Math.max(available, 0), averageDelayDays);
    }

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail refused(BusinessException e) {
        HttpStatus status = "BELOW_RESERVED".equals(e.getCode()) ? HttpStatus.CONFLICT : HttpStatus.BAD_REQUEST;
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.getMessage());
        problem.setProperty("code", e.getCode());
        return problem;
    }
}
