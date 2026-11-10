package ma.labeco.inventory.api;

import java.util.List;
import ma.labeco.inventory.infrastructure.StockHistoryRepository;
import ma.labeco.inventory.infrastructure.StockHistoryRepository.StockEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Historique du stock, pour la page Historique de la console (sous
 * /api/inventory/admin : administrateur requis, voir SecurityConfig).
 */
@RestController
@RequestMapping("/api/inventory/admin/history")
public class StockHistoryController {

    private final StockHistoryRepository history;

    public StockHistoryController(StockHistoryRepository history) {
        this.history = history;
    }

    /** Saisies de la console et mouvements des commandes d'une référence, le plus récent d'abord. */
    @GetMapping("/{variantId}")
    public List<StockEvent> forVariant(@PathVariable long variantId) {
        return history.forVariant(variantId);
    }

    /** Ce qu'une commande a fait au stock : réservé, expédié, rendu. */
    @GetMapping
    public List<StockEvent> forOrder(@RequestParam long orderId) {
        return history.forOrder(orderId);
    }
}
