package ma.labeco.inventory.api;

import java.time.LocalDate;
import java.util.List;
import ma.labeco.common.core.BusinessException;
import ma.labeco.inventory.domain.AvailabilityStatus;
import ma.labeco.inventory.domain.StockRules;
import ma.labeco.inventory.infrastructure.StockAdminRepository;
import ma.labeco.inventory.infrastructure.StockAdminRepository.WarehouseStock;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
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

    public AdminStockController(StockAdminRepository stock) {
        this.stock = stock;
    }

    /** Une ligne saisie ; les champs absents gardent leur valeur par defaut. */
    public record WarehouseInput(String code, Integer qtyOnHand, Integer lowStockThreshold, String leadTime,
                                 LocalDate restockEta) {
    }

    public record StockUpdate(List<WarehouseInput> warehouses) {
    }

    /** Detail par entrepot et pastille resultante, telle que le catalogue l'affichera. */
    public record StockView(List<WarehouseStock> warehouses, String stockStatus, int qtyAvailable) {
    }

    @GetMapping("/stock/{variantId}")
    public StockView get(@PathVariable long variantId) {
        return view(stock.stock(variantId));
    }

    @PutMapping("/stock/{variantId}")
    @Transactional
    public StockView update(@PathVariable long variantId, @RequestBody StockUpdate update) {
        if (update == null || update.warehouses() == null || update.warehouses().isEmpty()) {
            throw new BusinessException("INVALID_REQUEST", "Aucun entrepôt à mettre à jour.");
        }
        for (WarehouseInput input : update.warehouses()) {
            String code = input.code() == null ? "" : input.code().trim();
            int reserved = stock.lockReserved(variantId, code).orElseThrow(() ->
                    new BusinessException("UNKNOWN_WAREHOUSE", "Entrepôt inconnu : " + code));
            stock.upsert(variantId, code,
                    StockRules.onHand(input.qtyOnHand(), reserved, code),
                    StockRules.threshold(input.lowStockThreshold()),
                    StockRules.leadTime(input.leadTime()),
                    input.restockEta());
        }
        return view(stock.stock(variantId));
    }

    /** Meme agregation que POST /api/inventory/availability : tous entrepots confondus. */
    static StockView view(List<WarehouseStock> rows) {
        int available = rows.stream().mapToInt(row -> row.qtyOnHand() - row.qtyReserved()).sum();
        int threshold = rows.stream().mapToInt(WarehouseStock::lowStockThreshold).max().orElse(5);
        boolean restockPlanned = rows.stream().anyMatch(row -> row.restockEta() != null);
        return new StockView(rows, AvailabilityStatus.of(available, threshold, restockPlanned), Math.max(available, 0));
    }

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail refused(BusinessException e) {
        HttpStatus status = "BELOW_RESERVED".equals(e.getCode()) ? HttpStatus.CONFLICT : HttpStatus.BAD_REQUEST;
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.getMessage());
        problem.setProperty("code", e.getCode());
        return problem;
    }
}
